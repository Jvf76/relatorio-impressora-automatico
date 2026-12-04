#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
mkdir -p .local
mvn -q -f backend/pom.xml dependency:build-classpath -Dmdep.outputFile="$(pwd)/.local/java-classpath"
java --class-path "$(cat .local/java-classpath)" scripts/PasswordHash.java
