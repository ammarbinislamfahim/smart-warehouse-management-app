#!/usr/bin/env bash
cd "$(dirname "$0")" || exit 1
export DB_USER="${DB_USER:-root}"
export DB_PASS="${DB_PASS:-}"
export DB_URL="${DB_URL:-jdbc:mysql://localhost:3306/warehouse}"

mvn -q compile || exit 1
if [ ! -f target/cp.txt ] || [ pom.xml -nt target/cp.txt ]; then
  mvn -q dependency:build-classpath -Dmdep.outputFile=target/cp.txt || exit 1
fi
java -cp "target/classes:$(cat target/cp.txt)" project
