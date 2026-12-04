#!/usr/bin/env bash
# Proves that silentCheck catches an eager registration (CLAUDE.md, "Silent-when-unused check"; Task 15). It runs
# silentCheck with -Pseamkit.plantEagerRegistration, which compiles a planted fault into the kit: at startup, with no
# API call, the kit registers the item and the channel seamkit:planted and logs SEAMKIT_PLANTED. The check must fail,
# and its report (<loader>/build/silentcheck/report.txt) must hold, each as a whole "only in with:" line in its own
# section: the planted item in registries.txt ("minecraft:item key seamkit:planted"), the planted channel in
# channels.txt (Forge "channel seamkit:planted <version>", Fabric "channel play seamkit:planted"), and in latest.log a
# line ending in "SEAMKIT_PLANTED eager registration". A near miss such as seamkit:planted_block does not count.
# Prints "planted fault caught" when all of that holds.
#
# Usage: check-silent-planted.sh <forge|fabric>
set -euo pipefail

if [ "$#" -ne 1 ] || { [ "$1" != forge ] && [ "$1" != fabric ]; }; then
    echo "usage: check-silent-planted.sh <forge|fabric>" >&2
    exit 2
fi
loader=$1
report="${loader}/build/silentcheck/report.txt"

rm -f "$report"
if ./gradlew ":${loader}:silentCheck" -Pseamkit.plantEagerRegistration --console=plain; then
    echo "silentCheck ${loader} passed with the planted fault: it cannot catch an eager registration"
    exit 1
fi
if [ ! -f "$report" ]; then
    echo "silentCheck ${loader} failed without writing ${report}: it never got to the comparison"
    exit 1
fi

# The lines of one "== <item>" section of the report.
section() {
    awk -v want="== $1" '
        { sub(/\r$/, "") }
        /^== / { inside = ($0 == want); next }
        inside { print }
    ' "$report"
}

# Whether a section has a whole line matching the extended regular expression (anchored at both ends).
has_line() {
    local lines
    lines=$(section "$1")
    # One awk pass that reads all its input: no early exit, so no SIGPIPE under pipefail.
    awk -v re="^$2\$" '$0 ~ re { found = 1 } END { exit found ? 0 : 1 }' <<< "$lines"
}

readonly WITH='only in with: '
readonly ITEM_LINE="${WITH}minecraft:item key seamkit:planted"
if [ "$loader" = forge ]; then
    readonly CHANNEL_LINE="${WITH}channel seamkit:planted [^ ]+"
    readonly CHANNEL_TEXT='channel seamkit:planted <version>'
else
    readonly CHANNEL_LINE="${WITH}channel play seamkit:planted"
    readonly CHANNEL_TEXT='channel play seamkit:planted'
fi
readonly LOG_LINE="${WITH}.*SEAMKIT_PLANTED eager registration"

failures=()
has_line registries.txt "$ITEM_LINE" ||
    failures+=("its registries.txt section has no line '${WITH}minecraft:item key seamkit:planted'")
has_line channels.txt "$CHANNEL_LINE" || failures+=("its channels.txt section has no line '${WITH}${CHANNEL_TEXT}'")
has_line latest.log "$LOG_LINE" ||
    failures+=("its latest.log section has no '${WITH}' line ending in 'SEAMKIT_PLANTED eager registration'")

if [ "${#failures[@]}" -ne 0 ]; then
    echo "silentCheck ${loader} failed with the planted fault, but not on the planted registration:"
    printf '  %s\n' "${failures[@]}"
    echo "== ${report} =="
    cat "$report"
    exit 1
fi
echo "planted fault caught"
