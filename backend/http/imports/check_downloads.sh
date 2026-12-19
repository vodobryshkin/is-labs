#!/bin/sh
set -eu

dir=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)
base=${IS_LAB1_BASE_URL:-http://localhost:8080/api/v1}
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT

sh "$dir/../reset-test-database.sh"
hurl --test --variable "base_url=$base" "$dir/prepare_history.hurl.in"
psql -X -q -v ON_ERROR_STOP=1 -1 -f "$dir/history_fixture.sql"

login() {
    jar="$tmp/$1.cookies"
    csrf=$(curl -fsS -c "$jar" "$base/auth/csrf" | jq -er .csrf_token)
    body=$(jq -cn --arg username "$1" '{username:$username,password:"secret_1"}')
    curl -fsS -c "$jar" -b "$jar" -H "X-CSRF-Token: $csrf" --json "$body" "$base/auth/login" >/dev/null
    csrf=$(curl -fsS -b "$jar" -c "$jar" "$base/auth/csrf" | jq -er .csrf_token)
}

upload() {
    code=$(curl -sS -b "$jar" -H "X-CSRF-Token: $csrf" -H 'Content-Type: application/octet-stream' \
        --data-binary "@$1" -o "$tmp/result" -w '%{http_code}' "$base/imports?format=$2")
    test "$code" = "$3" || { cat "$tmp/result" >&2; return 1; }
    jq -er .operation_id "$tmp/result"
}

download() {
    code=$(curl -sS -b "$jar" -D "$tmp/headers" -o "$tmp/download" -w '%{http_code}' "$base/imports/$1/file")
    test "$code" = "$2" || { echo "GET imports/$1/file: $code (expected $2)" >&2; return 1; }
}

login stage02_alice
old_id=$(curl -fsS -b "$jar" "$base/imports" | jq -er '.items[0] | select(.has_file == false) | .id')
download "$old_id" 404

mkdir "$tmp/a" "$tmp/b"
cp "$dir/data/json_payload.txt" "$tmp/a/workers.json"
cp "$dir/data/json_payload.dat" "$tmp/b/workers.json"
first=$(upload "$tmp/a/workers.json" json 201)
second=$(upload "$tmp/b/workers.json" json 201)
test "$first" != "$second"
download "$first" 200
cmp "$tmp/a/workers.json" "$tmp/download"
download "$second" 200
cmp "$tmp/b/workers.json" "$tmp/download"
csv=$(upload "$dir/data/csv_payload.json" csv 201)
download "$csv" 200
cmp "$dir/data/csv_payload.json" "$tmp/download"
grep -Fi "filename=\"import-$csv.csv\"" "$tmp/headers" >/dev/null
failed=$(upload "$dir/files/malformed.json" json 400)
download "$failed" 200
cmp "$dir/files/malformed.json" "$tmp/download"
curl -fsS -b "$jar" "$base/imports" | jq -e --argjson id "$failed" \
    'any(.items[]; .id == $id and .status == "FAILED" and .has_file)' >/dev/null

login stage02_bob
download "$first" 404
login stage02_admin
download "$first" 200
cmp "$tmp/a/workers.json" "$tmp/download"
psql -X -q -v ON_ERROR_STOP=1 -c "UPDATE users SET admin = FALSE WHERE username = 'stage02_admin'"
download "$first" 404
test "$(curl -sS -o /dev/null -w '%{http_code}' "$base/imports/$first/file")" = 401
echo "Downloads verified: two workers.json files, CSV, rejected file, legacy history and access rights."
