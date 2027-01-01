#!/usr/bin/env bash
# Host JVM integration fixture; requires JDK 21 and these three test dependencies.
set -euo pipefail
cd "$(dirname "$0")/.."
: "${JUNIT_JAR:?Set JUNIT_JAR to junit-4.13.2.jar}"
: "${HAMCREST_JAR:?Set HAMCREST_JAR to hamcrest-core-1.3.jar}"
: "${JSON_JAR:?Set JSON_JAR to json-20240303.jar}"
classpath="$JUNIT_JAR:$HAMCREST_JAR:$JSON_JAR"
out=$(mktemp -d)
trap 'rm -rf "$out"' EXIT
javac -cp "$classpath" -d "$out" app/src/main/java/app/ramblepodcast/data/abs/AbsClient.java app/src/main/java/app/ramblepodcast/data/abs/AbsProgress.java app/src/main/java/app/ramblepodcast/data/abs/AbsTransfer.java app/src/main/java/app/ramblepodcast/data/abs/OfflineBook.java app/src/main/java/app/ramblepodcast/data/DownloadGate.java tests/abs/*.java
java -cp "$classpath:$out" org.junit.runner.JUnitCore app.ramblepodcast.data.abs.AbsLocalFixtureTest app.ramblepodcast.data.abs.AbsTransferFixtureTest app.ramblepodcast.data.AbsTransferGateFixtureTest
