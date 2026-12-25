# Stride Payout Service

Spring Boot 3.5 service for approved B2C payouts. Safaricom Daraja is the first provider. Each new payout method registers a `PayoutMethodHandler` for its provider code and method name. The handler validates its source account, currency, and recipient, then supplies the destination details stored with the payout; replay normalization must not depend on current account or bank eligibility. A new provider also implements `PayoutProvider` for submission and its own callback handling for settlement. Only an explicit `ProviderValidationException` raised before submission represents a definite local validation failure; other unexpected dispatch exceptions remain uncertain. Payout Service does not own a wallet.

The shared destination snapshot currently supports a normalized recipient, destination type,
delivery method, purpose, optional bank and account reference. A provider needing additional
durable submission attributes requires an explicit schema and snapshot design; it cannot safely
reconstruct those attributes from changing provider configuration.

## Request entry points

The merchant API is the only way a payout request enters this service; Collection no longer publishes `payout.requested` and nothing consumes it.

**Only Finance may call `/payout` and `/payout/**`.** Every request must carry Finance's shared secret in `X-Payout-Service-Token`, set from `PAYOUT_SERVICE_TOKEN` (`app.auth.finance.token`), compared in constant time. A blank configured token closes these routes to everyone, so set it, with the same value as Finance's, before enabling merchant creation. Merchant identity is still read from the proxy headers on top of this, except on a system payout (one with no merchant headers, below). Payout trusts the `payoutId` and quoted charges on a create as Finance's own, which is why no other caller may reach it.

Merchants do not call this service directly: they call Finance's `POST /api/v1/payouts`, which quotes, reserves the balance, mints the payout's public ID, and only then forwards the request here. Finance calls `POST /payout/quote` to price a payout and hold its total before anything is saved, then `POST /payout` to actually create it, passing the merchant's original body plus `payoutId`, `quotedCustomerCharges`, and `quotedMerchantCharges` from that quote; both calls carry the merchant's own headers, so organisation resolution is unchanged. All three of `payoutId`, `quotedCustomerCharges`, and `quotedMerchantCharges` are required on `POST /payout` (a missing one is a `400`), but not on `/payout/quote`, where they do not exist yet. `app.payout.merchant-creation.enabled=true` enables both routes for new requests; this service does not check balances itself, Finance's hold does, so enable it only as part of the Finance cutover (see Finance's README, Deployment, *Cutover checklist*). A replay of a payout already saved for that `merchantTransactionId` is answered from the saved payout without re-checking the creation switch, the service code or the payout-account assignment, so a Finance re-forward of an in-flight payout is never refused because configuration changed since; it still answers `409 PAYOUT_ID_CONFLICT` for another `payoutId`, and a replay with different details is refused as before. The POST body includes `merchantTransactionId`, `serviceCode`, `payoutAccountIdentifier`, `method`, `recipientIdentifier`, `recipientName`, `amount`, `currency`, and `reference`. `payoutAccountIdentifier` is the payout source's own number (`payout_account.identifier`: the B2C/B2B shortcode or bank account number) and is resolved only against the merchant's own assignments; an unknown or unassigned identifier, or one shared by two assigned accounts on different providers, is a `400`. The internal `payoutAccountId` is not accepted. A fee plan can change between quote and create: if the resolved charges no longer match what was quoted, `POST /payout` answers `409` with code `CHARGES_CHANGED` and saves nothing; a replay whose stored payout does not match the `payoutId` the caller now expects to reuse answers `409` with code `PAYOUT_ID_CONFLICT`. Read responses name the merchant (`merchantTradingName`, `merchantCode`), service (`serviceCode`), payout account (`payoutAccountIdentifier`, `payoutAccountName`), provider (`providerName`) and charge type (`chargeTypeCode`, `chargeTypeName`), read live with joins rather than stored on the payout; internal ids are not returned. The ops UNKNOWN worklist (`GET /ops/payouts/unknown`) carries the same names next to `merchantId`, since it spans merchants. `POST /ops/payouts/{publicId}/retry-proposal` prepares and prices a retry proposal for a payout that is `FAILED` with `resultCode=NOT_SENT`; any other status/result-code combination is a `409`, as is a payout saved before its delivery `method` was persisted (never guessed). It creates nothing — the response's `status` is always `PROPOSAL_ONLY` — and today there is no automated way for ops to submit it: ops may only call Finance's `POST /holds/float-funding`, never Finance's merchant payout endpoint, and Payout's own `POST /payout` answers only to Finance. Actually moving this money is a manual step outside this service: the merchant has to resubmit the transaction themselves through the normal Finance-fronted flow, using this response's fields (a `merchantTransactionId` deterministically derived from the failed payout's own ID, so calling this endpoint again for the same payout returns the identical proposal rather than a new one, and the current quoted charges). The retry log records when, the original payout's ID, and the generated reference — not which ops user triggered it, since the dashboard API key carries no per-user identity. `method` defaults to `mpesa` and the old `phone` field is accepted as an alias for `recipientIdentifier`. `applySystemCharges` and `applyProviderCharges` (booleans; absent means `true`) are accepted on both `/payout/quote` and `POST /payout`, and only Finance sets them. `applySystemCharges` covers every charge priced from a `charge_type` (`REVENUE`, `PASS_THROUGH`, `PAYABLE`); `applyProviderCharges` covers only the provider's tariff (see *Provider tariffs* below). The two never overlap, so a provider's cost must not also be set up as a `charge_type`. A merchant payout sends both `true`; a merchant refund sends `applySystemCharges=false` and `applyProviderCharges=true`; a suspense reversal sends both `false` (no charges, and total debit equals `amount`). Which merchant a request is sent as is decided by the **absence of merchant headers**, not by a flag. A request with merchant headers is that merchant's, priced from its merchant service's charges as described below, and needs a `serviceCode` (else `400`, `serviceCode is required`); one with no organisation claim and no `X-User-Id` / `X-User-Roles` (Finance's `X-Payout-Service-Token` only) is a system payout, resolved against the one merchant flagged `merchant.is_system`, using that merchant's `REFUND` service for a `type` of `REFUND` and its `REVERSAL` service for a `type` of `REVERSAL` (any `serviceCode` sent is replaced; any other `type`, or none, is a `400` and nothing is saved), and finding `payoutAccountIdentifier` among that merchant's assigned payout accounts, with the same eligibility checks as any merchant. With no merchant flagged it is a `409` (`system merchant not configured`). A system `REFUND` (an STK merchant refund, paid to the payer's number by B2C) may omit `payoutAccountIdentifier`: Payout then uses the system merchant's one active `B2C_SHORTCODE` account, and none or several is a `409` (`system refund account not configured`). The quote returns the account used, so Finance credits that account's float; merchant requests still require the identifier. The payout `type` changes only dispatch, and which provider tariff applies. Finance sends every suspense reversal as a system payout: `type` `REVERSAL` of the receipt's `providerTransactionId` (as `accountReference`), from the paybill shortcode the receipt came in on (as `payoutAccountIdentifier`), whether it came by STK or C2B; a suspense receipt is no longer refunded by B2C. Its `merchantTransactionId`, `suspense_case:<payoutId>`, is an ordinary reference: no prefix is reserved. `recipientIdentifier` is required except on a `REVERSAL`: a reversal with none (a C2B payer is known only by Safaricom's hash) is stored with destination type `TRANSACTION` and its original transaction ID as the destination, since Daraja reverses from the shortcode and needs no number, and no payee SMS is sent for it. Like Collection's `/charge` API, the merchant is resolved from the authenticated organisation claim supplied by the trusted proxy. The identity proxy must supply `organisationId` in the claims; requests without it receive 403. Never substitute a merchant ID from the request body. `merchantTransactionId` is the retry key. POST returns HTTP 202 and the public payout ID and current status; GET returns that merchant's current payout status. Finance's system caller (token only, no merchant headers) may read `GET /payout/{id}` for a payout of the system merchant, so it can check whether a refund or reversal it re-forwarded was saved: such a payout is `200`, one never saved is `404`, and another merchant's payout stays `403`. Every other read stays closed to it (`403`). The first supported method is M-Pesa B2C with a positive whole-unit KES amount.

`(merchantId, originReference)` is unique. The service validates eligibility, saves the payout and first attempt, commits, then calls Daraja. A redelivered request cannot claim an already-claimed attempt. A definite rejection fails the payout; an uncertain result remains `UNKNOWN` and is never resent automatically. Daraja's acknowledgement means queued. Its result callback settles the payout; queue timeout alone does not mean failure. Callback evidence is stored before application, including callbacks that arrive before the acknowledgement.

## Outbound results

When a payout reaches `SUCCESS` or `FAILED`, the transaction raises separate `finance.payout.result.v1` and `notification.payout.result.v1` events. Payout no longer publishes `payout.result_reported`: nothing consumed it and no route could create the suspense refund it reported on. Payout reports to Finance only; see `docs/platform-operations-contract.md`. The default Collection result exchange is `payout` and routing key is `payout.result_reported`; configure these and the queue to match Collection's actual environment. `PayoutMessagePublisher` sends them after commit using the configured RabbitMQ destinations. Finance receives payout ID, merchant ID, origin reference, requested amount, recipient amount, customer and merchant charges, total debit, currency, status, receipt, and failure code. Recipient amount is `amount - customer_charges` (the amount sent to Daraja); merchant charges are reported separately and included in total debit. Notification receives payout ID, merchant ID, origin reference, recipient, merchant reference, requested amount, recipient amount, currency, status, and receipt. Consumers should deduplicate by payout ID and status. Configure event destinations in Spring Cloud Config for nonlocal environments.

`providerFee` is not reported: Daraja's reversal result carries no charge that Payout reads. `DarajaReversalCallbackNormalizer` takes only `Amount` and the envelope's `TransactionID`, and no fixture in this repo includes a charge.

## Fees and operational reconciliation

Payout Service resolves active mandatory charge types and effective merchant-service overrides before creating a payout, then snapshots the calculated fee lines in `payout_charge`. When effective override windows overlap, the latest start wins; an older still-effective window resumes when the newer one ends. Each applicable fee must have exactly one matching, inclusive tier: missing or overlapping tiers reject the payout rather than charging an ambiguous or zero fee. Customer-paid charges reduce the Daraja amount; merchant-paid charges are not deducted from the recipient amount and are reported separately for the funding/ledger owner. The generated schema columns `recipient_amount` and `total_debit` remain the arithmetic source of truth.

There is deliberately no scheduled retry or reset for stale `CALLING` attempts. Operators should identify attempts whose `state = 'CALLING'` and `started_at` is older than the provider's documented response window, then reconcile each with the provider using its correlation/request identifiers and payout account. Do not reset the attempt or resubmit while provider settlement is uncertain; resolve it only through the approved operations process after provider evidence establishes whether funds moved. An amount-mismatched success callback is retained as `UNKNOWN` with reason `AMOUNT_MISMATCH`; subsequent callbacks are retained but cannot resolve it automatically. It requires manual reconciliation.

Terminal events are written to `payout_outbox_event` in the payout transaction and relayed after broker confirmation. Outbox state updates lock the row, but immediate delivery and polling on multiple instances can still publish the same event concurrently. Consumers must deduplicate by the stable event key because delivery is at least once.

## Provider tariffs

What a provider charges for each kind of send is data, not a setting. `provider_tariff` has one row per provider and `payout_type` (`PAYOUT`, `REFUND`, `REVERSAL`), pointing at a charge type of category `PROVIDER` (ledger code `PROVIDER_FEE`) and a banded `fee_plan` (the provider's published bands as `FLAT_BANDS` tiers), dated by `effective_from` / `effective_to`. When `applyProviderCharges` is true, Payout adds the tariff of the payout account's provider and the send's `type` as one charge line, paid by the merchant, so `totalDebit` grows by the fee; Finance credits it to the account the provider took it from. No row means no fee line, and two overlapping active rows for one provider and type are refused (`409` on create or update). Manage them under `/config/provider-tariffs` (`GET`, `POST`, `PATCH /{id}`, `POST /{id}/deactivate`), beside the fee plans. `database/provider_tariff_mssql.sql` allows the `PROVIDER` category and creates the table, with a DBA runbook for Safaricom's rows.

`effective_from` and `effective_to` are compared with the Payout service clock, whose zone is `Africa/Nairobi` (East Africa Time, `TimeConfig.ZONE`; the JVM default zone is set to match). Through `/config/provider-tariffs` they are sent and returned as East Africa Time local date-times. In the database they are stored in UTC (`hibernate.jdbc.time_zone: UTC`), so a row inserted by SQL, as in the runbook, must be dated in UTC (for example `SYSUTCDATETIME()`), not in East Africa Time: a value typed as local time in SQL takes effect three hours late.

**Create no `provider_tariff` row until Finance's merchant-refund build is live.** Payout reads an absent `applyProviderCharges` as `true`, so once a `PAYOUT` row exists every merchant payout from an older Finance gets a `PROVIDER_FEE` line, which that Finance cannot post: it refuses the result at capture, after the money has left. Apply the script whenever you like (with no rows there is no fee line), but add the rows only after the new Finance is deployed and after each merchant's fee plan has been checked for a provider cost already inside Stride's fee (see Finance's deployment guide, *Set up provider tariffs*).

## Configuration and schema

Production settings come from Spring Cloud Config. Local settings are in ignored `src/main/resources/application-local.yml`. Merchant API payouts need `app.payout.merchant-creation.enabled=true`, and Daraja needs `app.providers.saf-ke.b2c-enabled=true`. Finance's suspense reversals need no setting shared with Finance: the system merchant is data, set up once per environment from the DBA runbook in `database/system_merchant_mssql.sql` (add `merchant.is_system`, flag the platform organisation's merchant, give it a `REVERSAL` merchant service with no charges, and assign it a payout account for every paybill that reverses, identified by the paybill's shortcode). Daraja sends a reversal only when `app.providers.saf-ke.reversal-enabled=true` (off by default and independent of `b2c-enabled`; while off nothing is sent), and every paybill that reverses must be listed under `app.providers.saf-ke.paybills` with its shortcode, consumer key and secret, initiator name, security credential, command IDs, result and timeout URLs, and `reversal-result-url` and `reversal-timeout-url`; these are checked at startup when either switch is on. They are Payout's own provider credentials. The deployed config repo sets neither the switch nor the collection paybills today. Deploy Payout first, then Collection, then Finance: Payout accepts the two charge flags and the provider tariffs before anyone sends them. Provider tariff rows come last, after Finance (see *Provider tariffs*). Don't run Payout ahead of this Finance for longer than the deploy window: an older Finance's suspense reversal sends only the old `applyCharges=false`, which this Payout ignores, so it prices the reversal with charges and any tariff, and Finance refuses the quote. The merchant refunds need the system merchant's `REFUND` service and its one B2C account added to the same runbook (steps 2b and 4 of `database/system_merchant_mssql.sql`), and `database/provider_tariff_mssql.sql` applied. Daraja uses Collection's `app.providers.saf-ke` property shape. `payout_account.identifier` must match its configured shortcode and `payment_provider.code` must be `SAF_KE`. Local credentials are placeholders.

Daraja sends its B2C settlement result to the configured `ResultURL`: `/api/v1/callbacks/safke/b2c/confirmation`. This single URL serves every shortcode; the result body carries no account of its own, so the account is resolved by looking up the ConversationID against the attempt it was given to. This controller accepts only definitive result payloads; the old `/result`, token, and `/timeout` paths are no longer served. Daraja still requires a separate `QueueTimeOutURL` in the outbound request. Configure that URL to an operational handler outside this controller; a queue timeout is not settlement evidence. Recipient identifiers remain plain text in `payout_request.destination_account` and are omitted from normal logs.

Requires Java 25 and SQL Server 2025. Run `./gradlew --no-daemon build`. Flyway is disabled and its runtime dependency has been removed; Hibernate also has `ddl-auto: none`. The local profile connects to the SQL Server `payout` database on `localhost:1433` using `LOCAL_DB_USER` and `LOCAL_DB_PASSWORD`. Other environments can set `SPRING_DATASOURCE_URL`, `SPRING_DATASOURCE_USERNAME`, and `SPRING_DATASOURCE_PASSWORD`; the URL must select the `payout` database. Payout never calls Finance: Finance calls Payout, and Payout only reports to Finance. There is no Finance URL setting.

The converted SQL Server schema is loaded separately. Its snapshot predates the durable outbox, so apply [database/payout_outbox_mssql.sql](database/payout_outbox_mssql.sql) once to each SQL Server `payout` database. It was applied to the local database. The payout table is named `payout_request`; on a database that still has `payout`, run [database/payout_request_rename_mssql.sql](database/payout_request_rename_mssql.sql) before deploying. The SQL files under `src/main/resources/db/migration` are historical MySQL scripts and must not be run on SQL Server. Existing remote Config Server documents must also use SQL Server datasource and dialect settings; deployment environment variables should override any older MySQL settings. Apply [database/payout_type_mssql.sql](database/payout_type_mssql.sql) before deploying: it adds `payout_request.payout_type`, defaulting existing rows to `PAYOUT`. Apply [database/payout_method_mssql.sql](database/payout_method_mssql.sql) too: it adds `payout_request.method`, nullable with no default, since an existing row's delivery method is genuinely unknown. Apply [database/status_description_mssql.sql](database/status_description_mssql.sql) as well, **before** deploying the build with the status enums: it adds a nullable `status_description` to `bank`, `charge_type`, `merchant_webhook_endpoint` and `provider_tariff`, which now map to `StatusEntity` like every other table with a status. Without it every quote and payout fails with 500 (Finance answers merchants `503 PAYOUT_UNAVAILABLE`), as do the charge type, provider tariff and webhook endpoint configuration reads. It has no `USE` statement: connect to the payout database first. Apply [database/updated_at_mssql.sql](database/updated_at_mssql.sql) **before** deploying too: every table has both `created_at` and `updated_at`, and it adds `updated_at` (backfilled from `created_at`) to `country`, `currency`, `payout_charge`, `merchant_webhook_attempt`, `provider_payout_callback`, `provider_inbound_message`, `provider_outbound_call` and `payout_outbox_event`, which now map it. Without it every payout, callback, webhook attempt and outbox write fails. It also has no `USE` statement, and skips with a message any listed table that does not exist yet. Apply [database/reversal_transaction_destination_mssql.sql](database/reversal_transaction_destination_mssql.sql) as well: a suspense reversal has no recipient and is saved with `destination_type` `TRANSACTION` and `delivery_method` `MOBILE_MONEY`, which the old `ck_payout_delivery_method` refused, so every such reversal failed its insert and was never sent. It widens that check to allow it, needs no deploy, has no `USE` statement, and is safe to re-run.

**Apply `database/provider_raw_traffic_mssql.sql` before deploying**: it creates `provider_inbound_message` and `provider_outbound_call`, and the service writes to both unconditionally (every inbound provider callback and every outbound provider request/response, raw and unredacted) from the moment it starts. A capture failure is swallowed and never blocks the callback or provider call it came from, so deploying before the script runs doesn't break anything — it only means every callback and outbound call logs a `[NotCaptured]`/`[NotLinked]` warning and that traffic is never recorded. Run the script first so the capture isn't lost.

Bank/PesaLink providers, balance and status inquiries, batch approval, and merchant webhook sending remain future work.


## Formatting

Run `git config core.hooksPath .githooks` once per clone. The pre-commit hook then formats Java with
Spotless and re-stages the committed files; partially staged files are left as staged, with a warning.
CI fails on unformatted code; `./gradlew spotlessApply` fixes it.

## Asynchronous API payouts

**Apply `database/payout_async_mssql.sql` before deploying**: the service reads its columns.

`POST /payout` validates, saves and answers `202` with `PENDING`; it calls neither Finance nor a
provider. A worker (virtual threads, `app.payout.dispatch.max-in-flight`, default 20) sends it.
Read the outcome from `GET /payout/{id}` or the result events.

A payout that provably was not sent is retried for `app.payout.dispatch.retry-window` (default 5
minutes) and then fails with `NOT_SENT`. A disabled provider never fails one. New
payouts and result events are sent straight away. Backup timings: `poll-delay` (5s) and
`sweep-delay` (60s), under the same prefix. Missed result events are republished every
`app.outbox.poll-delay` (5s), once due:
the first retry waits `app.outbox.retry-delay` (30s), doubling up to an hour, and after
`app.outbox.max-attempts` (10) the event is given up and reported as `EVENT_UNDELIVERED`. Apply
`database/payout_outbox_retry_mssql.sql` before deploying. Alert on
`[Payout][ManualIntervention]`; its reasons are `NOT_SENT`, `OUTCOME_UNKNOWN`,
`STALE_CALL` (abandoned by a crash, never resent), `PROVIDER_DISABLED`, `LEGACY_UNSENT` (left
unsent before this change, never sent automatically) and `AMOUNT_MISMATCH`.

## Safaricom (Daraja) switch

`app.providers.saf-ke.b2c-enabled` defaults to `false`; the local profile sets it from
`DARAJA_B2C_ENABLED`, while development and production hardcode it directly in
`stride-config-repo` (currently `true` in dev, `false` in prod). While it is off nothing is sent
to Safaricom, the merchant API answers 503 for new or unsent payouts, queued requests are tried
five times and then dead-lettered, and callbacks for payouts already sent are still processed.
Daraja settings are validated at startup only when it is on. It does not affect M-PESA payouts
sent through I&M.

### Reversing an M-Pesa receipt

`POST /payout`/`POST /payout/quote` with `type: "REVERSAL"` calls Daraja's `TransactionReversal`
instead of sending an ordinary B2C payout. `accountReference` must be set to the original M-Pesa
receipt (`TransactionID`) being reversed; it is forwarded to Daraja and is required, non-blank, and
at most 20 characters — a reversal with none is refused before anything is saved. A suspense reversal
is sent with both charge flags off, so it prices at zero and the full original amount is reversed. A C2B
merchant refund is also a reversal, with `applyProviderCharges=true`, so the provider's tariff for `REVERSAL`
is added as a merchant-paid line. `app.providers.saf-ke.reversal-enabled` gates reversals
independently of `b2c-enabled` (also defaulting to `false`); either can be on while the other is
off. Daraja sends the reversal result to `POST /api/v1/callbacks/safke/reversal/confirmation`, a
separate path from the B2C callback above, reusing the same result envelope shape.

## I&M Bank payouts

Payout accounts whose provider is `IM_KE` are paid through the I&M Payment Gateway. `method` selects
the destination: `mpesa` (phone), `mpesa_till`, `mpesa_paybill` (with `accountReference`),
`im_account` (with `recipientName`) or `pesalink` (with `recipientName` and `bankCode`, below
1,000,000). Results arrive at `/callbacks/imke/payment/confirmation` and are matched to a payout by the
`bankReferenceId` in the body. Like the Daraja callback, the application doesn't authenticate it,
so restrict who can reach it at the network.

Configure `app.providers.im-ke` through the `IMBANK_*` variables in the `.env.example` templates
(local profile only — development and production hardcode `app.providers.im-ke.enabled` directly
in `stride-config-repo`, currently `false` in both). While it's off, nothing sends and the merchant
API answers 503 for a new or unsent I&M payout. Unsent ones stay `PENDING`: a queued request is
tried five times and then dead-lettered, so replay it after enabling I&M again. Callbacks for
payouts already sent are still processed.
`database/seed.sql` and `seed_config_mssql.sql` seed the provider and its payout account; on any
other database, run `database/imbank_seed_mssql.sql`. Only an explicit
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

## Deployment (development and production)

This service is deployed as part of the finance-fronted payout cutover: since `payoutId` and the quoted charges became mandatory on `POST /payout`, a merchant calling this service directly gets `400`, so follow the order in Finance's README (Deployment, *Cutover checklist*): DB script, config-repo merge, Finance, this service, then the Nginx switch.


Portainer deploys `docker/docker-compose.yml` from Git; it includes `docker/service.yml`, which lists
every setting the container gets as a `${NAME}` placeholder with no defaults of its own. Values come
from two places:

- `docker/stack.development.env` / `docker/stack.production.env` (committed): non-secret values -
  hosts, ports, URLs, the Spring profile, `TZ`. CI fails if either file sets a credential-looking
  name or a name `service.yml` doesn't read. Settings that don't vary per deploy (provider
  enable switches, timeouts, actuator exposure) are hardcoded directly in `stride-config-repo`
  instead.
- GitHub Environment secrets (`development`, `production`): everything secret, under exactly the
  names `service.yml` uses.

CI builds an image on every push to `development` (dev profile) or `main` (prod profile) and starts
`deploy.yml` for development; production is deployed by hand (Actions -> Deploy -> Run workflow), and
an earlier `image_sha` rolls back. `deploy.yml` merges the deployed commit's stack file with the
environment's secrets, sends them to the Git-based Portainer stack `stride-payout-service-<environment>`
(override with the `PORTAINER_STACK_NAME` variable), redeploys it, and waits until the container runs
the new image and reports healthy.

Secrets per environment: `CONFIG_SERVER_USER`, `CONFIG_SERVER_PASSWORD`, `SPRING_DATASOURCE_USERNAME`,
`SPRING_DATASOURCE_PASSWORD`, `RABBITMQ_USERNAME`, `RABBITMQ_PASSWORD`, `RABBITMQ_VHOST`,
`DASHBOARD_API_KEY` (required); `SIGNED_CLAIMS_PUBLIC_KEY`,
`DARAJA_B2C_CONSUMER_KEY`, `DARAJA_B2C_CONSUMER_SECRET`, `DARAJA_B2C_INITIATOR_NAME`,
`DARAJA_B2C_SECURITY_CREDENTIAL`, `IMBANK_CONSUMER_KEY`, `IMBANK_CONSUMER_SECRET`, `IMBANK_PUBLIC_KEY`
(optional while the provider is off). Deploy plumbing: `DOCKER_USERNAME`,
`DOCKER_TOKEN`, `PORTAINER_URL_<ENV>`, `PORTAINER_API_TOKEN_<ENV>`. The `PORTAINER_WEBHOOK_*` secrets
are no longer used.

For a manual run, put the secrets in `docker/<env>.secrets.env`
(git-ignored) and run `ENV=development docker compose --env-file development.secrets.env up -d` from
`docker/`.
