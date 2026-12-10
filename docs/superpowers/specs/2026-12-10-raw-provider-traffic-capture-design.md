# Raw provider traffic capture — design

**Repos:** stride-payout-service, stride-collection-service (stride-finance-service is out of
scope — it never talks to a payment provider directly; it only receives payout-service's
already-processed result event).

## Intent and why

Both services already capture *something* about provider traffic, but by deliberate design never
the raw bytes: payout-service's `provider_payout_callback` table stores a redacted summary plus a
SHA-256 hash of the inbound callback body (hash is for dedup only, not recovery); collection-service
has no inbox table at all for its STK/C2B callbacks; and in both services, outbound requests to
providers (and their raw responses) are only ever sanitized and logged, never persisted.

The team has reconsidered the hash-only call — it was a mistake — and wants the raw bytes back.
This session hit the gap twice: diagnosing a till failure needed the exact response Safaricom sent,
and a successful B2B till callback was silently dropped with "is not stored... reconcile by hand" —
literally the worst case this change closes.

## Goals

- Every inbound provider callback is captured in full, unconditionally, before any attempt to
  parse or validate it — so a callback that can't be understood is still on record, not lost.
- Every outbound request to a provider, and its raw response, is captured.
- Captured rows carry the owning payout/payment-request id when it's known, so a transaction's
  provider traffic can be looked up directly.
- Kept indefinitely, under the same access rules as the rest of the service's data — no new
  retention/purge mechanism, no extra masking (this is deliberately the one place meant to hold
  the unmasked truth).

## Non-goals / anti-goals

- No API endpoint or dashboard surfacing. DB-only for now; a UI is explicitly a later, separate
  piece of work.
- No change to `provider_payout_callback`'s existing redacted-summary-plus-hash role (matching,
  dedup, replay) — it keeps doing exactly what it does today. This is additive.
- No retroactive recovery of historical callbacks already reduced to a hash — that data is gone;
  this only changes what happens from here on.
- Never capture OAuth/token exchange calls — those bodies are credentials, not provider traffic,
  and the existing logging interceptor already excludes them for the same reason.
- A capture failure (DB hiccup) must never cause an inbound callback to fail its acknowledgement,
  or an outbound provider call to be skipped or delayed waiting on the write.

## Constraints

- **Correction after a plan-writing pass found the design doc wrong here:** both services run on
  SQL Server with Flyway explicitly disabled, not MySQL/Flyway as first written. `src/main/resources/db/migration/`
  in payout-service is dead — the README states outright those are "historical MySQL scripts and
  must not be run on SQL Server." Both services take schema changes the same way: hand-written,
  idempotent T-SQL scripts under `database/`, applied by hand to the already-loaded SQL Server
  database (see payout-service's `database/payout_outbox_mssql.sql` or collection-service's
  `database/received_payment_refund_mssql.sql` for the house style: `USE [db]; GO`, the `SET ANSI_*`
  block, `IF OBJECT_ID(...) IS NULL` / `IF COL_LENGTH(...) IS NULL` guards, named constraints,
  `GO`-separated batches). SQL Server has no unsigned integer types, so new columns use plain
  `bigint`, not `bigint unsigned` — the old MySQL baseline's types don't carry over.
- payout-service's real table is `dbo.payout_request` (not `payout` — that name is only in the
  dead MySQL baseline); `dbo.payout_account` keeps its name. Newer SQL-Server-native tables
  (`payout_outbox_event`) don't use FK constraints to other tables, favoring a plain nullable
  column instead — follow that, not `provider_payout_callback`'s older FK-constrained style.
- Both services already have a working, proven byte-capture technique for outbound calls
  (`HttpPayloadLoggingInterceptor`: peek the first N bytes, replay a response built from the
  prefix plus the unread rest) — reuse that technique, don't reinvent it.

## Approach (chosen: dedicated capture at each boundary, not the shared log filter)

Two new tables per service, not one shared polymorphic table — inbound and outbound rows don't
share a shape (inbound has no "response"; outbound usually knows its payout id upfront, inbound
usually doesn't), so forcing them into one table means a pile of nullable columns whose meaning
depends on a `direction` flag. Separate tables, same naming across both services:

**`provider_inbound_message`**
- `id`, `provider` (e.g. `SAF_KE`, `IM_KE`), `operation` (e.g. `"Daraja B2C callback"`,
  `"Daraja Reversal callback"`, `"I&M payment callback"`, `"Daraja STK callback"`,
  `"Daraja C2B confirmation"`), `raw_body`, `created_at`.
- `payout_id` (payout-service) / `payment_request_id` (collection-service), nullable: not known at
  capture time for most inbound traffic (the correlation is only discovered during parsing), filled
  in with a best-effort update if and when the normal processing path resolves it. For a callback
  that can never be parsed, this column simply stays null forever — the row's existence, searchable
  by `provider`/`operation`/`created_at`, is the whole point.

**`provider_outbound_call`**
- `id`, `provider`, `operation`, `payout_id` / `payment_request_id` (read from the same MDC value
  `HttpPayloadLoggingInterceptor` already logs, so usually known at capture time), `request_body`,
  `response_status` (nullable — null on transport failure), `response_body` (nullable, same
  reason), `created_at`.

### Inbound: capture first, before any parsing

payout-service's three callback endpoints (Daraja B2C/B2B, Daraja Reversal, I&M) already take the
body as a raw `String` and parse it by hand — capture is a one-line addition at the very top of
each, before `adapter.normalizeResult(...)` is called. For the two `@Async` processors (B2C,
Reversal), that's the first line of `processCallback`, not the controller — the controller's job is
still to acknowledge the provider immediately, and capture must never sit in front of that ack.

collection-service's two endpoints (`/stk`, `/c2b/confirmation`) currently take a typed, `@Valid`
DTO, so Spring has already parsed and validated the body before any of our code runs — a body that
fails validation never reaches a line we control, so it can't be captured as written today. **My
call:** change both to take the raw `String` first, parse and validate by hand inside the handler
(mirroring payout-service's own existing pattern for exactly this reason), and capture before that
parse. This is the one place in this change that risks silently weakening validation, so it needs
its own test per field that `@Valid` used to enforce — e.g. a malformed STK callback that used to
fail with a 400 from Bean Validation must still fail the same way after the change, just raised by
hand instead of by the framework.

### Outbound: one new interceptor, not per-gateway changes

Every outbound gateway in both services already funnels through exactly one shared RestClient
construction point per service — `ProviderHttpClients.create(...)` in payout-service (used by
Daraja B2C/B2B, Daraja Reversal, and both of I&M's clients), and `DarajaRestClientConfig` in
collection-service. Adding a second interceptor there — a new one, alongside the existing
`HttpPayloadLoggingInterceptor`, not replacing it — covers every current provider integration in
one line per service, with no gateway class touched at all. It shares that interceptor's
oauth-path exclusion (same constructor shape: client, oauthPath, defaultOperation,
operationsByPath) so token exchanges are never captured.

**Where the owning id comes from, per service** (resolved after a builder check found this wasn't
symmetric — see below): in payout-service, `PayoutDispatchWorker` already puts the numeric
`payoutId` into MDC before every outbound send, so the new interceptor reads it exactly as
`HttpPayloadLoggingInterceptor` does. collection-service has no such key — its own MDC carries only
`reference_code` (`LogContext`), a string that isn't reliably 1:1 with one `payment_request` row.
**My call, confirmed:** add a new MDC key carrying the numeric `payment_request_id`, set at
`DarajaStkPushAdapter.send(PushAttemptContext)` and `.query(PushStatusCheck)` — both already carry
`paymentRequestId` directly (`PushAttemptContext.paymentRequestId`,
`PushStatusCheck.paymentRequestId`), so this is a scope opened around the existing provider call in
each method, not new plumbing to find the id. The new interceptor reads this key the same way
payout-service's reads `payoutId`.

### Why not capture at the shared `HttpPayloadLoggingFilter`/interceptor layer generically

Rejected for inbound specifically: when a callback first arrives, the owning payout/payment-request
id isn't in MDC yet — it's only discovered during parsing — so a filter sitting in front of every
inbound request can't tie a row to a transaction the way capturing inside the processor (right
before parsing, in the business code that's about to discover that id) can. It would also have to
duplicate the controller-level knowledge of "which paths are actually a provider callback" that
already lives at each `@RequestMapping`, rather than reuse it. Outbound doesn't have this problem
(MDC is already set by the time we call out), which is why the interceptor approach is used there.

## What's left to the builder

- Exact Flyway SQL for payout-service's `V10` (table + FK to `payout`/`payout_account`, indexes
  mirroring `provider_payout_callback`'s style: one on `created_at` for time-range lookups, one on
  the owning id).
- Exact hand-written T-SQL for collection-service, following `received_payment_refund_mssql.sql`'s
  house style exactly (guard clause, `PRINT`/`GO`, the `sqlcmd` comment).
- The entity/repository/service classes for both new tables, in both services (4 tables total).
- Whether to extract the operation-name-resolution and oauth-skip logic out of
  `HttpPayloadLoggingInterceptor` into something both interceptors share, or just duplicate the
  small amount of logic in the new one — not load-bearing either way; the implementer's call.
- The best-effort backfill of `payout_id`/`payment_request_id` onto an inbound row once resolved:
  threading the new row's id through the existing call chain (e.g.
  `DarajaB2cCallbackProcessor.processCallback` captures the row, gets its id back, passes it into
  `PayoutCallbackService.receiveByCorrelation(...)` so the existing persistence step can backfill it
  in the same transaction) is the natural shape, but the exact signature is the plan's call.
