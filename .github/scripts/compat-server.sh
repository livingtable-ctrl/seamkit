#!/usr/bin/env bash
# The dedicated server side of CI's network compatibility cases (Task 18; .github/workflows/build.yml, job compat).
#
# Usage, from anywhere in the repository:
#   compat-server.sh start <loader> <case>
#   compat-server.sh finish <loader> <case> <client-outcome>
# <loader> is forge or fabric; <case> is same, mismatch, noclient, vanilla or vanilla-kit.
#
# start: copies the installed server template (silentCheck's, .gradle/seamkit-silentcheck/) to compat/server/, writes
# eula.txt, server.properties and (Forge) config/fml.toml, puts exactly the case's server mods (from
# <loader>/build/compat-jars/, which :<loader>:compatJars fills) into mods/, and starts the server on 127.0.0.1:25565
# in the background: stdin from the fifo compat/server.in (held open by a background process), stdout and stderr to
# compat/server.log, its PID in compat/server.pid. It waits at most 300 s for the line ending in
# For help, type "help", then starts the watchdog in the background and returns.
#
# The watchdog (an internal subcommand, "watchdog <loader> <case>") polls compat/server.log every 2 s for the case's
# verdict line (check-compat-log.sh --verdict: the kit's refusal line, R273, for vanilla-kit and Fabric noclient;
# Forge's login-phase disconnect line for Forge noclient; "Offline joined the game" for vanilla; none for same and
# mismatch, whose client quits by itself), waits a settle time (vanilla 20 s, others 5 s) and kills the client
# (every process whose command line holds seamkit.ci.client, the system property the compat job gives the client's
# JVM). 300 s after the server was ready it kills the client in every case. It writes one line per event to
# compat/watchdog.txt: "verdict <case> at <s>s", "killed client after verdict at <s>s clock <HH:MM:SS>" or
# "deadline: killed client at <s>s clock <HH:MM:SS>", <s> counted from the moment start saw the server ready, and the
# clock the wall-clock time just before the kill (date +%T: the clock and format of the server log's timestamps,
# which check-compat-log.sh compares with it).
#
# finish: stops the watchdog, sends "stop" to the server and waits at most 60 s for it to exit (then kills it), kills
# any client still running and waits at most 10 s for it to be gone (so its log is complete), copies the client's log
# (run/logs/latest.log) to compat/client.log (an empty file and a note when there is none), prints every SEAMKIT_ line
# of both logs, then runs check-compat-log.sh on them and exits with its status.
#
# It needs Java 17 (JAVA_HOME_17_X64, else JAVA_HOME) and GNU awk (gawk, which install-apt-packages.sh installs; the
# runner's plain awk may be mawk), and never uses sudo. The server launch is written for the ubuntu runner; the rest
# also runs under Git Bash on Windows.
set -euo pipefail

SCRIPT_DIR=$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)
REPO_ROOT=$(cd "$SCRIPT_DIR/../.." && pwd)
readonly SCRIPT_DIR REPO_ROOT
readonly COMPAT=compat
readonly PORT=25565
readonly READY_TIMEOUT=300
readonly WATCHDOG_DEADLINE=300
readonly STOP_TIMEOUT=60
readonly CLIENT_MARK=seamkit.ci.client
readonly READY_SUFFIX='For help, type "help"'

usage() {
    echo "usage: compat-server.sh start <forge|fabric> <case>" >&2
    echo "       compat-server.sh finish <forge|fabric> <case> <client-outcome>" >&2
    echo "<case>: same, mismatch, noclient, vanilla or vanilla-kit" >&2
    exit 2
}

# Up front, so a missing gawk is named at once instead of showing as a server that never became ready (the ready
# wait polls the log with gawk).
if ! command -v gawk > /dev/null 2>&1; then
    echo "compat-server.sh: gawk (GNU awk) is not installed; it is needed to read the server log (ubuntu: apt-get" \
        "install gawk, as .github/scripts/install-apt-packages.sh does)" >&2
    exit 2
fi

check_loader_and_case() {
    case "$1" in
        forge|fabric) ;;
        *) usage ;;
    esac
    case "$2" in
        same|mismatch|noclient|vanilla|vanilla-kit) ;;
        *) usage ;;
    esac
}

# A value from gradle.properties.
property() {
    local value
    value=$(sed -n "s/^$1=//p" gradle.properties | tr -d '\r')
    if [ -z "$value" ]; then
        echo "compat-server: gradle.properties has no $1" >&2
        exit 1
    fi
    printf '%s' "$value"
}

# Whether a file has a line that ends exactly with the text (a trailing carriage return ignored).
has_line_ending() {
    [ -f "$1" ] && gawk -v want="$2" '
        { sub(/\r$/, "") }
        length($0) >= length(want) && substr($0, length($0) - length(want) + 1) == want { found = 1; exit }
        END { exit found ? 0 : 1 }
    ' "$1"
}

now() {
    date +%s
}

# Kills every client process (the JVM and the launchers whose command lines hold the client's system property).
kill_client() {
    if command -v pkill > /dev/null; then
        pkill -f "$CLIENT_MARK" || true
    else
        echo "compat-server: note: no pkill here (Git Bash); no client killed"
    fi
}

# Waits at most 10 s for every client process to be gone, so the client's log is complete before it is copied.
wait_client_gone() {
    if ! command -v pgrep > /dev/null; then
        echo "compat-server: note: no pgrep here (Git Bash); not waiting for the client to end"
        return 0
    fi
    local waited=0
    while pgrep -f "$CLIENT_MARK" > /dev/null; do
        if [ "$waited" -ge 10 ]; then
            echo "compat-server: a client process is still running 10 s after the kill; copying its log anyway"
            return 0
        fi
        sleep 1
        waited=$((waited + 1))
    done
}

start() {
    local loader=$1 case_name=$2
    local mc version
    mc=$(property minecraft_version)
    version=$(property version)
    local template jars="$loader/build/compat-jars"
    if [ "$loader" = forge ]; then
        template=".gradle/seamkit-silentcheck/forge-$mc-$(property forge_version)"
    else
        template=".gradle/seamkit-silentcheck/fabric-$mc-$(property fabric_loader_version)-installer-$(property \
            silentcheck_fabric_installer_version)"
    fi
    # The template is complete only with its marker (buildSrc ServerTemplate.MARKER).
    if [ ! -f "$template/.seamkit-template-complete" ]; then
        echo "compat-server: no complete server template at $template (run :$loader:installSilentcheckServer)"
        exit 1
    fi

    # The case's server mods.
    local kit="seamkit-$loader-$mc-$version.jar"
    local testmod="seamkit_testmod-$loader-$version.jar"
    local testmod_alt="seamkit_testmod-$loader-$version-alt.jar"
    local bystander="seamkit_bystander-$loader-$version.jar"
    local mods=("$kit")
    case "$case_name" in
        same|noclient|vanilla-kit) mods+=("$testmod") ;;
        mismatch) mods+=("$testmod_alt") ;;
        vanilla) mods+=("$bystander") ;;
    esac
    if [ "$loader" = fabric ]; then
        mods+=("fabric-api-$(property fabric_version).jar")
    fi

    rm -rf "$COMPAT"
    mkdir -p "$COMPAT/server"
    cp -R "$template/." "$COMPAT/server/"
    rm -f "$COMPAT/server/.seamkit-template-complete"
    printf 'eula=true\n' > "$COMPAT/server/eula.txt"
    # buildSrc SilentServerSetup.SERVER_PROPERTIES, with a fixed port instead of server-port=0, and with explicit
    # flat-world layers: with level-type flat and no generator-settings, 1.20.1 logs
    # "[main/ERROR]: No key layers in MapLike[{}]" at startup (CI run 47290628702) before it falls back to its default
    # flat world, and the noclient case refuses every ERROR line in the server log. The layers are that same default
    # (bedrock, 2 dirt, grass block, plains), so the world does not change.
    local flat_settings='{"layers":[{"block":"minecraft:bedrock","height":1},{"block":"minecraft:dirt","height":2},'
    flat_settings+='{"block":"minecraft:grass_block","height":1}],"biome":"minecraft:plains"}'
    printf '%s\n' \
        'online-mode=false' \
        'level-type=minecraft\:flat' \
        "generator-settings=$flat_settings" \
        'level-seed=seamkit' \
        'generate-structures=false' \
        'spawn-protection=0' \
        'max-tick-time=-1' \
        'enable-rcon=false' \
        'enable-query=false' \
        'spawn-monsters=false' \
        'spawn-animals=false' \
        'spawn-npcs=false' \
        "server-port=$PORT" \
        'server-ip=127.0.0.1' \
        'view-distance=2' \
        'simulation-distance=2' \
        'sync-chunk-writes=true' > "$COMPAT/server/server.properties"
    if [ "$loader" = forge ]; then
        mkdir -p "$COMPAT/server/config"
        printf 'versionCheck = false\n' > "$COMPAT/server/config/fml.toml"
    fi
    rm -rf "$COMPAT/server/mods"
    mkdir -p "$COMPAT/server/mods"
    local mod
    for mod in "${mods[@]}"; do
        if [ ! -f "$jars/$mod" ]; then
            echo "compat-server: $jars/$mod does not exist (run :$loader:compatJars)"
            exit 1
        fi
        cp "$jars/$mod" "$COMPAT/server/mods/"
    done
    ls -l "$COMPAT/server/mods"
    local actual expected
    actual=$(ls -A "$COMPAT/server/mods" | LC_ALL=C sort)
    expected=$(printf '%s\n' "${mods[@]}" | LC_ALL=C sort)
    if [ "$actual" != "$expected" ]; then
        echo "compat-server: the server's mods/ must hold exactly: ${mods[*]}"
        exit 1
    fi

    # Java 17, with silentCheck's launch arguments: the en/US locale, 2 GB of heap.
    local java_home=${JAVA_HOME_17_X64:-${JAVA_HOME:-}}
    if [ -z "$java_home" ] || [ ! -x "$java_home/bin/java" ]; then
        echo "compat-server: no Java 17 (JAVA_HOME_17_X64 or JAVA_HOME)"
        exit 1
    fi
    if ! "$java_home/bin/java" -version 2>&1 | grep -q 'version "17'; then
        echo "compat-server: $java_home/bin/java is not Java 17"
        exit 1
    fi
    local args=(-Xmx2G -Duser.language=en -Duser.country=US)
    if [ "$loader" = forge ]; then
        args+=("@libraries/net/minecraftforge/forge/$mc-$(property forge_version)/unix_args.txt" nogui)
    else
        args+=(-jar fabric-server-launch.jar nogui)
    fi

    # The server's stdin is a fifo; a background process holds its write end open, so the server never reads an
    # end of file, and finish can send it "stop".
    mkfifo "$COMPAT/server.in"
    # Every background process gets its own stdin, stdout and stderr, so none holds the CI step's output open.
    nohup sleep infinity < /dev/null > "$COMPAT/server.in" 2> /dev/null &
    echo "$!" > "$COMPAT/fifo-holder.pid"
    (cd "$COMPAT/server" && exec "$java_home/bin/java" "${args[@]}" < ../server.in > ../server.log 2>&1) &
    local pid=$!
    echo "$pid" > "$COMPAT/server.pid"
    echo "compat-server: started the $loader server for case $case_name (PID $pid)"

    local waited=0
    until has_line_ending "$COMPAT/server.log" "$READY_SUFFIX"; do
        if ! kill -0 "$pid" 2> /dev/null; then
            echo "compat-server: the server exited before it was ready; last 100 lines of its log:"
            tail -n 100 "$COMPAT/server.log" || true
            exit 1
        fi
        if [ "$waited" -ge "$READY_TIMEOUT" ]; then
            echo "compat-server: the server was not ready after ${READY_TIMEOUT} s; last 100 lines of its log:"
            tail -n 100 "$COMPAT/server.log" || true
            exit 1
        fi
        sleep 2
        waited=$((waited + 2))
    done
    now > "$COMPAT/ready.txt"
    echo "compat-server: the server is ready after about ${waited} s"

    : > "$COMPAT/watchdog.txt"
    nohup bash "$SCRIPT_DIR/compat-server.sh" watchdog "$loader" "$case_name" \
        < /dev/null > "$COMPAT/watchdog.out" 2>&1 &
    echo "$!" > "$COMPAT/watchdog.pid"
    echo "compat-server: watchdog started (PID $!)"
}

watchdog() {
    local loader=$1 case_name=$2
    local ready settle=5 verdict_at= clock
    ready=$(cat "$COMPAT/ready.txt")
    if [ "$case_name" = vanilla ]; then
        settle=20
    fi
    while true; do
        local t elapsed
        t=$(now)
        elapsed=$((t - ready))
        if [ -z "$verdict_at" ] && bash "$SCRIPT_DIR/check-compat-log.sh" --verdict "$loader" "$case_name" \
                "$COMPAT/server.log" 2> /dev/null; then
            verdict_at=$t
            echo "verdict $case_name at ${elapsed}s" >> "$COMPAT/watchdog.txt"
        fi
        if [ -n "$verdict_at" ] && [ "$t" -ge $((verdict_at + settle)) ]; then
            clock=$(date +%T)
            kill_client
            echo "killed client after verdict at ${elapsed}s clock $clock" >> "$COMPAT/watchdog.txt"
            return 0
        fi
        if [ "$elapsed" -ge "$WATCHDOG_DEADLINE" ]; then
            clock=$(date +%T)
            kill_client
            echo "deadline: killed client at ${elapsed}s clock $clock" >> "$COMPAT/watchdog.txt"
            return 0
        fi
        sleep 2
    done
}

# Kills the process whose PID a file holds, if it still runs.
kill_pid_file() {
    local pid
    if [ -f "$1" ]; then
        pid=$(cat "$1")
        if kill -0 "$pid" 2> /dev/null; then
            kill "$pid" 2> /dev/null || true
        fi
    fi
}

finish() {
    local loader=$1 case_name=$2 outcome=$3
    kill_pid_file "$COMPAT/watchdog.pid"

    local pid=
    if [ -f "$COMPAT/server.pid" ]; then
        pid=$(cat "$COMPAT/server.pid")
    fi
    if [ -n "$pid" ] && kill -0 "$pid" 2> /dev/null; then
        # A write to a fifo nobody reads would block, so the write gets a time limit.
        # shellcheck disable=SC2016 # $1 is expanded by the inner bash
        timeout 10 bash -c 'echo stop > "$1"' _ "$COMPAT/server.in" || true
        local waited=0
        while kill -0 "$pid" 2> /dev/null && [ "$waited" -lt "$STOP_TIMEOUT" ]; do
            sleep 1
            waited=$((waited + 1))
        done
        if kill -0 "$pid" 2> /dev/null; then
            echo "compat-server: the server did not stop within ${STOP_TIMEOUT} s; killing it (PID $pid)"
            kill -9 "$pid" 2> /dev/null || true
        else
            echo "compat-server: the server stopped"
        fi
    else
        echo "compat-server: the server was not running at finish"
    fi
    kill_pid_file "$COMPAT/fifo-holder.pid"
    kill_client
    wait_client_gone

    mkdir -p "$COMPAT"
    if [ -f run/logs/latest.log ]; then
        cp run/logs/latest.log "$COMPAT/client.log"
    else
        echo "compat-server: note: the client wrote no log (run/logs/latest.log); compat/client.log is empty"
        : > "$COMPAT/client.log"
    fi
    if [ ! -f "$COMPAT/server.log" ]; then
        : > "$COMPAT/server.log"
    fi
    if [ ! -f "$COMPAT/watchdog.txt" ]; then
        : > "$COMPAT/watchdog.txt"
    fi
    echo "== watchdog =="
    cat "$COMPAT/watchdog.txt"
    echo "== SEAMKIT_ lines in the server log =="
    grep -aF 'SEAMKIT_' "$COMPAT/server.log" || echo "(none)"
    echo "== SEAMKIT_ lines in the client log =="
    grep -aF 'SEAMKIT_' "$COMPAT/client.log" || echo "(none)"
    echo "=="
    bash "$SCRIPT_DIR/check-compat-log.sh" "$case_name" "$COMPAT/server.log" "$COMPAT/client.log" "$outcome" \
        "$COMPAT/watchdog.txt" "$loader"
}

cd "$REPO_ROOT"
command=${1:-}
case "$command" in
    start)
        [ "$#" -eq 3 ] || usage
        check_loader_and_case "$2" "$3"
        start "$2" "$3"
        ;;
    watchdog)
        [ "$#" -eq 3 ] || usage
        check_loader_and_case "$2" "$3"
        watchdog "$2" "$3"
        ;;
    finish)
        [ "$#" -eq 4 ] || usage
        check_loader_and_case "$2" "$3"
        finish "$2" "$3" "$4"
        ;;
    *)
        usage
        ;;
esac
