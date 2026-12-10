# Raw Provider Traffic Capture (payout-service) Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Store every inbound provider callback body and every outbound provider request/response body, raw and unredacted, so a transaction's exact provider traffic can be pulled up directly instead of recovered from sanitized logs.

**Architecture:** Two new tables, `provider_inbound_message` and `provider_outbound_call`, each with a small recorder service that persists in its own transaction and swallows any failure so capture can never break an inbound ack or an outbound provider call. Inbound capture is the first statement in each of the three callback entry points, before any parsing; outbound capture is a second `ClientHttpRequestInterceptor` added alongside the existing `HttpPayloadLoggingInterceptor`, stacking on the same peek-and-replay technique that interceptor already uses.

**Tech Stack:** Spring Boot, Spring Data JPA (SQL Server), JUnit 5 + Mockito + AssertJ, hand-written T-SQL scripts (no Flyway).

**Spec:** `docs/superpowers/specs/2026-12-10-raw-provider-traffic-capture-design.md`

## Global Constraints

- Flyway is disabled; `src/main/resources/db/migration` is dead. New schema changes are a hand-written, idempotent T-SQL script under `database/`, in the house style of `database/payout_outbox_mssql.sql` (`USE [payout]; GO`, the `SET ANSI_*` block, `IF OBJECT_ID(...) IS NULL` guard, named constraints, `GO`-separated batches).
- SQL Server has no unsigned integer type: new numeric columns are plain `bigint`, not `bigint unsigned`.
- New tables get no FK constraint to `payout_request`/`payout_account`, matching `payout_outbox_event`'s (the newest table's) convention, not `provider_payout_callback`'s older FK-constrained one.
- `provider_payout_callback` and everything that reads or writes it are untouched. This change is additive only.
- OAuth/token-exchange calls are never captured — same `oauthPath` exclusion `HttpPayloadLoggingInterceptor` already uses.
- A capture failure (DB error) must never cause an inbound callback to fail its acknowledgement, or an outbound provider call to be skipped, delayed, or to fail. Every recorder method catches its own exceptions, logs, and returns.
- Kept indefinitely; no retention/purge, no masking — this is deliberately the one place meant to hold the unmasked body.

## Review Focus

- A callback body that fails to parse (malformed JSON, a field `normalizeResult` can't read) is still captured in full before the parse attempt — this is the literal fix for the incident that motivated this change (a dropped B2B callback, logged as "not stored... reconcile by hand"). A task's tests must prove the row exists after a parse failure, not just after a successful one.
- I&M's controller silently replaces an over-length body with `""` before calling `adapter.normalizeResult` (`MAX_BODY_LENGTH = 65_536`). Capture must use the real, untruncated body — a test must prove a body longer than 65,536 characters is captured in full, not as the empty string the parser sees.
- A capture failure must not propagate. A test must throw from the repository's `save` and prove the caller's own line (the ack, or `execution.execute`'s result) is unaffected and no exception escapes the recorder.
- An outbound call that times out or throws before any HTTP response arrives must still produce an outbound-call row, with `responseStatus`/`responseBody` null, not skip the row entirely — `HttpPayloadLoggingInterceptor`'s own `[Failure]` branch is the precedent to match.
- A callback whose correlation ID never matches any attempt (the `applyUnmatched` early-return branch) must leave `payout_id` null on its inbound row forever, not throw or retry a backfill — this is explicitly a non-error outcome, and a test must cover it so it isn't mistaken for a bug later.

---

## File Structure

- Create: `database/provider_raw_traffic_mssql.sql` — both new tables.
- Create: `src/main/java/com/stride/payout/model/ProviderInboundMessage.java`
- Create: `src/main/java/com/stride/payout/repository/ProviderInboundMessageRepository.java`
- Create: `src/main/java/com/stride/payout/service/callback/ProviderInboundMessageRecorder.java`
- Create: `src/main/java/com/stride/payout/model/ProviderOutboundCall.java`
- Create: `src/main/java/com/stride/payout/repository/ProviderOutboundCallRepository.java`
- Create: `src/main/java/com/stride/payout/provider/http/ProviderOutboundCallRecorder.java`
- Create: `src/main/java/com/stride/payout/provider/http/ProviderTrafficCaptureInterceptor.java`
- Modify: `src/main/java/com/stride/payout/provider/safke/callback/DarajaB2cCallbackProcessor.java`
- Modify: `src/main/java/com/stride/payout/provider/safke/callback/DarajaReversalCallbackProcessor.java`
- Modify: `src/main/java/com/stride/payout/controller/callback/imke/ImBankCallbackController.java`
- Modify: `src/main/java/com/stride/payout/service/callback/PayoutCallbackService.java`
- Modify: `src/main/java/com/stride/payout/service/callback/PayoutCallbackPersistenceService.java`
- Modify: `src/main/java/com/stride/payout/provider/http/ProviderHttpClients.java`
- Modify: `src/main/java/com/stride/payout/provider/safke/b2c/HttpDarajaB2cGateway.java`
- Modify: `src/main/java/com/stride/payout/provider/safke/reversal/HttpDarajaReversalGateway.java`
- Modify: `src/main/java/com/stride/payout/provider/imbank/payout/HttpImBankGateway.java`
- Modify: `src/main/java/com/stride/payout/provider/safke/b2c/DarajaB2cConfiguration.java`
- Modify: `src/main/java/com/stride/payout/provider/imbank/payout/ImBankGatewayConfiguration.java`
- Test files mirror each new/modified production file 1:1 under `src/test/java/...`, following this repo's existing convention (plain JUnit 5 + Mockito, no `@SpringBootTest`/`@DataJpaTest` — repositories are mocked, not hit with a real database, matching `PayoutCallbackPersistenceServiceTest` and `PayoutCallbackServiceTest`).

**Correction from the design doc:** making the outbound interceptor DB-aware means `ProviderHttpClients.create(...)` needs a `ProviderOutboundCallRecorder`. `ProviderHttpClients` stays a static `@UtilityClass` (its gateways use a convenience constructor — `new HttpDarajaB2cGateway(properties, clock)` — that is not Spring-wired itself, only the `@Bean` method that calls it is), so the recorder is threaded through as one extra constructor/method parameter: each gateway's convenience constructor gains a `ProviderOutboundCallRecorder` parameter and forwards it to `ProviderHttpClients.create(...)`, and each `@Bean` method (`DarajaB2cConfiguration.darajaB2cGateway`/`darajaReversalGateway`, `ImBankGatewayConfiguration`'s gateway bean) gains it as a Spring-injected method parameter. This is a one-line, mechanical change per file, not the literal "zero gateway files touched" the design doc first said — flagging it here since it's a real, if small, correction.

---

### Task 1: Inbound capture — schema, entity, repository, recorder

**Files:**
- Create: `database/provider_raw_traffic_mssql.sql` (just the `provider_inbound_message` half; Task 3 appends `provider_outbound_call` to the same file)
- Create: `src/main/java/com/stride/payout/model/ProviderInboundMessage.java`
- Create: `src/main/java/com/stride/payout/repository/ProviderInboundMessageRepository.java`
- Create: `src/main/java/com/stride/payout/service/callback/ProviderInboundMessageRecorder.java`
- Test: `src/test/java/com/stride/payout/service/callback/ProviderInboundMessageRecorderTest.java`

**Interfaces:**
- Produces: `ProviderInboundMessageRecorder.recordUnconditionally(String provider, String operation, String rawBody) -> Long` (the new row's id, or `null` if the save failed); `ProviderInboundMessageRecorder.linkToPayout(Long inboundMessageId, Long payoutId) -> void` (no-op if `inboundMessageId` is `null`; swallows and logs any failure).

- [ ] **Step 1: Write the failing tests**

```java
class ProviderInboundMessageRecorderTest {
    private final ProviderInboundMessageRepository repository = mock(ProviderInboundMessageRepository.class);
    private final ProviderInboundMessageRecorder recorder = new ProviderInboundMessageRecorder(repository);

    @Test
    void recordsTheRawBodyUnconditionallyAndReturnsTheNewRowId() {
        when(repository.saveAndFlush(any())).thenAnswer(invocation -> {
            ProviderInboundMessage saved = invocation.getArgument(0);
            saved.setId(42L);
            return saved;
        });
        Long id = recorder.recordUnconditionally("SAF_KE", "Daraja B2C callback", "{not valid json");
        assertThat(id).isEqualTo(42L);
        ArgumentCaptor<ProviderInboundMessage> captor = ArgumentCaptor.forClass(ProviderInboundMessage.class);
        verify(repository).saveAndFlush(captor.capture());
        assertThat(captor.getValue().getProvider()).isEqualTo("SAF_KE");
        assertThat(captor.getValue().getOperation()).isEqualTo("Daraja B2C callback");
        assertThat(captor.getValue().getRawBody()).isEqualTo("{not valid json");
        assertThat(captor.getValue().getPayoutId()).isNull();
    }

    @Test
    void aSaveFailureIsSwallowedAndReturnsNull() {
        when(repository.saveAndFlush(any())).thenThrow(new DataAccessResourceFailureException("down"));
        Long id = recorder.recordUnconditionally("SAF_KE", "Daraja B2C callback", "body");
        assertThat(id).isNull();
    }

    @Test
    void linksAnExistingRowToItsResolvedPayout() {
        recorder.linkToPayout(42L, 7L);
        verify(repository).updatePayoutId(42L, 7L);
    }

    @Test
    void linkToPayoutIsANoOpWhenThereWasNoRowToLink() {
        recorder.linkToPayout(null, 7L);
        verifyNoInteractions(repository);
    }

    @Test
    void aLinkFailureIsSwallowed() {
        doThrow(new DataAccessResourceFailureException("down")).when(repository).updatePayoutId(42L, 7L);
        recorder.linkToPayout(42L, 7L); // must not throw
    }
}
```

- [ ] **Step 2: Run the tests to verify they fail**

Run: `./gradlew test --tests "com.stride.payout.service.callback.ProviderInboundMessageRecorderTest"`
Expected: FAIL — `ProviderInboundMessageRecorder`, `ProviderInboundMessage`, `ProviderInboundMessageRepository` do not exist.

- [ ] **Step 3: Create the entity `ProviderInboundMessage`**

`@Entity @Table(name = "provider_inbound_message")`, package `com.stride.payout.model`, same `@Getter @Setter @NoArgsConstructor` style as `ProviderPayoutCallback`. Fields: `Long id` (`@Id @GeneratedValue(strategy = GenerationType.IDENTITY)`), `LocalDateTime createdAt` (`@CreationTimestamp`, `nullable = false, updatable = false`), `String provider` (`nullable = false`), `String operation` (`nullable = false`), `String rawBody` (`@Column(name = "raw_body", nullable = false, columnDefinition = "nvarchar(max)")`), `Long payoutId` (`@Column(name = "payout_id")`, nullable).

- [ ] **Step 4: Create the repository `ProviderInboundMessageRepository`**

`interface ProviderInboundMessageRepository extends JpaRepository<ProviderInboundMessage, Long>` in `com.stride.payout.repository`, plus one modifying query the recorder's `linkToPayout` uses directly (cheaper than load-mutate-save, and matches that this is a narrow, best-effort backfill):

```java
@Modifying
@Query("update ProviderInboundMessage m set m.payoutId = :payoutId where m.id = :id")
void updatePayoutId(@Param("id") Long id, @Param("payoutId") Long payoutId);
```

- [ ] **Step 5: Implement `ProviderInboundMessageRecorder`**

`@Service @RequiredArgsConstructor @Slf4j`, package `com.stride.payout.service.callback`, one field `ProviderInboundMessageRepository repository`. `recordUnconditionally` builds a `ProviderInboundMessage`, sets provider/operation/rawBody, calls `repository.saveAndFlush(...)` inside a try/catch on `RuntimeException`, logs at `warn` with `FailureSummary.of(...)` on failure and returns `null`, otherwise returns the saved row's id. `@Transactional(propagation = Propagation.REQUIRES_NEW)` on `recordUnconditionally`, matching `PayoutCallbackPersistenceService.persist`'s own convention for a row that must commit independently of whatever happens next. `linkToPayout` returns immediately if `inboundMessageId == null`; otherwise calls `repository.updatePayoutId(...)` in its own try/catch (log and swallow, same pattern), `@Transactional`.

- [ ] **Step 6: Run the tests to verify they pass**

Run: `./gradlew test --tests "com.stride.payout.service.callback.ProviderInboundMessageRecorderTest"`
Expected: PASS

- [ ] **Step 7: Write the schema script**

Create `database/provider_raw_traffic_mssql.sql`, following `database/payout_outbox_mssql.sql`'s exact shape (`-- Apply once to the existing SQL Server payout database. Flyway remains disabled.` comment, `USE [payout]; GO`, the `SET ANSI_*` block, then):

```sql
IF OBJECT_ID(N'dbo.provider_inbound_message', N'U') IS NULL
BEGIN
    CREATE TABLE dbo.provider_inbound_message (
        id bigint IDENTITY(1,1) NOT NULL CONSTRAINT pk_provider_inbound_message PRIMARY KEY,
        created_at datetime2(3) NOT NULL CONSTRAINT df_provider_inbound_message_created DEFAULT SYSUTCDATETIME(),
        provider nvarchar(32) NOT NULL,
        operation nvarchar(80) NOT NULL,
        raw_body nvarchar(max) NOT NULL,
        payout_id bigint NULL
    );
    CREATE INDEX ix_provider_inbound_message_created ON dbo.provider_inbound_message (created_at);
    CREATE INDEX ix_provider_inbound_message_payout ON dbo.provider_inbound_message (payout_id);
END;
GO
```

No verification command — this script is applied by hand to a real database, not run by the test suite; this step is "write the file," not "run it."

- [ ] **Step 8: Commit**

```bash
git add database/provider_raw_traffic_mssql.sql src/main/java/com/stride/payout/model/ProviderInboundMessage.java src/main/java/com/stride/payout/repository/ProviderInboundMessageRepository.java src/main/java/com/stride/payout/service/callback/ProviderInboundMessageRecorder.java src/test/java/com/stride/payout/service/callback/ProviderInboundMessageRecorderTest.java
git commit -m "feat(callbacks): add raw inbound message capture storage"
```

---

### Task 2: Wire inbound capture into the three callback entry points

**Files:**
- Modify: `src/main/java/com/stride/payout/provider/safke/callback/DarajaB2cCallbackProcessor.java`
- Modify: `src/main/java/com/stride/payout/provider/safke/callback/DarajaReversalCallbackProcessor.java`
- Modify: `src/main/java/com/stride/payout/controller/callback/imke/ImBankCallbackController.java`
- Modify: `src/main/java/com/stride/payout/service/callback/PayoutCallbackService.java`
- Modify: `src/main/java/com/stride/payout/service/callback/PayoutCallbackPersistenceService.java`
- Test: `src/test/java/com/stride/payout/provider/safke/callback/DarajaB2cCallbackProcessorTest.java` (existing or new — extend in place)
- Test: `src/test/java/com/stride/payout/provider/safke/callback/DarajaReversalCallbackProcessorTest.java` (existing or new — extend in place)
- Test: `src/test/java/com/stride/payout/controller/callback/imke/ImBankCallbackControllerTest.java` (existing or new — extend in place)
- Test: `src/test/java/com/stride/payout/service/callback/PayoutCallbackServiceTest.java` (extend in place)
- Test: `src/test/java/com/stride/payout/service/callback/PayoutCallbackPersistenceServiceTest.java` (extend in place)

**Interfaces:**
- Consumes: `ProviderInboundMessageRecorder.recordUnconditionally(String, String, String) -> Long`, `ProviderInboundMessageRecorder.linkToPayout(Long, Long) -> void` (Task 1).
- Produces: `PayoutCallbackService.receiveByCorrelation(Long inboundMessageId, String rawPayload, ProviderCallbackResult result)`, `PayoutCallbackService.receive(Long inboundMessageId, Long accountId, String rawPayload, ProviderCallbackResult result)`, `PayoutCallbackPersistenceService.applyUnmatched(Long inboundMessageId, Long accountId, String correlationId)` — each gains `inboundMessageId` as its new first parameter; every existing call site in this codebase that calls these three methods is in the files this task modifies.

- [ ] **Step 1: Write the failing tests for the two async processors**

```java
// DarajaB2cCallbackProcessorTest
@Test
void capturesTheRawBodyBeforeAttemptingToParseIt() {
    when(adapter.normalizeResult("{not valid json")).thenThrow(new IllegalArgumentException("bad json"));
    processor.processCallback("{not valid json");
    verify(recorder).recordUnconditionally("SAF_KE", "Daraja B2C callback", "{not valid json");
    verifyNoInteractions(callbacks);
}

@Test
void passesTheCapturedRowIdThroughOnASuccessfulMatch() {
    when(recorder.recordUnconditionally("SAF_KE", "Daraja B2C callback", "body")).thenReturn(42L);
    when(adapter.normalizeResult("body")).thenReturn(result);
    processor.processCallback("body");
    verify(callbacks).receiveByCorrelation(42L, "body", result);
}
```

(Mirror both tests, with `"Daraja Reversal callback"` in place of `"Daraja B2C callback"`, for `DarajaReversalCallbackProcessorTest`.)

```java
// ImBankCallbackControllerTest
@Test
void capturesTheFullBodyEvenWhenItIsTooLongToParse() {
    String tooLong = "x".repeat(65_537);
    controller.receiveCallback(tooLong);
    verify(recorder).recordUnconditionally("IM_KE", "I&M payment callback", tooLong);
    verify(adapter).normalizeResult(""); // the parser still gets the truncated-to-empty body
}
```

```java
// PayoutCallbackServiceTest — add inboundMessageId to every existing receive/receiveByCorrelation call and assertion
@Test
void receiveByCorrelationForwardsTheInboundMessageId() {
    when(persistence.resolveSourceAccountId("C1")).thenReturn(Optional.of(1L));
    service.receiveByCorrelation(42L, "body", result);
    verify(persistence).persist(1L, "RESULT", "body", result);
    verify(persistence).applyUnmatched(42L, 1L, "C1");
}
```

```java
// PayoutCallbackPersistenceServiceTest
@Test
void linksTheInboundRowToThePayoutOnceItMatches() {
    // existing match-setup from this file's "applyUnmatched matches a pending attempt" test, plus:
    service.applyUnmatched(42L, accountId, correlationId);
    verify(recorder).linkToPayout(42L, payout.getId());
}

@Test
void leavesTheInboundRowUnlinkedWhenNothingMatchesYet() {
    // existing "no attempt has this reference yet" setup, plus:
    service.applyUnmatched(42L, accountId, "unknown-correlation");
    verifyNoInteractions(recorder);
}
```

- [ ] **Step 2: Run the tests to verify they fail**

Run: `./gradlew test --tests "*CallbackProcessorTest" --tests "*ImBankCallbackControllerTest" --tests "*PayoutCallbackServiceTest" --tests "*PayoutCallbackPersistenceServiceTest"`
Expected: FAIL — compile errors (new constructor parameter, changed method signatures) or missing-stub failures.

- [ ] **Step 3: Thread `recorder` into `DarajaB2cCallbackProcessor` and `DarajaReversalCallbackProcessor`**

Add a `ProviderInboundMessageRecorder recorder` field (constructor-injected via the existing `@RequiredArgsConstructor`). First line of `processCallback(String body)`: `Long inboundMessageId = recorder.recordUnconditionally("SAF_KE", "Daraja B2C callback", body);` (`"Daraja Reversal callback"` for the reversal processor). Change the `callbacks.receiveByCorrelation(body, result)` call to `callbacks.receiveByCorrelation(inboundMessageId, body, result)`. No change to either catch block.

- [ ] **Step 4: Thread `recorder` into `ImBankCallbackController`**

Add a `ProviderInboundMessageRecorder recorder` field. First line of `receiveCallback`, before `String payload = body == null ? "" : body;`: capture the raw body as given (`body == null ? "" : body`, same null-coalescing, since storing `null` isn't meaningful and the column is `NOT NULL`) via `recorder.recordUnconditionally("IM_KE", "I&M payment callback", payload)` — capture the full `payload` before the `payload.length() > MAX_BODY_LENGTH` truncation that only gates what `adapter.normalizeResult` receives. Pass the resulting `inboundMessageId` into the `callbacks.receiveByCorrelation(inboundMessageId, payload, result)` call in the success path.

- [ ] **Step 5: Add `inboundMessageId` to `PayoutCallbackService`**

`receiveByCorrelation(Long inboundMessageId, String rawPayload, ProviderCallbackResult result)`: forwards `inboundMessageId` into `receive(inboundMessageId, accountId, rawPayload, result)`. `receive(Long inboundMessageId, Long accountId, String rawPayload, ProviderCallbackResult result)`: unchanged body, except `persistence.applyUnmatched(accountId, result.getProviderCorrelationId())` becomes `persistence.applyUnmatched(inboundMessageId, accountId, result.getProviderCorrelationId())` (both the success and the duplicate-retry path already call this once, so one change covers both).

- [ ] **Step 6: Add `inboundMessageId` and the backfill call to `PayoutCallbackPersistenceService`**

Add a `ProviderInboundMessageRecorder recorder` field. `applyUnmatched(Long inboundMessageId, Long accountId, String correlationId)`: unchanged until just after `LogContext.putPayoutId(payout.getId())` — add `recorder.linkToPayout(inboundMessageId, payout.getId())` there, before the existing `[PayoutCallback][Matched]` log line. The early-return branch (`candidate.isEmpty()`) is unchanged — `inboundMessageId` is simply unused on that path, leaving the row's `payout_id` null.

- [ ] **Step 7: Run the tests to verify they pass**

Run: `./gradlew test --tests "*CallbackProcessorTest" --tests "*ImBankCallbackControllerTest" --tests "*PayoutCallbackServiceTest" --tests "*PayoutCallbackPersistenceServiceTest"`
Expected: PASS

- [ ] **Step 8: Run the full suite**

Run: `./gradlew test`
Expected: PASS (every other caller of the three changed method signatures is one of the files already modified in this task; a leftover call site elsewhere would show up here as a compile failure).

- [ ] **Step 9: Commit**

```bash
git add src/main/java/com/stride/payout/provider/safke/callback/DarajaB2cCallbackProcessor.java src/main/java/com/stride/payout/provider/safke/callback/DarajaReversalCallbackProcessor.java src/main/java/com/stride/payout/controller/callback/imke/ImBankCallbackController.java src/main/java/com/stride/payout/service/callback/PayoutCallbackService.java src/main/java/com/stride/payout/service/callback/PayoutCallbackPersistenceService.java src/test/java/com/stride/payout/provider/safke/callback/DarajaB2cCallbackProcessorTest.java src/test/java/com/stride/payout/provider/safke/callback/DarajaReversalCallbackProcessorTest.java src/test/java/com/stride/payout/controller/callback/imke/ImBankCallbackControllerTest.java src/test/java/com/stride/payout/service/callback/PayoutCallbackServiceTest.java src/test/java/com/stride/payout/service/callback/PayoutCallbackPersistenceServiceTest.java
git commit -m "feat(callbacks): capture every inbound provider callback before it is parsed"
```

---

### Task 3: Outbound capture — schema, entity, repository, recorder, interceptor, wiring

**Files:**
- Modify: `database/provider_raw_traffic_mssql.sql` (append the `provider_outbound_call` table)
- Create: `src/main/java/com/stride/payout/model/ProviderOutboundCall.java`
- Create: `src/main/java/com/stride/payout/repository/ProviderOutboundCallRepository.java`
- Create: `src/main/java/com/stride/payout/provider/http/ProviderOutboundCallRecorder.java`
- Create: `src/main/java/com/stride/payout/provider/http/ProviderTrafficCaptureInterceptor.java`
- Modify: `src/main/java/com/stride/payout/provider/http/ProviderHttpClients.java`
- Modify: `src/main/java/com/stride/payout/provider/safke/b2c/HttpDarajaB2cGateway.java`
- Modify: `src/main/java/com/stride/payout/provider/safke/reversal/HttpDarajaReversalGateway.java`
- Modify: `src/main/java/com/stride/payout/provider/imbank/payout/HttpImBankGateway.java`
- Modify: `src/main/java/com/stride/payout/provider/safke/b2c/DarajaB2cConfiguration.java`
- Modify: `src/main/java/com/stride/payout/provider/imbank/payout/ImBankGatewayConfiguration.java`
- Test: `src/test/java/com/stride/payout/provider/http/ProviderOutboundCallRecorderTest.java`
- Test: `src/test/java/com/stride/payout/provider/http/ProviderTrafficCaptureInterceptorTest.java`

**Interfaces:**
- Consumes: nothing from Tasks 1–2 (outbound is independent of inbound).
- Produces: `ProviderOutboundCallRecorder.record(String provider, String operation, Long payoutId, String requestBody, Integer responseStatus, String responseBody) -> void` (swallows its own failures); `ProviderHttpClients.create(String baseUrl, Duration timeout, String client, String oauthPath, String defaultOperation, Map<String, String> operationsByPath, ProviderOutboundCallRecorder recorder)` — gains `recorder` as its last parameter.

- [ ] **Step 1: Write the failing test for the recorder**

```java
class ProviderOutboundCallRecorderTest {
    private final ProviderOutboundCallRepository repository = mock(ProviderOutboundCallRepository.class);
    private final ProviderOutboundCallRecorder recorder = new ProviderOutboundCallRecorder(repository);

    @Test
    void recordsTheRequestAndResponse() {
        recorder.record("daraja-b2c", "Daraja B2C payment", 7L, "{\"req\":1}", 200, "{\"ok\":true}");
        ArgumentCaptor<ProviderOutboundCall> captor = ArgumentCaptor.forClass(ProviderOutboundCall.class);
        verify(repository).saveAndFlush(captor.capture());
        ProviderOutboundCall saved = captor.getValue();
        assertThat(saved.getProvider()).isEqualTo("daraja-b2c");
        assertThat(saved.getOperation()).isEqualTo("Daraja B2C payment");
        assertThat(saved.getPayoutId()).isEqualTo(7L);
        assertThat(saved.getRequestBody()).isEqualTo("{\"req\":1}");
        assertThat(saved.getResponseStatus()).isEqualTo(200);
        assertThat(saved.getResponseBody()).isEqualTo("{\"ok\":true}");
    }

    @Test
    void recordsACallWithNoResolvedPayoutIdAsNull() {
        recorder.record("daraja-b2c", "Daraja B2C payment", null, "{\"req\":1}", 200, "{\"ok\":true}");
        ArgumentCaptor<ProviderOutboundCall> captor = ArgumentCaptor.forClass(ProviderOutboundCall.class);
        verify(repository).saveAndFlush(captor.capture());
        assertThat(captor.getValue().getPayoutId()).isNull();
    }

    @Test
    void recordsATransportFailureWithNullResponseFields() {
        recorder.record("daraja-b2c", "Daraja B2C payment", 7L, "{\"req\":1}", null, null);
        ArgumentCaptor<ProviderOutboundCall> captor = ArgumentCaptor.forClass(ProviderOutboundCall.class);
        verify(repository).saveAndFlush(captor.capture());
        assertThat(captor.getValue().getResponseStatus()).isNull();
        assertThat(captor.getValue().getResponseBody()).isNull();
    }

    @Test
    void aSaveFailureIsSwallowed() {
        when(repository.saveAndFlush(any())).thenThrow(new DataAccessResourceFailureException("down"));
        recorder.record("daraja-b2c", "Daraja B2C payment", 7L, "{}", 200, "{}"); // must not throw
    }
}
```

- [ ] **Step 2: Run the test to verify it fails**

Run: `./gradlew test --tests "com.stride.payout.provider.http.ProviderOutboundCallRecorderTest"`
Expected: FAIL — `ProviderOutboundCallRecorder`, `ProviderOutboundCall`, `ProviderOutboundCallRepository` do not exist.

- [ ] **Step 3: Create the entity `ProviderOutboundCall` and repository**

Same conventions as Task 1's `ProviderInboundMessage`. Fields: `id`, `createdAt` (`@CreationTimestamp`), `provider` (`nullable = false`), `operation` (`nullable = false`), `payoutId` (`Long`, `@Column(name = "payout_id")`, nullable — the call may go out before any attempt has a resolved payout to report, the same reason `payoutId` can be absent from MDC), `requestBody` (`@Column(name = "request_body", nullable = false, columnDefinition = "nvarchar(max)")`), `responseStatus` (`Integer`, `@Column(name = "response_status")`, nullable), `responseBody` (`@Column(name = "response_body", columnDefinition = "nvarchar(max)")`, nullable). `ProviderOutboundCallRepository extends JpaRepository<ProviderOutboundCall, Long>` — no custom methods needed; this table is write-only from the application's side.

- [ ] **Step 4: Implement `ProviderOutboundCallRecorder`**

`@Service @RequiredArgsConstructor @Slf4j`, package `com.stride.payout.provider.http`, field `ProviderOutboundCallRepository repository`. `record(String provider, String operation, Long payoutId, String requestBody, Integer responseStatus, String responseBody)`, `@Transactional(propagation = Propagation.REQUIRES_NEW)`, builds and saves a `ProviderOutboundCall`, catching and logging any `RuntimeException` (same swallow pattern as `ProviderInboundMessageRecorder`) rather than returning anything — the caller is an HTTP interceptor and has no use for the new row's id.

- [ ] **Step 5: Run the test to verify it passes**

Run: `./gradlew test --tests "com.stride.payout.provider.http.ProviderOutboundCallRecorderTest"`
Expected: PASS

- [ ] **Step 6: Write the failing test for the interceptor**

```java
class ProviderTrafficCaptureInterceptorTest {
    private final ProviderOutboundCallRecorder recorder = mock(ProviderOutboundCallRecorder.class);
    private final HttpRequest request = mock(HttpRequest.class);
    private final ClientHttpRequestExecution execution = mock(ClientHttpRequestExecution.class);

    @AfterEach
    void clearMdc() {
        MDC.clear();
    }

    @Test
    void recordsARequestAndItsResponseWithThePayoutIdFromMdc() throws IOException {
        MDC.put(LogContext.PAYOUT_ID, "7");
        var interceptor = new ProviderTrafficCaptureInterceptor("daraja-b2c", null, "Daraja B2C call", Map.of(), recorder);
        when(request.getURI()).thenReturn(URI.create("https://api.safaricom.co.ke/b2c/payment"));
        when(request.getMethod()).thenReturn(HttpMethod.POST);
        var response = fakeResponse(200, "{\"ok\":true}");
        when(execution.execute(request, "{\"req\":1}".getBytes())).thenReturn(response);

        var result = interceptor.intercept(request, "{\"req\":1}".getBytes(), execution);

        assertThat(result.getBody().readAllBytes()).isEqualTo("{\"ok\":true}".getBytes());
        verify(recorder).record("daraja-b2c", "Daraja B2C call", 7L, "{\"req\":1}", 200, "{\"ok\":true}");
    }

    @Test
    void recordsWithNoPayoutIdWhenMdcHasNoneSet() throws IOException {
        var interceptor = new ProviderTrafficCaptureInterceptor("daraja-b2c", null, "Daraja B2C call", Map.of(), recorder);
        when(request.getURI()).thenReturn(URI.create("https://api.safaricom.co.ke/b2c/payment"));
        when(request.getMethod()).thenReturn(HttpMethod.POST);
        when(execution.execute(request, "{\"req\":1}".getBytes())).thenReturn(fakeResponse(200, "{\"ok\":true}"));

        interceptor.intercept(request, "{\"req\":1}".getBytes(), execution);

        verify(recorder).record("daraja-b2c", "Daraja B2C call", null, "{\"req\":1}", 200, "{\"ok\":true}");
    }

    @Test
    void recordsATransportFailureBeforeRethrowingIt() throws IOException {
        MDC.put(LogContext.PAYOUT_ID, "7");
        var interceptor = new ProviderTrafficCaptureInterceptor("daraja-b2c", null, "Daraja B2C call", Map.of(), recorder);
        when(request.getURI()).thenReturn(URI.create("https://api.safaricom.co.ke/b2c/payment"));
        when(execution.execute(request, "{\"req\":1}".getBytes())).thenThrow(new IOException("timeout"));

        assertThatThrownBy(() -> interceptor.intercept(request, "{\"req\":1}".getBytes(), execution))
                .isInstanceOf(IOException.class);
        verify(recorder).record("daraja-b2c", "Daraja B2C call", 7L, "{\"req\":1}", null, null);
    }

    @Test
    void skipsTheOauthPath() throws IOException {
        var interceptor = new ProviderTrafficCaptureInterceptor("daraja-b2c", "/oauth/token", "Daraja B2C call", Map.of(), recorder);
        when(request.getURI()).thenReturn(URI.create("https://api.safaricom.co.ke/oauth/token"));
        when(execution.execute(request, "creds".getBytes())).thenReturn(fakeResponse(200, "{}"));

        interceptor.intercept(request, "creds".getBytes(), execution);

        verifyNoInteractions(recorder);
    }
}
```

(`fakeResponse(status, body)` is a small test helper building a `ClientHttpResponse` stub — write it as a private method returning an anonymous/`ClientHttpResponse` implementation whose `getBody()` returns `new ByteArrayInputStream(body.getBytes())` and `getStatusCode()` returns `HttpStatusCode.valueOf(status)`.)

- [ ] **Step 7: Run the test to verify it fails**

Run: `./gradlew test --tests "com.stride.payout.provider.http.ProviderTrafficCaptureInterceptorTest"`
Expected: FAIL — `ProviderTrafficCaptureInterceptor` does not exist.

- [ ] **Step 8: Implement `ProviderTrafficCaptureInterceptor`**

`implements ClientHttpRequestInterceptor`, in `com.stride.payout.provider.http`, same constructor shape as `HttpPayloadLoggingInterceptor` (`client`/`oauthPath`/`defaultOperation`/`operationsByPath`) plus a final `ProviderOutboundCallRecorder recorder` parameter; reuse that class's private `extractPath`/`resolveOperation`-equivalent logic (copy it — the two classes are peers in the same package, not a shared base, since the plan does not require extracting one; see design doc, "not load-bearing either way"). Read the owning payout id the same way `HttpPayloadLoggingInterceptor` does: `Long payoutId = Optional.ofNullable(MDC.get(LogContext.PAYOUT_ID)).map(Long::valueOf).orElse(null)`. `intercept`: if `oauthPath` matches, skip straight to `execution.execute` with no recording (credentials are never captured, same as logging). Otherwise, read the full response body with the same peek-and-replay as `HttpPayloadLoggingInterceptor` — but since this interceptor's job is capture, not a bounded log line, read the *entire* body (`responseBody.readAllBytes()`, no `MAX_BODY_BYTES` cap — the design's whole point is the unredacted body) and wrap a fresh `ByteArrayInputStream` of those same bytes into the returned response, no `SequenceInputStream`/prefix-remaining split needed since nothing is being truncated. On success, call `recorder.record(client, operation, payoutId, new String(body, UTF_8), status, new String(fullBody, UTF_8))`. On `IOException`/`RuntimeException` from `execution.execute`, call `recorder.record(client, operation, payoutId, new String(body, UTF_8), null, null)` before rethrowing — mirroring `HttpPayloadLoggingInterceptor`'s `[Failure]` catch block.

- [ ] **Step 9: Run the test to verify it passes**

Run: `./gradlew test --tests "com.stride.payout.provider.http.ProviderTrafficCaptureInterceptorTest"`
Expected: PASS

- [ ] **Step 10: Wire the new interceptor into `ProviderHttpClients.create`**

Add `ProviderOutboundCallRecorder recorder` as the method's last parameter; add a second `.requestInterceptor(new ProviderTrafficCaptureInterceptor(client, oauthPath, defaultOperation, operationsByPath, recorder))` call alongside the existing one (order between the two does not matter — see design notes; each interceptor independently reads the full body it is given).

- [ ] **Step 11: Thread `recorder` through the three gateways and their two `@Bean` methods**

In each of `HttpDarajaB2cGateway`, `HttpDarajaReversalGateway`, `HttpImBankGateway`: add `ProviderOutboundCallRecorder recorder` as a new parameter on the convenience constructor (the one that calls `ProviderHttpClients.create(...)`), and pass it as `create(...)`'s new last argument. In `DarajaB2cConfiguration.darajaB2cGateway` and `.darajaReversalGateway`, and in `ImBankGatewayConfiguration`'s gateway `@Bean` method: add `ProviderOutboundCallRecorder recorder` as a new method parameter (Spring injects it) and forward it into the `new HttpXxxGateway(...)` call.

- [ ] **Step 12: Append the outbound table to the schema script**

Append to `database/provider_raw_traffic_mssql.sql`, inside its own `IF OBJECT_ID(...) IS NULL BEGIN ... END; GO` block, same style as Step 7 of Task 1:

```sql
IF OBJECT_ID(N'dbo.provider_outbound_call', N'U') IS NULL
BEGIN
    CREATE TABLE dbo.provider_outbound_call (
        id bigint IDENTITY(1,1) NOT NULL CONSTRAINT pk_provider_outbound_call PRIMARY KEY,
        created_at datetime2(3) NOT NULL CONSTRAINT df_provider_outbound_call_created DEFAULT SYSUTCDATETIME(),
        provider nvarchar(32) NOT NULL,
        operation nvarchar(80) NOT NULL,
        payout_id bigint NULL,
        request_body nvarchar(max) NOT NULL,
        response_status int NULL,
        response_body nvarchar(max) NULL
    );
    CREATE INDEX ix_provider_outbound_call_created ON dbo.provider_outbound_call (created_at);
    CREATE INDEX ix_provider_outbound_call_payout ON dbo.provider_outbound_call (payout_id);
END;
GO
```

- [ ] **Step 13: Run the full suite**

Run: `./gradlew test`
Expected: PASS

- [ ] **Step 14: Commit**

```bash
git add database/provider_raw_traffic_mssql.sql src/main/java/com/stride/payout/model/ProviderOutboundCall.java src/main/java/com/stride/payout/repository/ProviderOutboundCallRepository.java src/main/java/com/stride/payout/provider/http/ProviderOutboundCallRecorder.java src/main/java/com/stride/payout/provider/http/ProviderTrafficCaptureInterceptor.java src/main/java/com/stride/payout/provider/http/ProviderHttpClients.java src/main/java/com/stride/payout/provider/safke/b2c/HttpDarajaB2cGateway.java src/main/java/com/stride/payout/provider/safke/reversal/HttpDarajaReversalGateway.java src/main/java/com/stride/payout/provider/imbank/payout/HttpImBankGateway.java src/main/java/com/stride/payout/provider/safke/b2c/DarajaB2cConfiguration.java src/main/java/com/stride/payout/provider/imbank/payout/ImBankGatewayConfiguration.java src/test/java/com/stride/payout/provider/http/ProviderOutboundCallRecorderTest.java src/test/java/com/stride/payout/provider/http/ProviderTrafficCaptureInterceptorTest.java
git commit -m "feat(provider-http): capture every outbound provider request and response"
```
