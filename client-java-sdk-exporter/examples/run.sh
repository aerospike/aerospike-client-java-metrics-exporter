#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
FAMILY_ROOT="$(cd "${SCRIPT_DIR}/.." && pwd)"

mvn -q -f "${FAMILY_ROOT}/pom.xml" -pl examples -am install -DskipTests
mvn -q -f "${FAMILY_ROOT}/pom.xml" -pl examples exec:java \
  -Dexec.args="${EXAMPLE_ARGS:---duration=60}"
