# Local API smoke run

Import `stride-payout-service.postman_collection.json` into Postman. Set the
`dashboardApiKey` collection variable to the local profile's dashboard key.
The `baseUrl` variable defaults to `http://127.0.0.1:8080/api/v1`.

Start Payout with the `local` profile and enable request controllers for this
run with `LOCAL_PAYOUT_PROCESSING_ENABLED=true`. Keep
`LOCAL_DARAJA_B2C_ENABLED=false` so a smoke run cannot submit a B2C request
to Daraja. The collection exercises health, dashboard reads, proxy claim
handling, request validation, and malformed callback payloads. It does not
create a payout or verify provider settlement.

The equivalent CLI command is:

```sh
postman collection run postman/stride-payout-service.postman_collection.json \
  --environment /path/to/local-postman-environment.json
```

The environment file should contain `dashboardApiKey`; keep it outside Git.
