#!/usr/bin/env bash
# Checks the game log of one of CI's runtime jobs (.github/workflows/build.yml: runtime-forge, runtime-fabric,
# runtime-neoforge). The test mod's client logs one SEAMKIT_PINGPONG_OK line per pong it handled, or a
# SEAMKIT_PINGPONG_BAD line instead (SeamTestModClient). This script fails if any BAD line is there, or if the pong of
# the client's join ping (nonce ci), the server's join pong (nonce join) or the pong of the ping the client sends after
# the oversize one (nonce after, Task 18) has no OK line with both flags true. It does not check the size error the
# oversize ping causes on the server: these jobs stay a round-trip test (Task 18 R254).
#
# Usage: check-runtime-log.sh <log>
set -euo pipefail

# The expected line, written once: %s is the nonce. A line passes if it ends with exactly this (a trailing \r too).
readonly EXPECTED_FORMAT='SEAMKIT_PINGPONG_OK nonce=%s serverMain=true clientMain=true'
readonly NONCES=(ci join after)
readonly BAD_MARK='SEAMKIT_PINGPONG_BAD'

if [ "$#" -ne 1 ]; then
    echo "usage: check-runtime-log.sh <log>" >&2
    exit 2
fi
log=$1

if [ ! -f "$log" ] || [ ! -s "$log" ]; then
    echo "runtime log check: no log at $log"
    exit 1
fi

echo "== SEAMKIT_ lines in $log =="
grep -aF 'SEAMKIT_' "$log" || echo "(none)"
echo "=="

failures=()
if grep -qF "$BAD_MARK" "$log"; then
    failures+=("the log has a $BAD_MARK line")
fi
for nonce in "${NONCES[@]}"; do
    # shellcheck disable=SC2059 # the format is the constant above
    expected=$(printf "$EXPECTED_FORMAT" "$nonce")
    if ! awk -v want="$expected" '
        { sub(/\r$/, "") }
        length($0) >= length(want) && substr($0, length($0) - length(want) + 1) == want { found = 1; exit }
        END { exit found ? 0 : 1 }
    ' "$log"; then
        failures+=("no line ends with: $expected")
    fi
done

if [ "${#failures[@]}" -gt 0 ]; then
    for failure in "${failures[@]}"; do
        echo "runtime log check: $failure"
    done
    echo "== last 100 lines of $log =="
    tail -n 100 "$log"
    echo "runtime log check failed"
    exit 1
fi
echo "runtime log check passed"
