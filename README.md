# Stride Payout Service

Spring Boot 3.5 service for approved B2C payouts. Safaricom Daraja is the first provider. Each new payout method registers a `PayoutMethodHandler` for its provider code and method name. The handler validates its source account, currency, and recipient, then supplies the destination details stored with the payout. A new provider also implements `PayoutProvider` for submission and its own callback handling for settlement. Payout Service does not own a wallet.

## Request entry points

Collection publishes `payout.requested` with `merchantId`, `merchantServiceId`, `payoutAccountId`, `originReference`, `method`, `recipientIdentifier`, `recipientName`, `amount`, `currency`, and `reference`. Collection must include the three IDs and approve/fund the request before publishing it. The Collection producer must be aligned to this required-ID contract before enabling the integration.

Authenticated merchants may query `GET /api/v1/payouts/{payoutId}`. Merchant `POST /api/v1/payouts` is disabled by default; `app.payout.merchant-creation.enabled=true` enables it, but **must not be enabled for merchant traffic until an upstream funding approval and reservation mechanism is integrated**. This service does not check balances. The POST body includes `merchantTransactionId`, `serviceCode`, `payoutAccountIdentifier`, `method`, `recipientIdentifier`, `recipientName`, `amount`, `currency`, and `reference`. `payoutAccountIdentifier` is the payout source's own number (`payout_account.identifier`: the B2C/B2B shortcode or bank account number) and is resolved only against the merchant's own assignments; an unknown or unassigned identifier, or one shared by two assigned accounts on different providers, is a `400`. The internal `payoutAccountId` is not accepted. Read responses name the account, service and charge type by `payoutAccountIdentifier`, `serviceCode` and `chargeTypeCode`; internal ids are not returned. `method` defaults to `mpesa` and the old `phone` field is accepted as an alias for `recipientIdentifier`. The `suspense_case:` reference prefix is reserved for Collection. Like Collection's `/charge` API, the merchant is resolved from the authenticated organisation claim supplied by the trusted proxy. The identity proxy must supply `organisationId` in the claims; requests without it receive 403. Never substitute a merchant ID from the request body. `merchantTransactionId` is the retry key. POST returns HTTP 202 and the public payout ID and current status; GET returns that merchant's current payout status. The first supported method is M-Pesa B2C with a positive whole-unit KES amount.

`(merchantId, originReference)` is unique. The service validates eligibility, saves the payout and first attempt, commits, then calls Daraja. A redelivered request cannot claim an already-claimed attempt. A definite rejection fails the payout; an uncertain result remains `UNKNOWN` and is never resent automatically. Daraja's acknowledgement means queued. Its result callback settles the payout; queue timeout alone does not mean failure. Callback evidence is stored before application, including callbacks that arrive before the acknowledgement.

## Outbound results

When a payout reaches `SUCCESS` or `FAILED`, the transaction raises separate `finance.payout.result.v1` and `notification.payout.result.v1` events. Collection-origin suspense refunds whose origin reference begins `suspense_case:` also raise `payout.result_reported` for Collection; general reversal and merchant API payouts do not. The default Collection result exchange is `payout` and routing key is `payout.result_reported`; configure these and the queue to match Collection's actual environment. `PayoutMessagePublisher` sends them after commit using the configured RabbitMQ destinations. Finance receives payout ID, merchant ID, origin reference, requested amount, recipient amount, customer and merchant charges, total debit, currency, status, receipt, and failure code. Recipient amount is `amount - customer_charges` (the amount sent to Daraja); merchant charges are reported separately and included in total debit. Notification receives payout ID, merchant ID, origin reference, recipient, merchant reference, requested amount, recipient amount, currency, status, and receipt. Consumers should deduplicate by payout ID and status. Configure event destinations in Spring Cloud Config for nonlocal environments.

## Fees and operational reconciliation

Payout Service resolves active mandatory charge types and effective merchant-service overrides before creating a payout, then snapshots the calculated fee lines in `payout_charge`. When effective override windows overlap, the latest start wins; an older still-effective window resumes when the newer one ends. Each applicable fee must have exactly one matching, inclusive tier: missing or overlapping tiers reject the payout rather than charging an ambiguous or zero fee. Customer-paid charges reduce the Daraja amount; merchant-paid charges are not deducted from the recipient amount and are reported separately for the funding/ledger owner. The generated schema columns `recipient_amount` and `total_debit` remain the arithmetic source of truth.

There is deliberately no scheduled retry or reset for stale `CALLING` attempts. Operators should identify attempts whose `state = 'CALLING'` and `started_at` is older than the provider's documented response window, then reconcile each with the provider using its correlation/request identifiers and payout account. Do not reset the attempt or resubmit while provider settlement is uncertain; resolve it only through the approved operations process after provider evidence establishes whether funds moved. An amount-mismatched success callback is retained as `UNKNOWN` with reason `AMOUNT_MISMATCH`; subsequent callbacks are retained but cannot resolve it automatically. It requires manual reconciliation.

Monitor the Collection payout request dead-letter queue. Requests rejected before a payout row exists have no payout result or automatic release of upstream funding. Reconcile them manually with the funding owner; do not assume a dead-lettered request was refunded. An automated rejection result requires a coordinated Collection/Finance contract.

Terminal events are written to `payout_outbox_event` in the payout transaction and relayed after broker confirmation. Consumers must deduplicate by the stable event key because delivery is at least once.

## Configuration and schema

Production settings come from Spring Cloud Config. Local settings are in ignored `src/main/resources/application-local.yml`. Merchant API payouts need `app.payout.merchant-creation.enabled=true`, and Daraja needs `app.providers.saf-ke.b2c-enabled=true`. Daraja uses Collection's `app.providers.saf-ke` property shape. `payout_account.identifier` must match its configured shortcode and `payment_provider.code` must be `SAF_KE`. Local credentials are placeholders.

Daraja sends its B2C settlement result to the configured `ResultURL`: `/api/v1/callbacks/safke/b2c/{accountId}/confirmation`. This controller accepts only definitive result payloads; the old `/result`, token, and `/timeout` paths are no longer served. Daraja still requires a separate `QueueTimeOutURL` in the outbound request. Configure that URL to an operational handler outside this controller; a queue timeout is not settlement evidence. Recipient identifiers remain plain text in `payout_request.destination_account` and are omitted from normal logs.

Requires Java 25 and SQL Server 2025. Run `./gradlew --no-daemon build`. Flyway is disabled and its runtime dependency has been removed; Hibernate also has `ddl-auto: none`. The local profile connects to the SQL Server `payout` database on `localhost:1433` using `LOCAL_DB_USER` and `LOCAL_DB_PASSWORD`. Other environments can set `SPRING_DATASOURCE_URL`, `SPRING_DATASOURCE_USERNAME`, and `SPRING_DATASOURCE_PASSWORD`; the URL must select the `payout` database. Set `FINANCE_BASE_URL` and a shared `FINANCE_API_TOKEN` before enabling provider dispatch.

The converted SQL Server schema is loaded separately. Its snapshot predates the durable outbox, so apply [database/payout_outbox_mssql.sql](database/payout_outbox_mssql.sql) once to each SQL Server `payout` database. It was applied to the local database. The payout table is named `payout_request`; on a database that still has `payout`, run [database/payout_request_rename_mssql.sql](database/payout_request_rename_mssql.sql) before deploying. The SQL files under `src/main/resources/db/migration` are historical MySQL scripts and must not be run on SQL Server. Existing remote Config Server documents must also use SQL Server datasource and dialect settings; deployment environment variables should override any older MySQL settings.

Bank/PesaLink providers, balance and status inquiries, batch approval, and merchant webhook sending remain future work.


## Asynchronous API payouts

**Apply `database/payout_async_mssql.sql` before deploying**: the service reads its columns.

`POST /payouts` validates, saves and answers `202` with `PENDING`; it calls neither Finance nor a
provider. A worker (virtual threads, `app.payout.dispatch.max-in-flight`, default 20) sends it.
Read the outcome from `GET /payouts/{id}` or the result events. Collection requests are unchanged.

A payout that provably was not sent is retried for `app.payout.dispatch.retry-window` (default 5
minutes) and then fails with `NOT_SENT`. A disabled provider never fails one. If the last try was a
Finance timeout it stays `PENDING`, because a hold may still appear; that alert is raised once. New
payouts and result events are sent straight away. Backup timings: `poll-delay` (5s) and
`sweep-delay` (60s), under the same prefix. Missed result events are republished every
`app.outbox.poll-delay` (5s), once due:
the first retry waits `app.outbox.retry-delay` (30s), doubling up to an hour, and after
`app.outbox.max-attempts` (10) the event is given up and reported as `EVENT_UNDELIVERED`. Apply
`database/payout_outbox_retry_mssql.sql` before deploying. Alert on
`[Payout][ManualIntervention]`; its reasons are `NOT_SENT`, `FINANCE_TIMEOUT`, `OUTCOME_UNKNOWN`,
`STALE_CALL` (abandoned by a crash, never resent), `PROVIDER_DISABLED`, `LEGACY_UNSENT` (left
unsent before this change, never sent automatically) and `AMOUNT_MISMATCH`.

## Safaricom (Daraja) switch

`app.providers.saf-ke.b2c-enabled` defaults to `false`. Set it to `true` wherever M-PESA B2C payouts
must be sent, including central configuration. While it is off nothing is sent to Safaricom, the
merchant API answers 503 for new or unsent payouts, queued requests are tried five times and then
dead-lettered, and callbacks for payouts already sent are still processed. Daraja settings are
validated at startup only when it is on. It does not affect M-PESA payouts sent through I&M.

## I&M Bank payouts

Payout accounts whose provider is `IM_KE` are paid through the I&M Payment Gateway. `method` selects
the destination: `mpesa` (phone), `mpesa_till`, `mpesa_paybill` (with `accountReference`),
`im_account` (with `recipientName`) or `pesalink` (with `recipientName` and `bankCode`, below
1,000,000). Results arrive at `/callbacks/imbank/{payoutAccountId}/{secret}`; the secret is the only
authentication, so keep it long, random and out of logs, including proxy access logs.

Configure `app.providers.im-ke` through the `IMBANK_*` variables in the `.env.example` templates.
`IMBANK_ENABLED=false` stops every send, and the merchant API answers 503 for a new or unsent I&M
payout. Unsent ones stay `PENDING`: a queued request is tried five times and then dead-lettered, so
replay it after enabling I&M again. Callbacks for payouts already sent are still processed.
Run `database/imbank_seed_mssql.sql` to add the provider and its payout account. Only an explicit
failure, or HTTP 400, 401 or 403 without a response code, fails a payout. Anything else unclear stays
`UNKNOWN` and is never resent: I&M has no status query, so reconcile those by hand. Non-local
profiles need the same `app.providers.im-ke` block in the central configuration repository.

## Central configuration (dev and prod)

The service bootstraps from `src/main/resources/application.yml`. With
`SPRING_PROFILES_ACTIVE=dev` or `prod`, it requires `CONFIG_SERVER_URL`,
`CONFIG_SERVER_USER`, and `CONFIG_SERVER_PASSWORD` and loads
`stride-payout-service/application.yml` plus `application-<profile>.yml` from
`stride-config-repo`. The client fails startup if Config Server is unavailable.

The `local` profile does not contact Config Server. Its `application-local.yml`
remains in this service. Set local database and broker credentials with the
`LOCAL_*` variables documented in that file. Database migrations remain disabled.
Shared defaults needed by local runs are in `application-local-base.yml`; this file is imported only by the local profile.
