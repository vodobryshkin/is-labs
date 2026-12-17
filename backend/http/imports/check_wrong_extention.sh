#!/bin/sh
set -eu

script_dir=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)
base_url=${IS_LAB1_BASE_URL:-http://localhost:8080/api/v1}

command -v psql >/dev/null
command -v hurl >/dev/null

sh "$script_dir/../reset-test-database.sh"

hurl --test --variable "base_url=$base_url" "$script_dir/wrong_extension.hurl"