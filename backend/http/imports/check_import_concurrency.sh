#!/bin/sh
set -eu

script_dir=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)
command -v psql >/dev/null
command -v python3 >/dev/null

# API должен смотреть в ту же отдельную тестовую БД с новой схемой из этапа 2.
sh "$script_dir/../reset-test-database.sh"
python3 "$script_dir/concurrent_import.py"
