#!/bin/bash
set -e

AGENT_JAR="../../agent/target/jcapslock-agent-1.0-SNAPSHOT.jar"
POLICY=".capslock/policy.yaml"
CLASSES="target/classes"

# Test 1: BlockedExec should FAIL with SecurityException
echo "Test 1: BlockedExec should be blocked..."
OUTPUT=$(java -javaagent:$AGENT_JAR=$POLICY -cp $CLASSES com.github.serj.jcapslock.examples.quicktest.blocked.BlockedExec 2>&1 || true)
if ! echo "$OUTPUT" | grep -q "SecurityException"; then
    echo "FAIL: BlockedExec should have thrown SecurityException"
    echo "Output was:"
    echo "$OUTPUT"
    exit 1
fi
echo "PASS: BlockedExec was blocked with SecurityException"

# Test 2: SimpleApp should PASS and show [CAPSLOCK] logging
echo "Test 2: SimpleApp should be allowed and log capabilities..."
OUTPUT=$(java -javaagent:$AGENT_JAR=$POLICY -cp $CLASSES com.github.serj.jcapslock.examples.quicktest.SimpleApp 2>&1)
if ! echo "$OUTPUT" | grep -q "\[CAPSLOCK\]"; then
    echo "FAIL: Expected [CAPSLOCK] logging output for capability monitoring"
    echo "Output was:"
    echo "$OUTPUT"
    exit 1
fi
echo "PASS: SimpleApp ran successfully with capability logging"

echo "All e2e tests passed!"