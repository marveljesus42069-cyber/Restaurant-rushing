#!/usr/bin/env bash
# Pure-Java tests for RIFT and Legion (no Minecraft needed). Run from the project root.
set -u
OUT=build/test-classes; rm -rf "$OUT"; mkdir -p "$OUT"
RIFT_SRC=$(grep -L -E 'import (net\.minecraft|net\.fabricmc)' src/main/java/dev/rift/ai/*.java)
LEG_SRC=$(grep -L -E 'import (net\.minecraft|net\.fabricmc)' src/main/java/dev/legion/*.java)
javac -nowarn -d "$OUT" $RIFT_SRC $LEG_SRC tests/rift/*.java tests/legion/*.java 2>&1 | grep -v '^Picked up' || true
fail=0
for f in tests/rift/*.java tests/legion/*.java; do
  t=$(basename "$f" .java)
  if grep -q 'static void main' "$f"; then
    if java -cp "$OUT" "$t" >"$OUT/$t.log" 2>&1; then echo "PASS $t ($(tail -1 "$OUT/$t.log"))"; else echo "FAIL $t"; tail -5 "$OUT/$t.log"; fail=1; fi
  fi
done
exit $fail
