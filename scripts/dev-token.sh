#!/usr/bin/env bash
# Development only: creates or updates a user in the local database and prints an access
# token for it. Sign-in (EPIC-200) does not exist yet; this stands in for it.
#
#   scripts/dev-token.sh ["Display name"] [INDIVIDUAL|BUSINESS] [ACTIVE|SUSPENDED|CLOSED]
#
# The same display name always maps to the same user, so a rerun updates that user's account
# type and status. Only the token goes to stdout:
#   TOKEN=$(scripts/dev-token.sh "Lan Nguyen")
#
# Needs bash, openssl, the compose "postgres" service running, and SKYDX_JWT_SECRET (and
# optionally SKYDX_JWT_ISSUER) in .env or the environment. DEV_TOKEN_TTL_SECONDS sets the
# lifetime (default 3600). The secret is passed to openssl as an argument, so other local
# processes can see it while openssl runs: never use this with a shared or production secret.
set -euo pipefail

cd "$(dirname "$0")/.."

name="${1:-Dev User}"
account_type="${2:-INDIVIDUAL}"
status="${3:-ACTIVE}"
ttl_seconds="${DEV_TOKEN_TTL_SECONDS:-3600}"

case "$account_type" in INDIVIDUAL | BUSINESS) ;; *) echo "Account type must be INDIVIDUAL or BUSINESS." >&2; exit 2 ;; esac
case "$status" in ACTIVE | SUSPENDED | CLOSED) ;; *) echo "Status must be ACTIVE, SUSPENDED or CLOSED." >&2; exit 2 ;; esac
case "$ttl_seconds" in '' | *[!0-9]*) echo "DEV_TOKEN_TTL_SECONDS must be a number of seconds." >&2; exit 2 ;; esac

# Reads KEY=value from .env without running it as a script.
env_value() {
  [ -f .env ] || return 0
  sed -n "s/^$1=//p" .env | tail -n 1 | tr -d '\r' | sed -e 's/^"\(.*\)"$/\1/' -e "s/^'\(.*\)'$/\1/"
}

secret="${SKYDX_JWT_SECRET:-$(env_value SKYDX_JWT_SECRET)}"
issuer="${SKYDX_JWT_ISSUER:-$(env_value SKYDX_JWT_ISSUER)}"
db_user="${DB_USER:-$(env_value DB_USER)}"
db_name="${DB_NAME:-$(env_value DB_NAME)}"

if [ "$(printf %s "$secret" | wc -c)" -lt 32 ]; then
  echo "SKYDX_JWT_SECRET must be set, in .env or the environment, to at least 32 bytes." >&2
  exit 1
fi

# psql reads the values from stdin with \set and quotes them itself with :'name', so a name
# with quotes in it cannot change the SQL. Inside \set values, \ and ' must be escaped.
psql_quote() {
  local value="${1//\\/\\\\}"
  printf "'%s'" "${value//\'/\'\'}"
}

user_id="$(docker compose exec -T postgres \
  psql -U "${db_user:-skydx}" -d "${db_name:-property_db}" -v ON_ERROR_STOP=1 -qtA <<SQL
\\set name $(psql_quote "$name")
\\set account_type $(psql_quote "$account_type")
\\set status $(psql_quote "$status")
WITH upserted AS (
    INSERT INTO users (id, display_name, account_type, status)
    VALUES (md5('skydx-dev-user:' || :'name')::uuid, :'name', :'account_type', :'status')
    ON CONFLICT (id) DO UPDATE
        SET account_type = EXCLUDED.account_type, status = EXCLUDED.status, updated_at = now()
    RETURNING id
)
SELECT id FROM upserted;
SQL
)"
user_id="$(printf %s "$user_id" | tr -d '\r\n ')"

base64url() {
  openssl base64 -A | tr '+/' '-_' | tr -d '='
}

now="$(date +%s)"
expires="$((now + ttl_seconds))"
claims="\"sub\":\"$user_id\",\"iat\":$now,\"exp\":$expires"
if [ -n "$issuer" ]; then
  issuer_json="${issuer//\\/\\\\}"
  claims="$claims,\"iss\":\"${issuer_json//\"/\\\"}\""
fi

signing_input="$(printf '%s' '{"alg":"HS256","typ":"JWT"}' | base64url).$(printf '%s' "{$claims}" | base64url)"
signature="$(printf '%s' "$signing_input" | openssl dgst -sha256 -hmac "$secret" -binary | base64url)"

echo "User $user_id ($account_type, $status). Token valid for $ttl_seconds seconds." >&2
printf '%s.%s\n' "$signing_input" "$signature"
