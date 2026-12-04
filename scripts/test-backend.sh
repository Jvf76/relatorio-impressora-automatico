#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
: "${PG_BIN:=/usr/lib/postgresql/16/bin}"
: "${MVN:=mvn}"
cluster=$(mktemp -d /tmp/uai-printers-test.XXXXXX)
cleanup(){ "$PG_BIN/pg_ctl" -D "$cluster/data" -m immediate stop >/dev/null 2>&1 || true; rm -rf "$cluster"; }
trap cleanup EXIT
"$PG_BIN/initdb" -D "$cluster/data" -A trust --no-locale >/dev/null
# Isolated loopback listener; never uses the production database.
"$PG_BIN/pg_ctl" -D "$cluster/data" -l "$cluster/server.log" -o "-k '$cluster' -h 127.0.0.1 -p 55439" start >/dev/null
"$PG_BIN/createdb" -h 127.0.0.1 -p 55439 printers_test
export DATABASE_URL=jdbc:postgresql://127.0.0.1:55439/printers_test POSTGRES_USER="$(id -un)" POSTGRES_PASSWORD='' COOKIE_SECURE=false
"$MVN" -f backend/pom.xml test
