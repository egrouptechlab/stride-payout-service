#!/usr/bin/env bash
# End-to-end run of every flow in postman/stride-payout-service.postman_collection.json against a
# real instance of this service, with Finance, Daraja and I&M replaced by e2e/stub.mjs.
#
#   e2e/run.sh
#
# Needs: Docker (the `sqlserver` container with the seeded `payout` database), Java 25, node/npx.
# Starts: local RabbitMQ (docker/docker-compose.local.yml), the stub on 127.0.0.1:9099, and the
# service on :8080 wired to both - never the shared CloudAMQP broker the local profile defaults to.
#
# Stages, in flow order. Newman's --export-collection drops variables set by scripts, so IDs one
# stage needs from another are read back from the database or the stub and passed with --env-var:
#   1 setup     health + dashboard config (currencies, countries, fee plans/tiers, charge types,
#               merchant service charges, webhook endpoints, merchant settings)
#   2 payouts   create / idempotent retry / conflict / reads / validation / auth
#   3 daraja    settle the created payout with the ConversationID the stub handed out -> SUCCESS
#   4 imbank    all five I&M methods, then PROCESSED on one -> SUCCESS, FAILED on another -> FAILED
#   5 ops       reconciliation listing
#   6 events    outbox rows published and result messages on the local queues
#
# The setup stage writes to the local database (new fee plan, charge type, merchant service charge,
# webhook endpoint on every run), exactly as running the collection by hand does.
set -uo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
OUT="$ROOT/build/e2e"
COLLECTION="$ROOT/postman/stride-payout-service.postman_collection.json"
STUB_PORT=9099
APP_PORT=8080
BASE="http://127.0.0.1:$APP_PORT/api/v1"
STUB="http://127.0.0.1:$STUB_PORT"
DASHBOARD_KEY="e2e-dashboard-key"
IM_SECRET="$(openssl rand -hex 24)" # ImBankConfig requires >= 32 characters
IM_ACCOUNT_ID=5
IM_ACCOUNT_IDENTIFIER=IMLOCAL0001
DARAJA_SHORTCODE=600111
NEWMAN=(npx -y newman@6)

rm -rf "$OUT" && mkdir -p "$OUT"
FAILURES=()
PIDS=()

log()  { printf '\n\033[1m== %s\033[0m\n' "$*"; }
pass() { printf '  \033[32mPASS\033[0m %s\n' "$*"; }
fail() { printf '  \033[31mFAIL\033[0m %s\n' "$*"; FAILURES+=("$*"); }
die()  { printf '\033[31m%s\033[0m\n' "$*"; exit 2; }

RUN_CHARGE_TYPE_ID=""
cleanup() {
  # The setup stage assigns a new CUSTOMER charge to merchant service 1 on every run. End it here,
  # pass or fail, so charges don't stack up across runs. There is no API for ending one.
  # A one-second window at effective_from (it never matches now) rather than "now": the service binds
  # its UTC clock through hibernate.jdbc.time_zone=UTC, which shifts it by the JVM zone offset.
  if [ -n "$RUN_CHARGE_TYPE_ID" ]; then
    sql "update merchant_service_charge set effective_to = dateadd(second, 1, effective_from), updated_at = SYSUTCDATETIME()
         where charge_type_id = $RUN_CHARGE_TYPE_ID and effective_to is null" >/dev/null \
      && echo "  cleanup: ended merchant service charge for charge type $RUN_CHARGE_TYPE_ID"
  fi
  for pid in "${PIDS[@]:-}"; do [ -n "$pid" ] && kill "$pid" 2>/dev/null; done
}
trap cleanup EXIT

SQLCMD="$(docker exec sqlserver bash -lc 'ls -d /opt/mssql-tools*/bin | head -1')/sqlcmd"
sql() {
  docker exec sqlserver "$SQLCMD" -C -S localhost -U "${LOCAL_DB_USER:-sa}" -P "${LOCAL_DB_PASSWORD:-YourStr0ng!Passw0rd}" \
    -d payout -h -1 -W -s '|' -Q "SET NOCOUNT ON; $1" | sed '/^$/d'
}
json() { node -e "let d='';process.stdin.on('data',c=>d+=c).on('end',()=>{const j=JSON.parse(d);console.log(($1)(j)??'')})"; }
stub_calls() { curl -fsS "$STUB/_stub/calls" | json "j=>JSON.stringify(j.filter(c=>c.path==='$1'))"; }
count_calls() { curl -fsS "$STUB/_stub/calls" | json "j=>j.filter(c=>c.path==='$1').length"; }

wait_for() { # wait_for <seconds> <description> <command...>
  local limit=$1 what=$2; shift 2
  for ((i = 0; i < limit; i++)); do "$@" >/dev/null 2>&1 && return 0; sleep 1; done
  fail "timed out after ${limit}s waiting for $what"; return 1
}
calls_at_least() { [ "$(count_calls "$1")" -ge "$2" ]; }
# Checks key payouts by the numeric payout_request.id: public_id is stored as binary, so its text
# form only exists as the UUID the API and outbox business_key use (see payout_uuid).
payout_status() { sql "select status from payout_request where id = $1"; }
payout_uuid() { sql "select lower(convert(varchar(34), public_id, 2)) from payout_request where id = $1" \
  | sed -E 's/^(.{8})(.{4})(.{4})(.{4})(.{12})$/\1-\2-\3-\4-\5/'; }
status_is() { [ "$(payout_status "$1")" = "$2" ]; }
expect_status() { # expect_status <publicId> <status> <label>
  if wait_for 20 "$3 to reach $2" status_is "$1" "$2"; then pass "$3 is $2"; else fail "$3 is $(payout_status "$1"), expected $2"; fi
}

newman_stage() { # newman_stage <name> <input collection> [newman args...]
  local name=$1 input=$2; shift 2
  log "newman: $name"
  "${NEWMAN[@]}" run "$input" --reporters cli,junit --reporter-junit-export "$OUT/$name.xml" \
    --env-var "baseUrl=$BASE" \
    --env-var "dashboardApiKey=$DASHBOARD_KEY" --timeout-request 15000 "$@" | tee "$OUT/$name.log"
  [ "${PIPESTATUS[0]}" -eq 0 ] && pass "newman stage '$name'" || fail "newman stage '$name' had failing assertions (see $OUT/$name.log)"
}

# ---------------------------------------------------------------- preflight
log "preflight"
lsof -iTCP:$APP_PORT -sTCP:LISTEN -nP >/dev/null 2>&1 && die "port $APP_PORT is already in use - stop that process first."
lsof -iTCP:$STUB_PORT -sTCP:LISTEN -nP >/dev/null 2>&1 && die "port $STUB_PORT is already in use."
sql "select 1" >/dev/null || die "cannot reach the payout database in the sqlserver container."
[ "$(sql "select count(*) from merchant_payout_account where merchant_id = 1 and payout_account_id = $IM_ACCOUNT_ID")" = 1 ] \
  || die "seed data missing: merchant 1 is not linked to I&M payout account $IM_ACCOUNT_ID."
EMPTY_PLAN_CHARGES="$(sql "select string_agg(concat('id=',c.id,' service=',c.merchant_service_id,' plan=',c.fee_plan_id), '; ')
  from merchant_service_charge c where (c.effective_to is null or c.effective_to > SYSUTCDATETIME())
  and not exists (select 1 from fee_plan_tier t where t.fee_plan_id = c.fee_plan_id)")"
[ -z "$EMPTY_PLAN_CHARGES" ] || [ "$EMPTY_PLAN_CHARGES" = "NULL" ] \
  || die "active merchant_service_charge rows use fee plans with no tiers, so payouts on those services fail with 500: $EMPTY_PLAN_CHARGES"
pass "ports free, database reachable, seed data present, no active charges on empty fee plans"

log "local RabbitMQ"
docker compose -f "$ROOT/docker/docker-compose.local.yml" up -d rabbitmq >/dev/null || die "could not start RabbitMQ."
wait_for 60 "RabbitMQ management API" curl -fsS -u payout:payout http://127.0.0.1:15672/api/overview || die "RabbitMQ did not come up."
pass "RabbitMQ up on 5672"

log "stubs"
openssl genrsa -out "$OUT/im-stub.key" 2048 2>/dev/null
IM_PUBLIC_KEY="$(openssl rsa -in "$OUT/im-stub.key" -pubout 2>/dev/null | grep -v -- ----- | tr -d '\n')"
node "$ROOT/e2e/stub.mjs" $STUB_PORT > "$OUT/stub.log" 2>&1 & PIDS+=($!)
wait_for 10 "stub" curl -fsS "$STUB/_stub/calls" || die "stub did not start."
pass "Finance / Daraja / I&M stub on $STUB"

log "build + start service"
(cd "$ROOT" && ./gradlew --no-daemon -q bootJar) || die "bootJar failed."
# build/libs can hold stale jars from older project names, so take this project's newest boot jar.
JAR="$(ls -t "$ROOT"/build/libs/stride-payout-service-*.jar | grep -v -- -plain | head -1)"
[ -f "$JAR" ] || die "no stride-payout-service boot jar in build/libs."
env SPRING_PROFILES_ACTIVE=local \
  LOCAL_RABBITMQ_HOST=127.0.0.1 LOCAL_RABBITMQ_PORT=5672 LOCAL_RABBITMQ_USER=payout LOCAL_RABBITMQ_PASSWORD=payout \
  LOCAL_RABBITMQ_VHOST=/ LOCAL_RABBITMQ_SSL_ENABLED=false \
  LOCAL_PAYOUT_PROCESSING_ENABLED=true APP_PAYOUT_MERCHANT_CREATION_ENABLED=true \
  LOCAL_DARAJA_B2C_ENABLED=true LOCAL_DARAJA_BASE_URL="$STUB" LOCAL_DARAJA_B2C_SHORTCODE=$DARAJA_SHORTCODE \
  LOCAL_DARAJA_RESULT_URL="$BASE/callbacks/safke/b2c/1/confirmation" \
  LOCAL_DARAJA_TIMEOUT_URL="http://127.0.0.1:$APP_PORT/e2e-queue-timeout" \
  FINANCE_BASE_URL="$STUB" FINANCE_API_TOKEN=e2e-finance-token \
  IMBANK_ENABLED=true IMBANK_BASE_URL="$STUB" IMBANK_SOURCE_ACCOUNT=$IM_ACCOUNT_IDENTIFIER \
  IMBANK_CONSUMER_KEY=e2e IMBANK_CONSUMER_SECRET=e2e IMBANK_CHANNEL_ID=E2E \
  IMBANK_PUBLIC_KEY="$IM_PUBLIC_KEY" IMBANK_CALLBACK_SECRET="$IM_SECRET" \
  DASHBOARD_API_KEY="$DASHBOARD_KEY" \
  java -jar "$JAR" > "$OUT/app.log" 2>&1 & PIDS+=($!)
wait_for 180 "service health" curl -fsS "$BASE/actuator/health" || { tail -40 "$OUT/app.log"; die "service did not become healthy."; }
pass "service healthy on :$APP_PORT (log: $OUT/app.log)"

# ---------------------------------------------------------------- 1 setup
RUN_START="$(sql "select convert(varchar(30), SYSUTCDATETIME(), 121)")"
newman_stage 1-setup "$COLLECTION" --folder "Health" --folder "Dashboard config (X-Dashboard-Api-Key)"
read -r RUN_CHARGE_TYPE_ID FEE_PLAN_ID <<<"$(sql "select top 1 concat(charge_type_id, ' ', fee_plan_id)
  from merchant_service_charge where merchant_service_id = 1 and created_at >= '$RUN_START' order by id desc")"

# The collection deletes the only tier it created and then assigns that empty plan to merchant
# service 1, which makes every MOBILE_MONEY payout fail fee calculation. Give the plan one tier
# covering the service's whole range so setup leaves a working charge (10 KES, paid by customer).
log "setup: give fee plan $FEE_PLAN_ID a tier"
if [ -n "$FEE_PLAN_ID" ] && curl -fsS -o /dev/null -X POST "$BASE/v1/config/fee-plans/$FEE_PLAN_ID/tiers" \
     -H "X-Dashboard-Api-Key: $DASHBOARD_KEY" -H 'Content-Type: application/json' \
     -d '{"feeType":"FLAT_BANDS","minAmount":1,"maxAmount":10000000,"fixedFee":10,"feePercent":0,"minFee":0,"maxFee":null}'; then
  pass "fee plan $FEE_PLAN_ID has a 1-10,000,000 tier (fixed fee 10) for charge type $RUN_CHARGE_TYPE_ID"
else
  fail "could not add a tier to fee plan '$FEE_PLAN_ID' - MOBILE_MONEY payouts will fail"
fi

# ---------------------------------------------------------------- 2 payouts
B2C_BEFORE=$(count_calls /mpesa/b2c/v1/paymentrequest)
HOLDS_BEFORE=$(count_calls /api/v1/holds)
newman_stage 2-payouts "$COLLECTION" --folder "Payouts (merchant, proxy claims)"
PAYOUT_ID="$(sql "select top 1 id from payout_request where merchant_transaction_reference like 'pm-%'
  and merchant_transaction_reference <> 'pm-over-limit' and created_at >= '$RUN_START' order by id desc")"

log "checks: Daraja payout dispatch"
if [ -z "$PAYOUT_ID" ]; then
  fail "no payoutId came back from 'Create payout' - Daraja stages skipped"
else
  echo "  payout id=$PAYOUT_ID publicId=$(payout_uuid "$PAYOUT_ID")"
  wait_for 30 "Finance hold" calls_at_least /api/v1/holds $((HOLDS_BEFORE + 1)) && pass "Finance hold requested"
  if wait_for 30 "B2C request at the Daraja stub" calls_at_least /mpesa/b2c/v1/paymentrequest $((B2C_BEFORE + 1)); then
    B2C="$(stub_calls /mpesa/b2c/v1/paymentrequest | json 'j=>JSON.stringify(j[j.length-1])')"
    CONVERSATION_ID="$(echo "$B2C" | json 'j=>j.reply.ConversationID')"
    B2C_AMOUNT="$(echo "$B2C" | json 'j=>j.body.Amount')"
    B2C_PARTY_A="$(echo "$B2C" | json 'j=>j.body.PartyA')"
    pass "B2C sent: PartyA=$B2C_PARTY_A Amount=$B2C_AMOUNT ConversationID=$CONVERSATION_ID"
    [ "$B2C_PARTY_A" = "$DARAJA_SHORTCODE" ] && pass "B2C PartyA is the payout account shortcode" || fail "B2C PartyA=$B2C_PARTY_A, expected $DARAJA_SHORTCODE"
    expect_status "$PAYOUT_ID" SUBMITTED "Daraja payout after dispatch"
    # Timezone regression check (submitted_at used to land 3h behind on an EAT machine).
    # Both write paths are checked: submitted_at comes from the Clock bean, created_at from
    # Hibernate's @CreationTimestamp. The service runs in Africa/Nairobi; the database must stay UTC.
    for column in submitted_at created_at; do
      SKEW="$(sql "select abs(datediff(second, $column, SYSUTCDATETIME())) from payout_request where id = $PAYOUT_ID")"
      if [ -n "$SKEW" ] && [ "$SKEW" != NULL ] && [ "$SKEW" -le 120 ]; then
        pass "$column is stored as UTC (${SKEW}s from database UTC now)"
      else
        fail "$column is ${SKEW}s away from database UTC now - a zone offset is leaking into stored values"
      fi
    done

    # ------------------------------------------------------------ 3 daraja
    newman_stage 3-daraja "$COLLECTION" --folder "Daraja B2C callbacks" \
      --env-var "conversationId=$CONVERSATION_ID" --env-var "amount=$B2C_AMOUNT" \
      --env-var "transactionReceipt=E2E$(date +%s)"
    log "checks: Daraja settlement"
    expect_status "$PAYOUT_ID" SUCCESS "Daraja payout after success result (failure result afterwards must not change it)"
    echo "  $(sql "select concat('recipient_amount=',recipient_amount,' customer_charges=',customer_charges,' merchant_charges=',merchant_charges,' total_debit=',total_debit,' receipt=',provider_transaction_id) from payout_request where id=$PAYOUT_ID")"
  fi
fi

# ---------------------------------------------------------------- 4 imbank
IM_BEFORE=$(count_calls /KEPaymentGatewayService/1.0/MakePayment)
IM_VARS=(--env-var "imPayoutAccountId=$IM_ACCOUNT_ID" --env-var "imPayoutAccountIdentifier=$IM_ACCOUNT_IDENTIFIER" --env-var "imCallbackSecret=$IM_SECRET")
newman_stage 4a-imbank-submit "$COLLECTION" "${IM_VARS[@]}" \
  --folder "M-PESA phone" --folder "M-PESA till" --folder "M-PESA paybill" --folder "I&M account" \
  --folder "PesaLink" --folder "PesaLink to I&M is rejected" --folder "Get I&M payout"

log "checks: I&M dispatch"
if wait_for 45 "5 MakePayment calls at the I&M stub" calls_at_least /KEPaymentGatewayService/1.0/MakePayment $((IM_BEFORE + 5)); then
  IM_CALLS="$(stub_calls /KEPaymentGatewayService/1.0/MakePayment | json "j=>JSON.stringify(j.slice($IM_BEFORE))")"
  echo "$IM_CALLS" | json 'j=>j.map(c=>`  serviceName=${c.headers.servicename} requestRefNum=${c.headers.requestrefnum} checksum=${c.headers.checksum?"present":"MISSING"}`).join("\n")'
  pass "all five I&M methods dispatched"
  REF_OK="$(echo "$IM_CALLS" | json 'j=>j[0].headers.requestrefnum')"
  REF_FAIL="$(echo "$IM_CALLS" | json 'j=>j[1].headers.requestrefnum')"
  find_by_ref() { sql "select top 1 p.id from payout_request p left join payout_attempt a on a.payout_id = p.id
                       where p.provider_request_id = '$1' or a.provider_correlation_id = '$1' order by p.id desc"; }
  IM_OK_ID="$(find_by_ref "$REF_OK")"; IM_FAIL_ID="$(find_by_ref "$REF_FAIL")"
  if [ -z "$IM_OK_ID" ] || [ -z "$IM_FAIL_ID" ]; then
    fail "could not map I&M references ($REF_OK, $REF_FAIL) back to payouts"
  else
    expect_status "$IM_OK_ID" SUBMITTED "I&M payout (ref $REF_OK) after ACCEPTED reply"
    newman_stage 4b-imbank-processed "$COLLECTION" "${IM_VARS[@]}" \
      --env-var "imReference=$REF_OK" --folder "Callback PROCESSED" --folder "Callback wrong secret"
    newman_stage 4c-imbank-failed "$COLLECTION" "${IM_VARS[@]}" \
      --env-var "imReference=$REF_FAIL" --folder "Callback FAILED"
    log "checks: I&M settlement"
    expect_status "$IM_OK_ID" SUCCESS "I&M payout after PROCESSED callback"
    expect_status "$IM_FAIL_ID" FAILED "I&M payout after FAILED callback"
  fi
fi

# ---------------------------------------------------------------- 5 ops
newman_stage 5-ops "$COLLECTION" --folder "Ops reconciliation (X-Dashboard-Api-Key)"

# ---------------------------------------------------------------- 6 events
log "checks: result events"
for pid in ${PAYOUT_ID:-} ${IM_OK_ID:-} ${IM_FAIL_ID:-}; do
  id="$(payout_uuid "$pid")"
  published() { [ "$(sql "select count(*) from payout_outbox_event e where e.business_key like '$id:%' and e.published_at is null")" = 0 ] \
                && [ "$(sql "select count(*) from payout_outbox_event e where e.business_key like '$id:%'")" -gt 0 ]; }
  if wait_for 20 "outbox events for $id to publish" published; then
    pass "outbox events for $id published: $(sql "select string_agg(event_type, ', ') from payout_outbox_event where business_key like '$id:%'")"
  else
    echo "  $(sql "select concat(event_type,' published_at=',published_at,' attempts=',attempt_count,' last_error=',left(last_error,120)) from payout_outbox_event where business_key like '$id:%'")"
  fi
done
curl -fsS -u payout:payout "http://127.0.0.1:15672/api/queues/%2F" \
  | json 'j=>j.filter(q=>/payout-results|payouts\.v1/.test(q.name)).map(q=>`  queue ${q.name}: ${q.messages} message(s)`).join("\n")'

# ---------------------------------------------------------------- summary
log "summary"
echo "  artifacts: $OUT (newman logs + junit xml, app.log, stub.log)"
if [ ${#FAILURES[@]} -eq 0 ]; then printf '  \033[32mALL PASSED\033[0m\n'; exit 0; fi
printf '  \033[31m%d failure(s):\033[0m\n' ${#FAILURES[@]}; printf '   - %s\n' "${FAILURES[@]}"; exit 1
