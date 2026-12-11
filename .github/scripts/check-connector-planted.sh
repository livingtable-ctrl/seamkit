#!/usr/bin/env bash
# Proves that the Connector check catches a Fabric jar that does not refuse to run under Sinytra Connector (R315 M-a;
# job connector-forge). It runs connector-check.sh with such a jar in place of the kit: by default the bystander test
# mod's Fabric jar (./gradlew :fabric:remapBystanderJar), a plain Fabric mod that does not use the kit and refuses
# nothing. The check must exit with 1, its control case must pass, and its kit case must fail on the server having
# finished starting. Prints "planted fault caught" when all of that holds; on any failure it prints the check's whole
# output.
#
# Usage, from anywhere in the repository:
#   check-connector-planted.sh <template-dir> <mods-dir> [<planted-jar>]
# <template-dir> and <mods-dir> as for connector-check.sh; <planted-jar> defaults to
# fabric/build/bystander-libs/seamkit_bystander-fabric-<version>.jar.
set -uo pipefail

SCRIPT_DIR=$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)
REPO_ROOT=$(cd "$SCRIPT_DIR/../.." && pwd)
readonly SCRIPT_DIR REPO_ROOT

if [ "$#" -lt 2 ] || [ "$#" -gt 3 ]; then
    echo "usage: check-connector-planted.sh <template-dir> <mods-dir> [<planted-jar>]" >&2
    exit 2
fi
version=$(sed -n 's/^version=//p' "$REPO_ROOT/gradle.properties" | tr -d '\r')
planted=${3:-$REPO_ROOT/fabric/build/bystander-libs/seamkit_bystander-fabric-$version.jar}
if [ ! -f "$planted" ]; then
    echo "check-connector-planted: no planted jar at $planted (run ./gradlew :fabric:remapBystanderJar)"
    exit 2
fi

output=$(bash "$SCRIPT_DIR/connector-check.sh" "$1" "$2" "$planted" 2>&1)
status=$?
grep '^connector-check: ' <<< "$output"

# Prints the reason and the check's whole output, then fails.
fail() {
    echo "check-connector-planted: $*"
    echo "check-connector-planted: the whole connector-check output:"
    printf '%s\n' "$output"
    exit 1
}

if [ "$status" -eq 0 ]; then
    fail "connector-check passed with $(basename "$planted"): it cannot catch a jar that does not refuse"
fi
if [ "$status" -ne 1 ]; then
    fail "connector-check exited with $status, not 1: it did not get to judge the cases"
fi
if ! grep -q -x -F 'connector-check: control passed' <<< "$output"; then
    fail "the control case did not pass"
fi
if ! grep -q -F 'connector-check: kit FAILED: the server finished starting' <<< "$output"; then
    fail "the kit case did not fail on the server having finished starting"
fi
echo "planted fault caught"
