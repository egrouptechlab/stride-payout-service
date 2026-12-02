# Stride Payout Service Postman collection

`stride-payout-service.postman_collection.json` covers the whole HTTP surface:

| Folder | Auth | What it exercises |
|---|---|---|
| Health | none | `/actuator/health` |
| Payouts (merchant, proxy claims) | `X-User-Id`, `X-User-Roles`, `X-User-Grants` | create, idempotent retry, conflicting reuse of a transaction ID, read, cross-organisation read, validation, missing claims |
| Daraja B2C callbacks | none on the route | success result, replayed result, failure result, success without `TransactionAmount`, malformed body |
| Dashboard config | `X-Dashboard-Api-Key` | currencies, countries, fee plans, fee plan tiers, charge types, merchant service charges, merchant webhook endpoints, merchant settings |

Import the collection into Postman, or run it from the CLI:

```sh
newman run postman/stride-payout-service.postman_collection.json \
  --env-var dashboardApiKey=<local dashboard key>
```

## Variables

`baseUrl` defaults to `http://127.0.0.1:8080/api/v1`. Check that the process on that
port is this service before running the dashboard folder, because its requests create
and change data. Set `dashboardApiKey` to the local profile's dashboard key and keep it
out of Git. Other variables default to the local seed data (organisation `1001`, merchant
`1`, merchant service `1`, payout account `1`). Requests store the IDs they create
(`payoutId`, `feePlanId`, `tierId`, `createdChargeTypeId`, `webhookEndpointId`) so later
requests chain without editing.

## Running order

Run folders top to bottom. Within Dashboard config, run Fee plans before Fee plan tiers,
and Charge types before Merchant service charges, because they use the IDs those requests
create. The create, update and delete requests change local data.

## Payouts and callbacks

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

The I&M folder submits all five payout types and sends callbacks. Set `imPayoutAccountId` to the
`IM_KE` payout account and `imCallbackSecret` to `IMBANK_CALLBACK_SECRET`; keep the secret out of
Git. `PUT` or `POST /callbacks/imbank/{payoutAccountId}/{secret}` is authenticated by that secret.
