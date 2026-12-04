#!/usr/bin/env bash
# Checks one network compatibility case of CI's compat jobs (Task 18; .github/workflows/build.yml, job compat): a real
# client joined a real installed dedicated server (.github/scripts/compat-server.sh). The case passes only if ALL its
# clauses hold; every failed clause is printed.
#
# Usage:
#   check-compat-log.sh <case> <server-log> <client-log> <client-outcome> <watchdog-file> [<loader>]
#   check-compat-log.sh --verdict <loader> <case> <server-log>
# <case> is same, mismatch, noclient, vanilla or vanilla-kit. <client-outcome> is the client step's outcome
# (success, failure, cancelled or skipped). <loader> is forge or fabric; it is required for mismatch and vanilla-kit
# (the kit's refusal line names Offline differently per loader, see below; and vanilla-kit's planted fault names a
# different clause per loader) and for noclient (Forge's registry check refuses the client there before the kit's
# check runs; see "noclient on Forge" below), and checked when given. The exit status is 0 when the case passes, 1
# when it fails, 2 on a usage error or when gawk is missing.
#
# It needs GNU awk (gawk): the clauses were proven on it, and the ubuntu runner's plain awk may be mawk
# (.github/scripts/install-apt-packages.sh installs gawk).
#
# --verdict (used by compat-server.sh's watchdog) exits 0 when the server log already holds the line the watchdog
# waits for in that case, 1 when it does not, 2 on a usage error: noclient (Fabric) and vanilla-kit, the kit's refusal
# line for Offline with MISSING_TEXT; noclient (Forge), the login-phase disconnect line below; vanilla, "Offline joined
# the game".
# same and mismatch have none (the client quits by itself), so --verdict always exits 1 for them.
#
# The kit's refusal line (R273, R274) is the server-side evidence wherever the kit's server check refuses Offline: the
# kit logs "Seam Kit refused <name>: <text>" at INFO right before it disconnects, <text> being exactly the disconnect
# text. (Vanilla's own "<name> lost connection: <text>" line is not used: on Forge, 1.20.1's disconnect can race with
# the channel's close and log "Disconnected" instead of the reason.) On Forge <name> is the profile name, so the line
# ends with REFUSAL_MISSING or REFUSAL_MISMATCH ("Seam Kit refused Offline: <text>"). On Fabric the refusal happens in
# the login phase, where <name> is the login's getUserName(), "<GameProfile> (<address>)" (see the noclient on Forge
# notes below for its form): the line holds "Seam Kit refused ", then a name part holding ",name=Offline,", and ends
# with ": <text>".
#
# The cases (Task 18 brief, R263 and R272; R273 and R274 for the refusal line):
# - same: kit and test mod on both sides. The client logs an OK pong line for nonces ci and after, no BAD pong and no
#   disconnect line, and quits with reason done; the server logs the kit's size error for the oversize reply. Planted
#   fault: the mismatch clauses evaluated on these same logs must fail, and among the failed ones must be the clause
#   that tells the cases apart (tag mismatch-text: the client's SEAMKIT_DISCONNECT line holding MISMATCH_TEXT; the
#   others, such as no quit with reason disconnect, fail on any good same logs); and MISMATCH_TEXT is in neither log.
#   The server log has no "Seam Kit refused " line.
# - mismatch: the server runs the alt test mod. The client logs the disconnect screen with MISMATCH_TEXT and quits
#   with reason disconnect; no OK pong. The server log has the kit's refusal line for Offline with MISMATCH_TEXT (the
#   server's check always runs: on Forge at PlayerLoggedInEvent, fired on the server right after it sends the login
#   packet; on Fabric in the login phase).
# - noclient: the client has the loader only (and Fabric API on Fabric). On Fabric, the server log has the kit's
#   refusal line for Offline with MISSING_TEXT; no exception, ERROR line or stack trace in the server log.
#   noclient on Forge (R272): Forge's registry sync refuses the client during login, before the kit's join check
#   (which runs at PlayerLoggedInEvent) can run. Texts, from the Forge 47.1.3 and Minecraft 1.20.1 sources:
#   - client log: net/minecraftforge/network/HandshakeHandler.java, handleRegistryLoading (L294-299) logs at ERROR
#     "Missing registry data for impl connection:" followed by one line per entry, "\t<registry>: <entry>\n";
#     GameData.injectSnapshot (L630-704) returns the unknown entries when the world is not local. The test mod's
#     entries are seamkit_testmod:..., so at least one listed entry must start with "seamkit_testmod:".
#   - server log: net/minecraft/server/network/ServerLoginPacketListenerImpl.java, onDisconnect (L148-150) logs
#     "{} lost connection: {}" with getUserName() (L152-154), "<GameProfile> (<address>)"; authlib 4.0.43's
#     GameProfile.toString is commons-lang's ToStringBuilder, "com.mojang.authlib.GameProfile@<hash>[id=<null>,
#     name=Offline,properties={},legacy=false]". So the line holds ",name=Offline," and ") lost connection: ". (The
#     reason is normally "End of stream": Connection.channelInactive, L141-142, disconnect.endOfStream.)
#   Clauses: the watchdog killed the client after its verdict; the client log has that ERROR line and a
#   seamkit_testmod: entry under it, and no "Seam Kit" text; the server log has the login-phase disconnect line, no
#   "Offline joined the game", no "Seam Kit" or "SEAMKIT_" line except the test mod's own startup line (so no refusal
#   line either, which also proves the kit's check never ran), and no exception, ERROR line or stack trace.
# - vanilla: a vanilla client and a server with the kit and the bystander mod (which does not use the kit). Offline
#   joins and has not lost the connection or left before the watchdog killed the client; the bystander's line is
#   there and no other line has "Seam Kit" or "SEAMKIT_". "Before the kill" is read from the timestamps: the
#   watchdog's kill line gives the wall-clock time it killed the client ("clock HH:MM:SS", from date +%T, the clock
#   and format of the server log's timestamps), and a loss or leave logged earlier than that time minus 1 s (the
#   timestamps have whole seconds) counts as before the kill. Times are placed after the server-ready line (the line
#   ending in For help, type "help"), so a run across midnight is read right.
# - vanilla-kit: a vanilla client and a server with the kit and the test mod. The server log has the kit's refusal
#   line for Offline with MISSING_TEXT. Planted fault: the vanilla clauses evaluated on these logs must fail, and
#   among the failed ones must be the clause that tells the cases apart, per loader: on Forge the kit disconnects
#   Offline after the join, so "lost the connection or left before the kill" (tag lost-before-kill); on Fabric the
#   kit refuses the login, so "no Offline joined the game" (tag no-join). The bystander and kit-line clauses fail on
#   any vanilla-kit logs, so they do not count.
# In every case but vanilla and vanilla-kit, an empty client log (compat-server.sh writes one when the client wrote
# none) fails.
set -euo pipefail

readonly CASES=(same mismatch noclient vanilla vanilla-kit)

usage() {
    echo "usage: check-compat-log.sh <case> <server-log> <client-log> <client-outcome> <watchdog-file> [<loader>]" >&2
    echo "       check-compat-log.sh --verdict <loader> <case> <server-log>" >&2
    echo "<case>: ${CASES[*]}; <loader>: forge or fabric (required for mismatch, noclient and vanilla-kit)" >&2
    exit 2
}

if ! command -v gawk > /dev/null 2>&1; then
    echo "check-compat-log.sh: gawk (GNU awk) is not installed; the clauses need it (ubuntu: apt-get install gawk)" >&2
    exit 2
fi

is_case() {
    local known
    for known in "${CASES[@]}"; do
        if [ "$known" = "$1" ]; then
            return 0
        fi
    done
    return 1
}

# ---- The expected texts, computed once from written-out version lines, as SeamGameTests.TESTMOD_VERSION builds
# them: the kit's wire version, then the sorted "<id>|<directions>|<optional>" lines, joined with \n (no trailing
# newline); SHA-256; the first 8 hex digits; prefixed with the test mod's protocol version "1-".
channel_version() {
    local digest
    digest=$(printf '%s' "$1" | sha256sum)
    printf '1-%s' "${digest:0:8}"
}
DEFAULT_LINES=$(printf '%s\n' \
    'seamkit-net:1' \
    'seamkit_testmod:blob|C|false' \
    'seamkit_testmod:ping|S|false' \
    'seamkit_testmod:ping_net|S|false' \
    'seamkit_testmod:pong|C|false')
ALT_LINES=$(printf '%s\n' \
    'seamkit-net:1' \
    'seamkit_testmod:blob|C|false' \
    'seamkit_testmod:extra|S|false' \
    'seamkit_testmod:ping|S|false' \
    'seamkit_testmod:ping_net|S|false' \
    'seamkit_testmod:pong|C|false')
DEFAULT_VERSION=$(channel_version "$DEFAULT_LINES")
ALT_VERSION=$(channel_version "$ALT_LINES")
readonly DEFAULT_VERSION ALT_VERSION
readonly TEXT_START="Seam Kit channel 'seamkit_testmod' version mismatch: server"
readonly TEXT_END='Install matching mod versions.'
readonly MISMATCH_TEXT="$TEXT_START $ALT_VERSION, client $DEFAULT_VERSION. $TEXT_END"
readonly MISSING_TEXT="$TEXT_START $DEFAULT_VERSION, client missing. $TEXT_END"
readonly SIZE_TEXT='Payload seamkit_testmod:blob is 1048577 bytes; the 1.20.1 clientbound limit is 1048576'
readonly PONG_FORMAT='SEAMKIT_PINGPONG_OK nonce=%s serverMain=true clientMain=true'
readonly DISCONNECT_MARK='SEAMKIT_DISCONNECT screen=DisconnectedScreen reason='
readonly READY_SUFFIX='For help, type "help"'
readonly JOINED='Offline joined the game'
readonly BYSTANDER_LINE='SEAMKIT_BYSTANDER loaded'
readonly KILLED_AFTER_VERDICT='killed client after verdict'
# The watchdog's kill line: "killed client after verdict at <s>s clock <HH:MM:SS>" (compat-server.sh).
readonly KILL_CLOCK_SED="s/^$KILLED_AFTER_VERDICT at [0-9][0-9]*s clock \\([0-9][0-9]:[0-9][0-9]:[0-9][0-9]\\)\$/\\1/p"
# Forge noclient (R272), see the header for the sources.
readonly FORGE_REGISTRY_ERROR='Missing registry data for impl connection'
readonly LOGIN_PROFILE_MARK=',name=Offline,'
readonly LOGIN_LOST_MARK=') lost connection: '
readonly TESTMOD_STARTUP_LINE='seamkit_testmod loaded'
# The kit's refusal log line (R273/R274), "Seam Kit refused <name>: <text>", logged by the server's join check right
# before it disconnects. On Forge <name> is the profile name, so the line ends with REFUSAL_MISSING or
# REFUSAL_MISMATCH; on Fabric's login phase it is the login's getUserName(), "<GameProfile> (<address>)", which holds
# LOGIN_PROFILE_MARK (see has_refusal).
readonly REFUSAL_START='Seam Kit refused '
readonly REFUSAL_MISSING="${REFUSAL_START}Offline: $MISSING_TEXT"
readonly REFUSAL_MISMATCH="${REFUSAL_START}Offline: $MISMATCH_TEXT"

# ---- Line helpers. Every log is read through a copy without carriage returns.

# Whether a file has a line that ends exactly with the text.
has_line_ending() {
    gawk -v want="$2" '
        length($0) >= length(want) && substr($0, length($0) - length(want) + 1) == want { found = 1; exit }
        END { exit found ? 0 : 1 }
    ' "$1"
}

# Whether a file has a line holding the text.
has_text() {
    grep -qF -- "$2" "$1"
}

# Whether a file has a line holding both texts.
has_line_with_both() {
    gawk -v a="$2" -v b="$3" 'index($0, a) && index($0, b) { found = 1; exit } END { exit found ? 0 : 1 }' "$1"
}

# Whether a server log has the kit's refusal line for Offline with the text (R273/R274). Usage:
# has_refusal <file> <loader> <text>. Forge: a line ends with "Seam Kit refused Offline: <text>". Fabric: a line
# holds "Seam Kit refused ", and after it (the first one) comes a name part holding ",name=Offline," and then
# ": <text>" at the end of the line. With no loader (only in the planted mismatch check of a same run without the
# loader argument) either form counts.
has_refusal() {
    gawk -v loader="$2" -v text="$3" -v start="$REFUSAL_START" -v profile="$LOGIN_PROFILE_MARK" '
        function ends_with(s, suffix) {
            return length(s) >= length(suffix) && substr(s, length(s) - length(suffix) + 1) == suffix
        }
        loader != "fabric" && ends_with($0, start "Offline: " text) { found = 1; exit }
        loader != "forge" && (at = index($0, start)) {
            rest = substr($0, at + length(start))
            suffix = ": " text
            if (length(rest) > length(suffix) && ends_with(rest, suffix) \
                    && index(substr(rest, 1, length(rest) - length(suffix)), profile)) {
                found = 1
                exit
            }
        }
        END { exit found ? 0 : 1 }
    ' "$1"
}

# The form of the refusal line expected on LOADER, for a message. Usage: refusal_form <forge line> <text>.
refusal_form() {
    case "$LOADER" in
        forge) printf 'a line ending with: %s' "$1" ;;
        fabric) printf 'a line holding "%s<a name holding %s>: %s" at its end' "$REFUSAL_START" \
            "$LOGIN_PROFILE_MARK" "$2" ;;
        *) printf 'a line ending with "%s", or the Fabric form with a name holding %s' "$1" "$LOGIN_PROFILE_MARK" ;;
    esac
}

# Prints the lines that hold an exception, an ERROR record or a stack trace line.
problem_lines() {
    gawk '
        index($0, "Exception") || index($0, "Caused by") || index($0, "/ERROR]") || /^[ \t]+at / { print }
    ' "$1"
}

# Prints the lines holding "Seam Kit" or "SEAMKIT_", except those ending with the allowed text (if given).
kit_lines() {
    gawk -v allowed="${2:-}" '
        (index($0, "Seam Kit") || index($0, "SEAMKIT_")) {
            tail = substr($0, length($0) - length(allowed) + 1)
            if (allowed != "" && length($0) >= length(allowed) && tail == allowed) {
                next
            }
            print
        }
    ' "$1"
}

# ---- The clauses. Each check_<case> function appends, per failed clause, its text to the array FAILURES and its
# tag (a short fixed name) to FAILED_TAGS; the planted faults look for one tag among the failed ones.

FAILURES=()
FAILED_TAGS=()
# Usage: fail <tag> <text...>; the clause text is the other arguments, joined with spaces.
fail() {
    FAILED_TAGS+=("$1")
    shift
    FAILURES+=("$*")
}

# Runs another case's check on the same logs, by itself and with its output dropped, and sets PLANTED_TAGS to the
# tags of its failed clauses; this case's own failures are kept.
PLANTED_TAGS=()
run_planted() {
    local kept=("${FAILURES[@]+"${FAILURES[@]}"}") kept_tags=("${FAILED_TAGS[@]+"${FAILED_TAGS[@]}"}")
    FAILURES=()
    FAILED_TAGS=()
    "$1" > /dev/null
    PLANTED_TAGS=("${FAILED_TAGS[@]+"${FAILED_TAGS[@]}"}")
    FAILURES=("${kept[@]+"${kept[@]}"}")
    FAILED_TAGS=("${kept_tags[@]+"${kept_tags[@]}"}")
}

# Whether the planted check failed the clause with the tag.
planted_failed() {
    local tag
    for tag in "${PLANTED_TAGS[@]+"${PLANTED_TAGS[@]}"}"; do
        if [ "$tag" = "$1" ]; then
            return 0
        fi
    done
    return 1
}

# The tags of the planted check's failed clauses, for a message.
planted_tags() {
    if [ "${#PLANTED_TAGS[@]}" -eq 0 ]; then
        printf 'none'
    else
        printf '%s' "${PLANTED_TAGS[*]}"
    fi
}

require_client_log() {
    if [ ! -s "$CLIENT" ]; then
        fail client-log "the client log is empty (the client wrote none)"
    fi
}

require_outcome_success() {
    if [ "$OUTCOME" != "success" ]; then
        fail outcome "the client step's outcome is '$OUTCOME', not 'success' (the client should quit by itself)"
    fi
}

require_killed_after_verdict() {
    if ! has_text "$WATCHDOG" "$KILLED_AFTER_VERDICT"; then
        fail killed-after-verdict \
            "the watchdog file has no '$KILLED_AFTER_VERDICT' line (no verdict line came before its deadline)"
    fi
}

require_no_problem_lines() {
    local problems
    problems=$(problem_lines "$SERVER")
    if [ -n "$problems" ]; then
        fail problem-lines "the server log has exception, ERROR or stack trace lines:"$'\n'"$problems"
    fi
}

check_same() {
    require_client_log
    require_outcome_success
    local nonce expected
    for nonce in ci after; do
        # shellcheck disable=SC2059 # the format is the constant above
        expected=$(printf "$PONG_FORMAT" "$nonce")
        if ! has_line_ending "$CLIENT" "$expected"; then
            fail "pong-$nonce" "no client log line ends with: $expected"
        fi
    done
    if has_text "$CLIENT" 'SEAMKIT_PINGPONG_BAD'; then
        fail pong-bad "the client log has a SEAMKIT_PINGPONG_BAD line"
    fi
    if has_text "$CLIENT" 'SEAMKIT_DISCONNECT'; then
        fail disconnect-line "the client log has a SEAMKIT_DISCONNECT line"
    fi
    if ! has_line_ending "$CLIENT" 'SEAMKIT_QUIT reason=done'; then
        fail quit-done "no client log line ends with: SEAMKIT_QUIT reason=done"
    fi
    if ! has_text "$SERVER" "$SIZE_TEXT"; then
        fail size-error "the server log does not hold the kit's size error: $SIZE_TEXT"
    fi
    if has_text "$SERVER" "$REFUSAL_START"; then
        fail no-refusal "the server log has a '$REFUSAL_START' line:"$'\n'"$(grep -F "$REFUSAL_START" "$SERVER")"
    fi
    # The planted fault: the mismatch check on these logs must fail its clause that tells the cases apart (the
    # others, such as the quit reason or an OK pong line, fail on any good same logs), and neither log may hold
    # MISMATCH_TEXT.
    run_planted check_mismatch
    local held=1
    if ! planted_failed mismatch-text; then
        held=0
        fail planted "planted fault: the mismatch check's clause mismatch-text (the client's '$DISCONNECT_MARK'" \
            "line with the mismatch text) did not fail on the logs of the same case (failed clauses:" \
            "$(planted_tags))"
    fi
    if has_text "$SERVER" "$MISMATCH_TEXT" || has_text "$CLIENT" "$MISMATCH_TEXT"; then
        held=0
        fail planted "planted fault: a log of the same case holds the mismatch text: $MISMATCH_TEXT"
    fi
    if [ "$held" -eq 1 ]; then
        echo "planted mismatch check failed as expected (clause: mismatch-text)"
    fi
}

check_mismatch() {
    require_client_log
    require_outcome_success
    if ! gawk -v mark="$DISCONNECT_MARK" -v want="$MISMATCH_TEXT" '
            { at = index($0, mark) }
            at && index(substr($0, at + length(mark)), want) { found = 1; exit }
            END { exit found ? 0 : 1 }
        ' "$CLIENT"; then
        fail mismatch-text "no client log line has '$DISCONNECT_MARK' followed by text holding: $MISMATCH_TEXT"
    fi
    if ! has_line_ending "$CLIENT" 'SEAMKIT_QUIT reason=disconnect'; then
        fail quit-disconnect "no client log line ends with: SEAMKIT_QUIT reason=disconnect"
    fi
    if has_text "$CLIENT" 'SEAMKIT_PINGPONG_OK'; then
        fail pong-ok "the client log has a SEAMKIT_PINGPONG_OK line"
    fi
    if ! has_refusal "$SERVER" "$LOADER" "$MISMATCH_TEXT"; then
        fail refusal-mismatch "the server log has no kit refusal line for Offline with the mismatch text" \
            "($(refusal_form "$REFUSAL_MISMATCH" "$MISMATCH_TEXT"))"
    fi
    if [ "$ALT_VERSION" = "$DEFAULT_VERSION" ]; then
        fail versions-differ "the alt and default versions are the same: $ALT_VERSION"
    fi
}

check_noclient_fabric() {
    require_client_log
    require_killed_after_verdict
    if ! has_refusal "$SERVER" fabric "$MISSING_TEXT"; then
        fail refusal-missing "the server log has no kit refusal line for Offline with the missing text" \
            "($(refusal_form "$REFUSAL_MISSING" "$MISSING_TEXT"))"
    fi
    require_no_problem_lines
}

check_noclient_forge() {
    require_client_log
    require_killed_after_verdict
    local status=0
    gawk -v mark="$FORGE_REGISTRY_ERROR" '
        # The listing ends at the empty line its message ends with, or at the next log record.
        listing && (/^\[/ || $0 == "") { listing = 0 }
        listing {
            line = $0
            sub(/^[ \t]+/, "", line)
            at = index(line, ": ")
            if (at && index(substr(line, at + 2), "seamkit_testmod:") == 1) { found = 1 }
        }
        index($0, mark) { seen = 1; listing = 1 }
        END { exit found ? 0 : (seen ? 3 : 4) }
    ' "$CLIENT" || status=$?
    case "$status" in
        0) ;;
        3) fail registry-listing \
            "the client log's '$FORGE_REGISTRY_ERROR' listing has no entry starting with seamkit_testmod:" ;;
        *) fail registry-error "the client log has no '$FORGE_REGISTRY_ERROR' line" ;;
    esac
    if has_text "$CLIENT" 'Seam Kit'; then
        fail client-kit-text "the client log holds 'Seam Kit' text:"$'\n'"$(grep -F 'Seam Kit' "$CLIENT")"
    fi
    if ! has_line_with_both "$SERVER" "$LOGIN_PROFILE_MARK" "$LOGIN_LOST_MARK"; then
        fail login-disconnect "the server log has no login-phase disconnect line (holding '$LOGIN_PROFILE_MARK' and" \
            "'$LOGIN_LOST_MARK')"
    fi
    if has_text "$SERVER" "$JOINED"; then
        fail joined "the server log has '$JOINED'"
    fi
    local kit
    kit=$(kit_lines "$SERVER" "$TESTMOD_STARTUP_LINE")
    if [ -n "$kit" ]; then
        fail kit-lines "the server log has 'Seam Kit' or 'SEAMKIT_' lines:"$'\n'"$kit"
    fi
    require_no_problem_lines
}

check_vanilla() {
    require_killed_after_verdict
    if ! has_text "$SERVER" "$JOINED"; then
        fail no-join "the server log has no '$JOINED' line"
    else
        local kill_clock early status=0
        kill_clock=$(sed -n "$KILL_CLOCK_SED" "$WATCHDOG" | head -n 1)
        if [ -z "$kill_clock" ]; then
            fail kill-clock "the watchdog file gives no kill time ('$KILLED_AFTER_VERDICT at <s>s clock <HH:MM:SS>')"
        else
            # Prints each line after the join that has Offline losing the connection or leaving before the kill: at
            # a time earlier than the kill's clock time minus 1 s. Times count from the server-ready line, and a
            # time earlier than that line's is on the next day.
            early=$(gawk -v ready="$READY_SUFFIX" -v joined="$JOINED" -v kill="$kill_clock" '
                function seconds(text,    t) {
                    if (!match(text, /[0-9][0-9]:[0-9][0-9]:[0-9][0-9]/)) { return -1 }
                    t = substr(text, RSTART, 8)
                    return substr(t, 1, 2) * 3600 + substr(t, 4, 2) * 60 + substr(t, 7, 2)
                }
                function since_ready(t) { return t >= ready_at ? t - ready_at : t - ready_at + 86400 }
                BEGIN { ready_at = -1 }
                ready_at < 0 && length($0) >= length(ready) \
                        && substr($0, length($0) - length(ready) + 1) == ready {
                    ready_at = seconds($0)
                    if (ready_at >= 0) { kill_at = since_ready(seconds(kill)) }
                }
                after_join && (index($0, "Offline lost connection") || index($0, "Offline left the game")) {
                    t = seconds($0)
                    if (t < 0 || ready_at < 0 || since_ready(t) < kill_at - 1) { print }
                }
                index($0, joined) { after_join = 1 }
                END { if (ready_at < 0) { exit 3 } }
            ' "$SERVER") || status=$?
            if [ "$status" -eq 3 ]; then
                fail ready-line "the server log has no timestamped line ending with: $READY_SUFFIX (the kill time" \
                    "cannot be placed)"
            elif [ -n "$early" ]; then
                fail lost-before-kill "Offline lost the connection or left before the watchdog's kill (at" \
                    "$kill_clock, 1 s margin):"$'\n'"$early"
            fi
        fi
    fi
    if ! has_text "$SERVER" "$BYSTANDER_LINE"; then
        fail bystander "the server log has no '$BYSTANDER_LINE' line"
    fi
    local kit
    kit=$(kit_lines "$SERVER" "$BYSTANDER_LINE")
    if [ -n "$kit" ]; then
        fail kit-lines "the server log has 'Seam Kit' or 'SEAMKIT_' lines other than the bystander's:"$'\n'"$kit"
    fi
}

check_vanilla_kit() {
    require_killed_after_verdict
    if ! has_refusal "$SERVER" "$LOADER" "$MISSING_TEXT"; then
        fail refusal-missing "the server log has no kit refusal line for Offline with the missing text" \
            "($(refusal_form "$REFUSAL_MISSING" "$MISSING_TEXT"))"
    fi
    # The planted fault: the vanilla check on these logs must fail its clause that tells the cases apart, per loader:
    # on Forge the kit disconnects Offline after the join, on Fabric it refuses the login. The bystander and kit-line
    # clauses fail on any vanilla-kit logs, so they do not count.
    local wanted
    if [ "$LOADER" = forge ]; then
        wanted=lost-before-kill
    else
        wanted=no-join
    fi
    run_planted check_vanilla
    if planted_failed "$wanted"; then
        echo "planted vanilla check failed as expected (clause: $wanted)"
    else
        fail planted "planted fault: on $LOADER the vanilla check's clause $wanted did not fail on the logs of the" \
            "vanilla-kit case (failed clauses: $(planted_tags))"
    fi
}

# A copy of a log without carriage returns, in the scratch directory; an absent file becomes an empty copy.
clean_copy() {
    local target
    target="$SCRATCH/$2"
    if [ -f "$1" ]; then
        tr -d '\r' < "$1" > "$target"
    else
        echo "note: $1 does not exist; read as empty" >&2
        : > "$target"
    fi
    printf '%s' "$target"
}

# The verdict line the watchdog waits for in a case, as a check on the server log.
verdict_present() {
    local loader=$1 case_name=$2 server=$3
    case "$case_name" in
        noclient)
            if [ "$loader" = "forge" ]; then
                has_line_with_both "$server" "$LOGIN_PROFILE_MARK" "$LOGIN_LOST_MARK"
            else
                has_refusal "$server" fabric "$MISSING_TEXT"
            fi
            ;;
        vanilla-kit) has_refusal "$server" "$loader" "$MISSING_TEXT" ;;
        vanilla) has_text "$server" "$JOINED" ;;
        *) return 1 ;;
    esac
}

SCRATCH=$(mktemp -d)
trap 'rm -rf "$SCRATCH"' EXIT

if [ "${1:-}" = "--verdict" ]; then
    if [ "$#" -ne 4 ] || ! is_case "$3" || { [ "$2" != forge ] && [ "$2" != fabric ]; }; then
        usage
    fi
    if verdict_present "$2" "$3" "$(clean_copy "$4" server.log)"; then
        exit 0
    fi
    exit 1
fi

if [ "$#" -lt 5 ] || [ "$#" -gt 6 ] || ! is_case "$1"; then
    usage
fi
CASE=$1
OUTCOME=$4
LOADER=${6:-}
if [ -n "$LOADER" ] && [ "$LOADER" != forge ] && [ "$LOADER" != fabric ]; then
    usage
fi
if { [ "$CASE" = mismatch ] || [ "$CASE" = noclient ] || [ "$CASE" = vanilla-kit ]; } && [ -z "$LOADER" ]; then
    echo "check-compat-log.sh: the $CASE case needs the loader (forge or fabric) as the sixth argument" >&2
    usage
fi
SERVER=$(clean_copy "$2" server.log)
CLIENT=$(clean_copy "$3" client.log)
WATCHDOG=$(clean_copy "$5" watchdog.txt)
readonly CASE OUTCOME LOADER SERVER CLIENT WATCHDOG

echo "== compat check: case $CASE${LOADER:+ on $LOADER}, client outcome $OUTCOME =="
echo "default test-mod version $DEFAULT_VERSION, alt version $ALT_VERSION"
case "$CASE" in
    same) check_same ;;
    mismatch) check_mismatch ;;
    noclient)
        if [ "$LOADER" = forge ]; then
            check_noclient_forge
        else
            check_noclient_fabric
        fi
        ;;
    vanilla) check_vanilla ;;
    vanilla-kit) check_vanilla_kit ;;
esac

if [ "${#FAILURES[@]}" -gt 0 ]; then
    for failure in "${FAILURES[@]}"; do
        echo "compat check ($CASE): $failure"
    done
    echo "compat check failed: case $CASE"
    exit 1
fi
echo "compat check passed: case $CASE"
