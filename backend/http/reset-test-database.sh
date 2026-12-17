#!/bin/sh
set -eu

script_dir=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)
psql_command=${PSQL:-psql}
if [ -n "${WILDFLY_HOME:-}" ]; then
    PATH="$WILDFLY_HOME/bin:$PATH"
fi
cli=${WILDFLY_CLI:-jboss-cli.sh}
command -v "$cli" >/dev/null || {
    echo 'Для сброса L2 укажи WILDFLY_HOME тестового WildFly или путь WILDFLY_CLI.' >&2
    exit 1
}

$psql_command -X -q -v ON_ERROR_STOP=1 -1 < "$script_dir/../db/clean-test-database.sql"
if [ "$#" -gt 0 ]; then
    $psql_command -X -q -v ON_ERROR_STOP=1 -1 < "$1"
fi
"$cli" --connect --command='/deployment=backend.war:redeploy'
