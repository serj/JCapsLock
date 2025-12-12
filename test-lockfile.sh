#!/bin/bash
set -e

SCRIPT_DIR="$(cd "$(dirname "$0")" && pwd)"
cd "$SCRIPT_DIR/examples/quick-test"

# Clean state
rm -rf .capslock target

echo "=== Test 1: Create initial snapshot ==="
mvn compile capslock:snapshot -q
test -f .capslock/snapshot.json || { echo "FAIL: snapshot not created"; exit 1; }
echo "PASS: snapshot created"

echo "=== Test 2: Check passes with no changes ==="
mvn capslock:check -q
echo "PASS: check passed (no changes)"

echo "=== Test 3: Add new capability (NETWORK) ==="
cp src/main/java/com/test/SimpleApp.java src/main/java/com/test/SimpleApp.java.bak

# Add method that opens a socket (triggers NETWORK capability)
sed -i.tmp '/public void useReflection/i\
    public void openSocket() throws Exception {\
        java.net.Socket s = new java.net.Socket("localhost", 8080);\
        s.close();\
    }\
' src/main/java/com/test/SimpleApp.java

echo "=== Test 4: Verify check fails on new capabilities ==="
rm -rf target
set +e
mvn compile capslock:check -q 2>&1
EXIT_CODE=$?
set -e
if [ $EXIT_CODE -eq 0 ]; then
    echo "FAIL: check should have failed on new capabilities"
    mv src/main/java/com/test/SimpleApp.java.bak src/main/java/com/test/SimpleApp.java
    rm -f src/main/java/com/test/SimpleApp.java.tmp
    exit 1
fi
echo "PASS: check correctly failed (exit code: $EXIT_CODE)"

echo "=== Test 5: Update snapshot with new capabilities ==="
mvn capslock:snapshot -q
echo "PASS: snapshot updated"

echo "=== Test 6: Verify snapshot contains NETWORK ==="
grep -q "CAPABILITY_NETWORK" .capslock/snapshot.json || { echo "FAIL: NETWORK not in snapshot"; exit 1; }
echo "PASS: snapshot contains NETWORK capability"

echo "=== Test 7: Verify check passes after snapshot update ==="
mvn capslock:check -q
echo "PASS: check passed after snapshot update"

# Cleanup
mv src/main/java/com/test/SimpleApp.java.bak src/main/java/com/test/SimpleApp.java
rm -f src/main/java/com/test/SimpleApp.java.tmp
rm -rf .capslock target

echo ""
echo "=== All tests passed ==="