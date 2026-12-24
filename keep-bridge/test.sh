#!/bin/sh
# Tests the note reader on the JVM. Needs JDK 17+ and org.json (JSON_JAR, or downloaded once into build/).
set -eu
cd "$(dirname "$0")"
OUT=build-test
mkdir -p "$OUT/classes"
JSON_JAR=${JSON_JAR:-$OUT/json.jar}
[ -f "$JSON_JAR" ] || curl -sSfL -o "$JSON_JAR" https://repo1.maven.org/maven2/org/json/json/20240303/json-20240303.jar
javac -cp "$JSON_JAR" -d "$OUT/classes" app/src/com/trydent/pantry/keepbridge/ChangeLog.java test/ChangeLogTest.java
java -cp "$JSON_JAR:$OUT/classes" com.trydent.pantry.keepbridge.ChangeLogTest
