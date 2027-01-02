#!/usr/bin/env bash
# Run after journey.sh has created Alice's company. Never print headers or topic contents.
set -euo pipefail
cd "$(dirname "$0")/.."
base=${BASE_URL:-http://127.0.0.1:8080}
token=${BILLERY_TOKEN:-$(ci/token.sh ci-alice)}
app() {
  printf 'Authorization: Bearer %s\n' "$token" | curl -sS -m 15 -H @- -H "Origin: $base" "$@"
}
tenant=${BILLERY_TENANT:-$(app -f "$base/api/me" | python3 -c 'import json,sys; print(json.load(sys.stdin)["memberships"][0]["tenantId"])')}
marker="feedback-$(openssl rand -hex 16)"
status=$(app -o /dev/null -w '%{http_code}' -H "X-Tenant-Id: $tenant" -H 'Content-Type: application/json' \
  -d "{\"message\":\"$marker\"}" "$base/api/feedback")
[[ "$status" == 204 ]] || { echo "Feedback returned $status"; exit 1; }

value() { sed -n "s/^$1=//p" .env; }
url=$(value BILLERY_SAAS_FEEDBACK_NTFY)
port=$(value NTFY_PORT)
poll="http://127.0.0.1:${port:-2586}/${url##*/}/json?poll=1"
reader=$(printf '%s:%s' "$(value NTFY_READER_USER)" "$(value NTFY_READER_PASSWORD)" | base64 -w0)
printf 'Authorization: Basic %s\n' "$reader" | curl -fsS -m 10 -H @- "$poll" |
  python3 -c 'import json,sys
matches = sum(json.loads(line).get("message", "").endswith("\n\n"+sys.argv[1]) for line in sys.stdin if line.strip())
if matches != 1: sys.exit("Expected exactly one matching feedback message")' "$marker"
denied() {
  local code
  code=$(curl -sS -m 10 -o /dev/null -w '%{http_code}' "$@" "$poll")
  [[ "$code" == 403 ]] || { echo "Expected read denial, received $code"; exit 1; }
}
denied
printf 'Authorization: Bearer %s\n' "$(value BILLERY_SAAS_FEEDBACK_NTFY_TOKEN)" | denied -H @-
echo "ok    feedback delivered to the reader only"
