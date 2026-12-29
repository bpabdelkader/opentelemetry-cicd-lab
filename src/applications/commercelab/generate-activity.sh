#!/usr/bin/env bash
set -u

DURATION_SECONDS="${1:-3600}"
BASE_URL="${BASE_URL:-http://localhost:8082}"
INTERVAL_SECONDS="${INTERVAL_SECONDS:-15}"

if ! [[ "$DURATION_SECONDS" =~ ^[0-9]+$ ]] || (( DURATION_SECONDS < 3600 )); then
  echo "Usage: $0 [DURATION_SECONDS >= 3600]" >&2
  exit 2
fi
if ! [[ "$INTERVAL_SECONDS" =~ ^[0-9]+$ ]] || (( INTERVAL_SECONDS < 1 )); then
  echo "INTERVAL_SECONDS must be an integer greater than or equal to 1." >&2
  exit 2
fi
if ! command -v curl >/dev/null 2>&1 || ! command -v python3 >/dev/null 2>&1; then
  echo "This script requires curl and python3." >&2
  exit 2
fi

if ! curl -fsS --max-time 5 "$BASE_URL/actuator/health" >/dev/null; then
  echo "L'API is not responding at $BASE_URL. Start commerce-api and try again." >&2
  exit 1
fi

START_EPOCH="$(date +%s)"
END_EPOCH=$((START_EPOCH + DURATION_SECONDS))
LOG_FILE="/tmp/commerce-activity-${START_EPOCH}.log"
TMP_DIR="$(mktemp -d)"
trap 'rm -rf "$TMP_DIR"' EXIT
RESPONSE_FILE="$TMP_DIR/response.json"

cycles=0
orders_paid=0
orders_failed=0
stock_conflicts=0
not_found=0

http_call() {
  local method="$1"
  local path="$2"
  local payload="${3:-}"

  if [[ -n "$payload" ]]; then
    HTTP_STATUS="$(curl -sS --max-time 15 -o "$RESPONSE_FILE" -w '%{http_code}' \
      -X "$method" "$BASE_URL$path" -H 'Content-Type: application/json' -d "$payload")" || HTTP_STATUS="000"
  else
    HTTP_STATUS="$(curl -sS --max-time 15 -o "$RESPONSE_FILE" -w '%{http_code}' \
      -X "$method" "$BASE_URL$path")" || HTTP_STATUS="000"
  fi

  HTTP_BODY="$(cat "$RESPONSE_FILE" 2>/dev/null || true)"
  printf '%s %s %s\n' "$(date -Is)" "$HTTP_STATUS" "$method $path" >> "$LOG_FILE"
}

extract_order_id() {
  python3 -c 'import json,sys; print(json.load(sys.stdin).get("id", ""))' 2>/dev/null <<< "$HTTP_BODY"
}

create_order() {
  local sku="$1"
  local payment_mode="$2"
  local cycle_id="$3"
  local delay_ms="$4"
  local payload order_id

  payload="{\"sku\":\"$sku\",\"quantity\":1,\"customerEmail\":\"activity-${cycle_id}@example.test\"}"
  http_call POST /api/orders "$payload"
  order_id="$(extract_order_id)"
  if [[ -z "$order_id" ]]; then
    return 1
  fi

  if [[ "$payment_mode" == "fail" ]]; then
    http_call POST "/api/orders/$order_id/pay?simulateFailure=true&delayMs=$delay_ms"
    ((orders_failed += 1))
    http_call GET "/api/orders/$order_id"
    return 0
  fi

  http_call POST "/api/orders/$order_id/pay?delayMs=$delay_ms"
  if [[ "$HTTP_STATUS" =~ ^2 ]]; then
    http_call POST "/api/orders/$order_id/ship?delayMs=$((delay_ms / 2))"
    ((orders_paid += 1))
  fi
}

echo "Activity started: duration=${DURATION_SECONDS}s, interval=${INTERVAL_SECONDS}s, URL=$BASE_URL"
echo "HTTP log: $LOG_FILE"
echo "Scenario: catalog/inventory each cycle; successful order every 8 cycles; declined payment every 40 cycles."

while (( $(date +%s) < END_EPOCH )); do
  cycle_started="$(date +%s)"
  ((cycles += 1))

  http_call GET /api/products
  http_call GET /api/inventory/coffee-beans

  if (( cycles % 8 == 0 )); then
    create_order coffee-beans success "$cycles" "$((150 + cycles % 5 * 100))" || true
  fi

  if (( cycles % 40 == 0 )); then
    create_order coffee-beans fail "fail-$cycles" 350 || true
  fi

  if (( cycles % 30 == 0 )); then
    http_call POST /api/orders '{"sku":"keyboard-mech","quantity":20,"customerEmail":"stock-check@example.test"}'
    if [[ "$HTTP_STATUS" == "409" ]]; then
      ((stock_conflicts += 1))
    fi
  fi

  if (( cycles % 50 == 0 )); then
    http_call GET /api/products/unknown-product
    if [[ "$HTTP_STATUS" == "404" ]]; then
      ((not_found += 1))
    fi
  fi

  if (( cycles % 6 == 0 )); then
    http_call GET /api/orders
  fi

  if (( cycles % 12 == 0 )); then
    elapsed=$(( $(date +%s) - START_EPOCH ))
    echo "${elapsed}s elapsed — cycles=$cycles, paid=$orders_paid, declined=$orders_failed, inventory_conflicts=$stock_conflicts, 404=$not_found"
  fi

  spent=$(( $(date +%s) - cycle_started ))
  pause=$((INTERVAL_SECONDS - spent))
  if (( pause > 0 )) && (( $(date +%s) + pause < END_EPOCH )); then
    sleep "$pause"
  fi
done

echo "Activity finished after $(( $(date +%s) - START_EPOCH ))s."
echo "Summary: cycles=$cycles, paid=$orders_paid, declined=$orders_failed, inventory_conflicts=$stock_conflicts, 404=$not_found"
echo "Detailed log: $LOG_FILE"
