#!/bin/sh
set -eu

script_dir=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)
command -v psql >/dev/null
command -v python3 >/dev/null

# API должен использовать ту же отдельную БД с суффиксом _test.
sh "$script_dir/../reset-test-database.sh"
python3 "$script_dir/concurrent_rules.py"
