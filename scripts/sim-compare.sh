#!/usr/bin/env bash
# Runs the DuelSim match matrix (src/test/.../core/sim) against the decision core at one or more git refs, using
# the CURRENT simulator and fixtures for every ref, so "before" and "after" are measured under identical conditions.
#
#   scripts/sim-compare.sh <ref> [<ref> ...]     e.g. scripts/sim-compare.sh 5ff306a HEAD
#   WORKTREE=1 includes uncommitted changes as the ref "WORKTREE".
#   SEEDS=n sets matches per (kit, opponent) cell (default 8).
# Needs the same env as local-core-test.sh (JAVA, ECJ_JAR or javac, JUNIT_JAR, HAMCREST_JAR).
# Writes build/sim/<ref>.txt and prints the summary tables.
set -euo pipefail
cd "$(dirname "$0")/.."
JAVA="${JAVA:-java}"
SEEDS="${SEEDS:-8}"
compile() { # <outdir> <classpath> <files...>
	local out=$1 cp=$2; shift 2
	if [[ -n "${ECJ_JAR:-}" ]]; then
		"$JAVA" -jar "$ECJ_JAR" --release 25 -encoding UTF-8 -nowarn -d "$out" -cp "$cp" "$@"
	else
		javac --release 25 -encoding UTF-8 -nowarn -d "$out" -cp "$cp" "$@"
	fi
}
mkdir -p build/sim
refs=("$@")
[[ "${WORKTREE:-0}" == 1 ]] && refs+=("WORKTREE")
[[ ${#refs[@]} -eq 0 ]] && { echo "usage: $0 <ref>..." >&2; exit 2; }
TESTS="src/test/java/io/github/waldas1981/mineprism/core"
for ref in "${refs[@]}"; do
	tmp=$(mktemp -d)
	if [[ "$ref" == WORKTREE ]]; then
		cp -r src/main "$tmp/main"
	else
		mkdir -p "$tmp/main" && git archive "$ref" src/main | tar -x -C "$tmp" --strip-components=1
	fi
	mkdir -p "$tmp/out/main" "$tmp/out/test"
	compile "$tmp/out/main" "." $(find "$tmp/main/java" -path '*/mineprism/core/*' -name '*.java')
	compile "$tmp/out/test" "$tmp/out/main:$JUNIT_JAR:$HAMCREST_JAR" "$TESTS/Fixtures.java" $(find "$TESTS/sim" -name '*.java')
	safe=$(echo "$ref" | tr '/~^' '___')
	echo "== $ref ($(git rev-parse --short "$ref" 2>/dev/null || echo uncommitted))"
	"$JAVA" -Dmineprism.sim.seeds="$SEEDS" -cp "$tmp/out/test:$tmp/out/main:$JUNIT_JAR:$HAMCREST_JAR" \
		org.junit.runner.JUnitCore io.github.waldas1981.mineprism.core.sim.SimMatchTest \
		| sed -n 's/^MinePrism sim //p' > "build/sim/$safe.txt"
	sed -n '/^|/p; /^Total/p' "build/sim/$safe.txt"
	rm -rf "$tmp"
done
