set -eu

script_dir=$(cd "$(dirname "$0")" && pwd)
base_url=${IS_LAB1_BASE_URL:-http://localhost:8080/api/v1}

if [ "$#" -eq 0 ]; then
    set -- $(find "$script_dir" -name '*.hurl' | sort)
fi

failed=0
for scenario in "$@"; do
    fixture="${scenario%.hurl}.sql"
    if [ -f "$fixture" ]; then
        sh "$script_dir/reset-test-database.sh" "$fixture"
    else
        sh "$script_dir/reset-test-database.sh"
    fi
    if ! hurl --test --variable "base_url=$base_url" "$scenario"; then
        failed=1
    fi
done

exit "$failed"
