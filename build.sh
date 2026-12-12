#!/usr/bin/env bash
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
OUT="$ROOT/build/classes"
TEST_OUT="$ROOT/build/test-classes"

rm -rf "$ROOT/build"
mkdir -p "$OUT" "$TEST_OUT"

echo "[1/3] Compiling Aether Loader core..."
find "$ROOT/src/main/java" -name '*.java' > "$ROOT/build/sources.txt"
javac --release 25 -d "$OUT" @"$ROOT/build/sources.txt"

echo "[2/3] Compiling integration tests and benchmark..."
find "$ROOT/src/test/java" -name '*.java' > "$ROOT/build/test-sources.txt"
javac --release 25 -cp "$OUT" -d "$TEST_OUT" @"$ROOT/build/test-sources.txt"

echo "[3/4] Packaging standalone executable JAR..."
jar --create --file "$ROOT/build/aether-loader.jar" --main-class aether.cli.AetherMain -C "$OUT" .

echo "[4/4] Running integration tests and 100-mod benchmark..."
java -cp "$OUT:$TEST_OUT" aether.test.AetherLoaderTest
java -cp "$OUT:$TEST_OUT" aether.test.Milestone1CompatTest
java -cp "$OUT:$TEST_OUT" aether.test.Milestones2To4Test
java -cp "$OUT:$TEST_OUT" aether.test.Milestones5To6Test
java -cp "$OUT:$TEST_OUT" aether.test.PhaseATest
java -cp "$OUT:$TEST_OUT" aether.test.PhaseBTest
java -cp "$OUT:$TEST_OUT" aether.test.PhaseCTest
java -cp "$OUT:$TEST_OUT" aether.test.PhaseDTest
java -cp "$OUT:$TEST_OUT" aether.test.PhaseETest
java -cp "$OUT:$TEST_OUT" aether.bench.ModpackBenchmark
