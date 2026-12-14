#!/usr/bin/env bash
# Compiles and unit-tests the Minecraft-independent core (io.github.waldas1981.mineprism.core)
# without Gradle or Minecraft. Useful in restricted environments; CI runs the same tests via `./gradlew test`.
#
# Requirements (env vars or defaults):
#   JAVA         java executable, Java 25+            (default: java on PATH)
#   JAVAC_CMD    compiler command; default uses javac if present, otherwise ECJ via $ECJ_JAR
#   JUNIT_JAR    junit-4.13.2.jar
#   HAMCREST_JAR hamcrest jar
set -euo pipefail
cd "$(dirname "$0")/.."
JAVA="${JAVA:-java}"
OUT=.localbuild
rm -rf "$OUT" && mkdir -p "$OUT/main" "$OUT/test"
CORE_SRC=$(find src/main/java -path '*/mineprism/core/*' -name '*.java')
TEST_SRC=$(find src/test/java -name '*.java')
CP_TEST="$OUT/main:${JUNIT_JAR}:${HAMCREST_JAR}"

compile() { # <outdir> <classpath> <files...>
	local out=$1 cp=$2; shift 2
	if [[ -n "${ECJ_JAR:-}" ]]; then
		"$JAVA" -jar "$ECJ_JAR" --release 25 -encoding UTF-8 -nowarn -d "$out" -cp "$cp" "$@"
	else
		javac --release 25 -encoding UTF-8 -d "$out" -cp "$cp" "$@"
	fi
}

# Guard: the core must not reference Minecraft or Fabric classes.
if grep -lE '^import (net\.minecraft|net\.fabricmc|com\.mojang)' $CORE_SRC; then
	echo "core must not import Minecraft/Fabric classes" >&2
	exit 1
fi

compile "$OUT/main" "." $CORE_SRC
compile "$OUT/test" "$CP_TEST" $TEST_SRC
CLASSES=$(cd "$OUT/test" && find . -name '*Test.class' | sed 's|^\./||; s|\.class$||; s|/|.|g' | sort)
exec "$JAVA" -cp "$OUT/test:$CP_TEST" org.junit.runner.JUnitCore $CLASSES
