#!/usr/bin/env bash
# CommerceLab observability stack health check
# Exit codes: 0=PASS, 1=WARN, 2=FAIL

set -uo pipefail

COMPOSE_FILE="${COMPOSE_FILE:-/opt/otel-lab/observability/compose.yaml}"
COMPOSE_DIR="$(dirname "$COMPOSE_FILE")"
ES_URL="${ES_URL:-http://127.0.0.1:9200}"
KIBANA_URL="${KIBANA_URL:-http://127.0.0.1:5601}"
TRACE_STREAM="${TRACE_STREAM:-traces-generic.otel-default}"
METRIC_STREAM="${METRIC_STREAM:-metrics-generic.otel-default}"
LOG_STREAM="${LOG_STREAM:-logs-generic.otel-default}"
EXPECTED_SERVICE="${EXPECTED_SERVICE:-commercelab-api}"
EXPECTED_VERSION="${EXPECTED_VERSION:-1.1.5}"
EXPECTED_ENV="${EXPECTED_ENV:-lab}"
FRESHNESS_MINUTES="${FRESHNESS_MINUTES:-10}"
LOG_TAIL="${LOG_TAIL:-300}"

PASS_COUNT=0
WARN_COUNT=0
FAIL_COUNT=0
WARNINGS=()
FAILURES=()

pass() { printf '[PASS] %s\n' "$1"; PASS_COUNT=$((PASS_COUNT + 1)); }
warn() { printf '[WARN] %s\n' "$1"; WARN_COUNT=$((WARN_COUNT + 1)); WARNINGS+=("$1"); }
fail() { printf '[FAIL] %s\n' "$1"; FAIL_COUNT=$((FAIL_COUNT + 1)); FAILURES+=("$1"); }
section() { printf '\n===== %s =====\n' "$1"; }

need_cmd() {
  if ! command -v "$1" >/dev/null 2>&1; then
    fail "Commande requise absente : $1"
    return 1
  fi
  return 0
}

http_code() {
  curl -sS -o "$2" -w '%{http_code}' --connect-timeout 3 --max-time 10 "$1" 2>/dev/null || true
}

es_count() {
  local stream="$1" query="$2" response="$3" code
  code=$(curl -sS -o "$response" -w '%{http_code}' --connect-timeout 3 --max-time 15 \
    -H 'Content-Type: application/json' -X POST \
    "$ES_URL/$stream/_count" -d "$query" 2>/dev/null || true)
  [[ "$code" == "200" ]] || return 1
  sed -n 's/.*"count"[[:space:]]*:[[:space:]]*\([0-9][0-9]*\).*/\1/p' "$response" | head -n1
}

printf 'CommerceLab Observability Health Check\n'
printf 'Date       : %s\n' "$(date -Is)"
printf 'Compose    : %s\n' "$COMPOSE_FILE"
printf 'ES         : %s\n' "$ES_URL"
printf 'Kibana     : %s\n' "$KIBANA_URL"
printf 'Service    : %s | version=%s | env=%s\n' "$EXPECTED_SERVICE" "$EXPECTED_VERSION" "$EXPECTED_ENV"

section '1. Prerequisites'
for cmd in docker curl grep sed awk date; do need_cmd "$cmd" || true; done
if [[ ! -f "$COMPOSE_FILE" ]]; then
  fail "Fichier Compose introuvable : $COMPOSE_FILE"
  printf '\n===== SUMMARY =====\nPASS=%d WARN=%d FAIL=%d\n' "$PASS_COUNT" "$WARN_COUNT" "$FAIL_COUNT"
  exit 2
fi
pass "Prérequis et fichier Compose disponibles"

section '2. Docker Compose containers'
if ! docker compose -f "$COMPOSE_FILE" -p observability ps >/dev/null 2>&1; then
  # Retry without forcing a project name: Compose can infer it from the directory.
  if ! docker compose -f "$COMPOSE_FILE" ps >/dev/null 2>&1; then
    fail "Impossible d'interroger Docker Compose"
  fi
fi

for service in elasticsearch kibana otel-collector elastic-agent-gateway; do
  cid=$(docker compose -f "$COMPOSE_FILE" ps -q "$service" 2>/dev/null | head -n1)
  if [[ -z "$cid" ]]; then
    fail "Service $service : conteneur introuvable"
    continue
  fi
  state=$(docker inspect -f '{{.State.Status}}' "$cid" 2>/dev/null || echo unknown)
  health=$(docker inspect -f '{{if .State.Health}}{{.State.Health.Status}}{{else}}no-healthcheck{{end}}' "$cid" 2>/dev/null || echo unknown)
  if [[ "$state" != "running" ]]; then
    fail "Service $service : état=$state"
  elif [[ "$health" == "unhealthy" ]]; then
    fail "Service $service : healthcheck Docker unhealthy"
  elif [[ "$health" == "starting" ]]; then
    warn "Service $service : healthcheck encore en démarrage"
  else
    pass "Service $service : running (health=$health)"
  fi
done

section '3. Elasticsearch API and cluster'
es_tmp=$(mktemp)
code=$(http_code "$ES_URL/" "$es_tmp")
if [[ "$code" == "200" ]]; then
  pass "API Elasticsearch accessible (HTTP 200)"
else
  fail "API Elasticsearch inaccessible (HTTP ${code:-000})"
fi

cluster_tmp=$(mktemp)
code=$(http_code "$ES_URL/_cluster/health" "$cluster_tmp")
if [[ "$code" == "200" ]]; then
  if grep -q '"status"[[:space:]]*:[[:space:]]*"green"' "$cluster_tmp"; then
    pass "Cluster Elasticsearch GREEN"
  elif grep -q '"status"[[:space:]]*:[[:space:]]*"yellow"' "$cluster_tmp"; then
    warn "Cluster Elasticsearch YELLOW (à examiner, fréquent sur un cluster mono-nœud avec réplicas)"
  elif grep -q '"status"[[:space:]]*:[[:space:]]*"red"' "$cluster_tmp"; then
    fail "Cluster Elasticsearch RED"
  else
    warn "Réponse cluster health reçue mais statut non identifié"
  fi
else
  fail "Impossible de lire la santé du cluster Elasticsearch (HTTP ${code:-000})"
fi

section '4. Kibana API'
kibana_tmp=$(mktemp)
code=$(http_code "$KIBANA_URL/api/status" "$kibana_tmp")
if [[ "$code" == "200" ]] && grep -Eqi '"level"[[:space:]]*:[[:space:]]*"available"|"overall"' "$kibana_tmp"; then
  pass "API Kibana accessible (HTTP 200)"
elif [[ "$code" == "200" ]]; then
  warn "Kibana répond HTTP 200, statut applicatif à vérifier"
else
  fail "API Kibana inaccessible (HTTP ${code:-000})"
fi

section '5. OpenTelemetry data streams'
for stream in "$TRACE_STREAM" "$METRIC_STREAM" "$LOG_STREAM"; do
  stream_tmp=$(mktemp)
  code=$(http_code "$ES_URL/_data_stream/$stream" "$stream_tmp")
  if [[ "$code" == "200" ]]; then
    pass "Data stream présent : $stream"
  else
    fail "Data stream absent ou inaccessible : $stream (HTTP ${code:-000})"
  fi
  rm -f "$stream_tmp"
done

section '6. Indexed documents and freshness'
count_query='{"query":{"match_all":{}}}'
recent_query="{\"query\":{\"range\":{\"@timestamp\":{\"gte\":\"now-${FRESHNESS_MINUTES}m\"}}}}"
for stream in "$TRACE_STREAM" "$METRIC_STREAM" "$LOG_STREAM"; do
  count_tmp=$(mktemp)
  recent_tmp=$(mktemp)
  total=$(es_count "$stream" "$count_query" "$count_tmp" || true)
  recent=$(es_count "$stream" "$recent_query" "$recent_tmp" || true)
  if [[ -z "$total" ]]; then
    warn "Impossible de compter les documents de $stream"
  elif (( total > 0 )); then
    pass "$stream : $total document(s) indexé(s)"
  else
    warn "$stream : aucun document indexé"
  fi
  if [[ -n "$recent" ]]; then
    if (( recent > 0 )); then
      pass "$stream : $recent document(s) sur les ${FRESHNESS_MINUTES} dernières minutes"
    else
      warn "$stream : aucune donnée récente sur les ${FRESHNESS_MINUTES} dernières minutes"
    fi
  else
    warn "$stream : fraîcheur non vérifiable"
  fi
  rm -f "$count_tmp" "$recent_tmp"
done

section '7. CommerceLab trace attribution'
trace_tmp=$(mktemp)
trace_query="{\"size\":1,\"sort\":[{\"@timestamp\":{\"order\":\"desc\"}}],\"query\":{\"bool\":{\"filter\":[{\"term\":{\"resource.attributes.service.name\":\"$EXPECTED_SERVICE\"}}]}}}"
code=$(curl -sS -o "$trace_tmp" -w '%{http_code}' --connect-timeout 3 --max-time 15 \
  -H 'Content-Type: application/json' -X POST "$ES_URL/$TRACE_STREAM/_search" -d "$trace_query" 2>/dev/null || true)
if [[ "$code" != "200" ]]; then
  warn "Recherche de traces CommerceLab impossible (HTTP ${code:-000})"
else
  if grep -Fq "\"service.name\":\"$EXPECTED_SERVICE\"" "$trace_tmp" || grep -Fq "\"service.name\" : \"$EXPECTED_SERVICE\"" "$trace_tmp"; then
    pass "Trace trouvée pour service.name=$EXPECTED_SERVICE"
  elif grep -Fq "$EXPECTED_SERVICE" "$trace_tmp"; then
    pass "Trace trouvée contenant le service $EXPECTED_SERVICE"
  else
    warn "Aucune trace récente trouvée pour service.name=$EXPECTED_SERVICE"
  fi
  if grep -Fq "$EXPECTED_VERSION" "$trace_tmp"; then
    pass "Version de service observée : $EXPECTED_VERSION"
  else
    warn "Version attendue non trouvée dans le dernier résultat : $EXPECTED_VERSION"
  fi
  if grep -Fq "$EXPECTED_ENV" "$trace_tmp"; then
    pass "Environnement observé : $EXPECTED_ENV"
  else
    warn "Environnement attendu non trouvé dans le dernier résultat : $EXPECTED_ENV"
  fi
fi
rm -f "$trace_tmp" "$es_tmp" "$cluster_tmp" "$kibana_tmp"

section '8. Collector and Elastic Agent Gateway logs'
for service in otel-collector elastic-agent-gateway; do
  logs=$(docker compose -f "$COMPOSE_FILE" logs --no-color --tail="$LOG_TAIL" "$service" 2>&1 || true)
  if [[ -z "$logs" ]]; then
    warn "Aucun log récupéré pour $service"
    continue
  fi
  # Ignore known non-fatal histogram temporality warnings from the current setup.
  serious=$(printf '%s\n' "$logs" | grep -Ei 'level=(error|fatal)|\b(ERROR|FATAL)\b|exporter.*(failed|error)|connection refused|no such host|lookup .*server misbehaving|retrying.*failed' | grep -Eiv 'dropping cumulative temporality histogram' || true)
  if [[ -n "$serious" ]]; then
    warn "$service : erreur(s) potentielle(s) dans les $LOG_TAIL derniers logs (voir docker compose logs $service)"
    printf '%s\n' "$serious" | tail -n 5 | sed 's/^/       /'
  else
    pass "$service : aucune erreur critique détectée dans les $LOG_TAIL derniers logs"
  fi
done

section '9. Summary'
printf 'PASS=%d  WARN=%d  FAIL=%d\n' "$PASS_COUNT" "$WARN_COUNT" "$FAIL_COUNT"
if (( FAIL_COUNT > 0 )); then
  printf 'RESULT=FAIL\n'
  exit 2
elif (( WARN_COUNT > 0 )); then
  printf 'RESULT=WARN\n'
  exit 1
else
  printf 'RESULT=PASS\n'
  exit 0
fi
