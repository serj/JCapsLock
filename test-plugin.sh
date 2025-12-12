#!/bin/bash

# Convenience script for testing the CapsLock Maven plugin with examples

# Check for --rta flag anywhere in arguments
USE_RTA=""
ARGS=()
for arg in "$@"; do
    if [ "$arg" = "--rta" ]; then
        USE_RTA="-Dcapslock.useRTA=true"
    else
        ARGS+=("$arg")
    fi
done

# Get the first non-flag argument as the test target
TARGET="${ARGS[0]}"

if [ "$TARGET" = "quick" ]; then
    echo "Running quick-test only..."
    mvn clean verify -pl maven-plugin -Dinvoker.test=quick-test $USE_RTA
elif [ "$TARGET" = "compress" ]; then
    echo "Running compress-test only..."
    mvn clean verify -pl maven-plugin -Dinvoker.test=compress-test $USE_RTA
elif [ "$TARGET" = "all" ] || [ -z "$TARGET" ]; then
    echo "Running all examples..."
    mvn clean verify -pl maven-plugin $USE_RTA
else
    echo "Usage: $0 [quick|compress|all] [--rta]"
    echo "  quick    - Run only quick-test"
    echo "  compress - Run only compress-test"
    echo "  all      - Run all examples (default)"
    echo "  --rta    - Use RTA instead of CHA for call graph analysis"
    exit 1
fi