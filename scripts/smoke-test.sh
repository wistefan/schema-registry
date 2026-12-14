#!/usr/bin/env bash
# Smoke test against a running registry: health, then a create/read/delete round trip.
# Usage: scripts/smoke-test.sh [base-url] [management-url]
#   (defaults http://localhost:8080 and http://localhost:8081). Needs curl and jq.
set -euo pipefail

BASE_URL="${1:-http://localhost:8080}"
MANAGEMENT_URL="${2:-http://localhost:8081}"
TSR="${BASE_URL}/trusted-schemas-registry/v3/schemas"
HEALTH_TIMEOUT_SECONDS="${HEALTH_TIMEOUT_SECONDS:-60}"

fail() {
	echo "FAIL: $*" >&2
	exit 1
}

# Prints the body of a request, failing unless the status matches.
request() {
	local expected_status="$1" method="$2" url="$3" body="${4:-}"
	local response status
	if [[ -n "${body}" ]]; then
		response=$(curl -sS -X "${method}" -H 'Content-Type: application/json' -d "${body}" -w '\n%{http_code}' "${url}")
	else
		response=$(curl -sS -X "${method}" -w '\n%{http_code}' "${url}")
	fi
	status="${response##*$'\n'}"
	[[ "${status}" == "${expected_status}" ]] || fail "${method} ${url}: expected ${expected_status}, got ${status}: ${response%$'\n'*}"
	printf '%s' "${response%$'\n'*}"
}

# Fails unless both JSON documents are equal, ignoring member order.
assert_json_equal() {
	[[ "$(jq -S . <<<"$1")" == "$(jq -S . <<<"$2")" ]] || fail "$3: expected $2, got $1"
}

echo "Waiting up to ${HEALTH_TIMEOUT_SECONDS}s for ${BASE_URL}/health"
for ((i = 0; i < HEALTH_TIMEOUT_SECONDS; i++)); do
	curl -sf "${BASE_URL}/health" >/dev/null && break
	sleep 1
done
request 200 GET "${BASE_URL}/health" >/dev/null

# A unique title keeps the IDs fresh, so reruns against the same database don't conflict.
schema=$(jq -nc --arg title "smoke-$(date +%s%N)" \
	'{"$schema":"https://json-schema.org/draft/2020-12/schema",title:$title,type:"object",properties:{id:{type:"string"}}}')
metadata='{"@context":"https://www.w3.org/ns/credentials/v2","description":"smoke test"}'

created=$(request 201 POST "${MANAGEMENT_URL}/schema" "$(jq -nc --argjson s "${schema}" --argjson m "${metadata}" '{schema:$s,metadata:[$m]}')")
schema_id=$(jq -r .schemaId <<<"${created}")
revision_id=$(jq -r .schemaRevisionId <<<"${created}")
metadata_id=$(jq -r '.metadataIds[0]' <<<"${created}")
echo "Created ${schema_id} revision ${revision_id} metadata ${metadata_id}"

request 200 GET "${TSR}?page%5Bsize%5D=50" | jq -e '.total >= 1' >/dev/null || fail "schema list is empty"
assert_json_equal "$(request 200 GET "${TSR}/${schema_id}")" "${schema}" "latest schema"
request 200 GET "${TSR}/${schema_id}/revisions" \
	| jq -e --arg id "${revision_id}" '.items | any(.schemaRevisionId == $id)' >/dev/null || fail "revision not listed"
assert_json_equal "$(request 200 GET "${TSR}/${schema_id}/revisions/${revision_id}")" "${schema}" "revision"
request 200 GET "${TSR}/${schema_id}/revisions/${revision_id}/metadata" \
	| jq -e --arg id "${metadata_id}" '.items | any(.metadataId == $id)' >/dev/null || fail "metadata not listed"
assert_json_equal "$(request 200 GET "${TSR}/${schema_id}/revisions/${revision_id}/metadata/${metadata_id}")" "${metadata}" "metadata"

request 204 DELETE "${MANAGEMENT_URL}/schema/${schema_id}" >/dev/null
request 404 GET "${TSR}/${schema_id}" >/dev/null

echo "Smoke test passed"
