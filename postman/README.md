# Stride Payout Service Postman collection

`stride-payout-service.postman_collection.json` covers the whole HTTP surface:

| Folder | Auth | What it exercises |
|---|---|---|
| Health | none | `/actuator/health` |
| Payouts (merchant, proxy claims) | `X-Payout-Service-Token`, then `X-User-Id`, `X-User-Roles`, `X-User-Grants` | quote, create, idempotent retry, re-quote of an existing transaction, conflicting reuse of a transaction ID or payoutId, read, cross-organisation read, validation, missing quoted fields, missing claims, missing service token |
| Daraja B2C callbacks | none on the route | success result, replayed result, failure result, success without `TransactionAmount`, malformed body |
| Dashboard config | `X-Dashboard-Api-Key` | currencies, countries, fee plans, fee plan tiers, charge types, merchant service charges, merchant webhook endpoints, merchant settings |
| Identity reference sync | `X-Identity-Service-Token` | currency and country upserts by Identity's id, path/body id mismatch, a code already held by another id, a country whose currency isn't synced, missing token |
| Identity merchant sync | `X-Identity-Service-Token` | merchant upsert by organisation ID, idempotent re-sync, missing token, unknown country, missing fields |

Import the collection into Postman, or run it from the CLI:

```sh
newman run postman/stride-payout-service.postman_collection.json \
  --env-var dashboardApiKey=<local dashboard key> \
  --env-var payoutServiceToken=<PAYOUT_SERVICE_TOKEN the service was started with> \
  --env-var identityServiceToken=<APP_AUTH_IDENTITY_SYNC_TOKEN the service was started with>
```

## Variables

`baseUrl` defaults to `http://127.0.0.1:8080/api/v1`. Check that the process on that
port is this service before running the dashboard folder, because its requests create
and change data. Payout answers `/payout/**` only to Finance, so every merchant request sends `X-Payout-Service-Token`:
set `payoutServiceToken` to the `PAYOUT_SERVICE_TOKEN` the service was started with (a blank token refuses every call)
and keep it out of Git. Set `dashboardApiKey` to the local profile's dashboard key and keep it
out of Git. Set `identityServiceToken` to the `APP_AUTH_IDENTITY_SYNC_TOKEN` the service was started with
before running either Identity folder, and keep it out of Git. Run the reference-sync folder
before the merchant-sync folder: a merchant's country and currency must already exist. Other variables default to the local seed data (organisation `1001`, merchant
`1`, merchant service `1`, payout account `1`). Requests store the IDs they create
(`payoutId`, `feePlanId`, `tierId`, `createdChargeTypeId`, `webhookEndpointId`) so later
requests chain without editing.

## Running order

Run folders top to bottom. Within Dashboard config, run Fee plans before Fee plan tiers,
and Charge types before Merchant service charges, because they use the IDs those requests
create. The create, update and delete requests change local data.

## Payouts and callbacks

Every create is quoted first, the way Finance does it. `POST /payout/quote` prices the request
without saving anything; `POST /payout` then has to send `payoutId` (chosen by the caller) and the
quoted `quotedCustomerCharges` / `quotedMerchantCharges`, or it answers `400`. If the charges have
changed since the quote, create answers `409 CHARGES_CHANGED`, and a replay with a different
`payoutId` answers `409 PAYOUT_ID_CONFLICT`. "Quote payout" generates `merchantTransactionId` and
`payoutId` and stores `quotedCustomerCharges` / `quotedMerchantCharges`, so run it before "Create
payout". A quote for a transaction that already has a payout returns its `existingPayoutId`.

Create answers `202` with `PENDING`; the payout is sent in the background, so wait a moment before
"Get payout" or a callback request.

A payout is only accepted
when its route is active: the merchant, merchant service, payout account assignment and
provider must all be `ACTIVE`, and the provider code must be one the service supports.
Merchant creation also needs `app.payout.merchant-creation.enabled=true`
(`APP_PAYOUT_MERCHANT_CREATION_ENABLED`), which is off by default. Daraja payouts also need
`LOCAL_DARAJA_B2C_ENABLED=true`, otherwise they get 503; the Daraja settings must then be complete,
including `LOCAL_DARAJA_TIMEOUT_URL`. To drive a payout to a result without calling Safaricom,
point `LOCAL_DARAJA_BASE_URL` at a local stub that answers the OAuth and B2C endpoints.

To settle a payout, set `conversationId` to the `ConversationID` the B2C call returned
(the stub chooses it locally), then send "Result - success" or "Result - failure". A
success result must carry `TransactionAmount`. Replaying a result is acknowledged and
does not change the payout again. A body that cannot be understood at all (bad JSON, no
`ConversationID`, a success with no `TransactionAmount`) is dropped and still acknowledged
with `200` — nothing is stored for it, and Safaricom is not made to retry something no
retry can fix; check the `[DarajaB2cCallback][Dropped]` log line.

The callback route currently has no credential check: `/callbacks/safke/b2c/**` is
`permitAll` and nothing in the adapter or callback service verifies a token. Keep it off
public networks until a check is added.

## I&M Bank

The I&M folder submits all five payout types and sends callbacks. Callbacks go to `PUT` or `POST
/callbacks/imke/payment/confirmation` and are matched by `bankReferenceId`; a reference no payout
carries gets `404`.

The folder's pre-request script quotes each payout request before it is sent: it sets a fresh
`imTransactionId` and `imRequestPayoutId`, calls `/payout/quote` with the same body and headers,
and fills `imQuotedCustomerCharges` / `imQuotedMerchantCharges`. If that quote fails, the create
goes out with zero charges and the console shows the quote's status.
