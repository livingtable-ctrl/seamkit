#!/usr/bin/env bash
# The Connector check (R311, R312; .github/workflows/build.yml, job connector-forge): the Fabric build of Seam Kit
# must refuse to start on Forge under Sinytra Connector, with its own readable text.
#
# Usage, from anywhere in the repository:
#   connector-check.sh <template-dir> <mods-dir> [<kit-jar>]
#   connector-check.sh --judge <control|kit> <case-dir> <exit-code> [<kit-jar>]
# <template-dir>: the installed Forge server (./gradlew :forge:installSilentcheckServer puts it in
#   .gradle/seamkit-silentcheck/forge-<minecraft>-<forge>).
# <mods-dir>: the Connector and Forgified Fabric API jars (./gradlew :forge:connectorCheckJars puts them in
#   forge/build/connector-check/mods).
# <kit-jar>: the kit's Fabric jar; default fabric/build/libs/seamkit-fabric-<version>.jar (./gradlew
#   :fabric:remapJar). Give another jar to run a planted fault, such as a build without the refusal: the kit case
#   must then fail (.github/scripts/check-connector-planted.sh runs that with the bystander test mod's Fabric jar).
# --judge: applies one case's clauses to the logs of a finished run in <case-dir> (a copy of
#   build/connector-check/<case>), without starting a server. For testing the clauses on edited logs.
#
# Two cases, each in a fresh copy of the template under build/connector-check/<case>/ with eula=true, a flat world and
# "stop" on stdin:
# - control: Connector and Forgified Fabric API. Passes only if the server stops by itself before the timeout, no log
#   has "Failed to start the minecraft server", logs/debug.log shows that Forge found Connector's mod file
#   ("Found valid mod file <file> with {connectormod} mods", which Forge's mod discovery logs at DEBUG for every mod
#   file it accepts), the console log or log has vanilla's ready line ("Done (<n>s)! For help, type"), and the server
#   exits with 0.
# - kit: the same mods plus the kit jar. Passes only if the server stops by itself before the timeout, Forge found
#   Connector's mod file as above, Connector transformed the kit jar (its DEBUG line "Jar <kit jar file name>
#   transformed in" in logs/debug.log), neither log has "Done (", the console log or log has vanilla's "Failed to
#   start the minecraft server" line, and the console log, log or a crash report holds the kit's refusal text. The
#   exit code is printed but not checked: vanilla 1.20.1's server Main logs a startup failure and returns, so the JVM
#   exits with 0 (seen with Forge 47.1.3 and Connector 1.0.0-beta.49; R314).
# It prints "connector-check: <case> passed" per case, or the failing clause and the end of the server log, and exits
# with 1 if any case failed (2 for bad arguments). Each server gets at most CONNECTOR_CHECK_TIMEOUT seconds (default
# 600; a whole number), then it is killed and its case fails. If the script ends or is interrupted (INT, TERM)
# while a server runs, it stops that server first. Only the server this script started is killed: on Linux with
# kill; on Git Bash, where the shell's PID is not the java.exe process, with taskkill on its Windows PID
# (/proc/<pid>/winpid).
#
# Java: $JAVA_HOME/bin/java if JAVA_HOME is set, else java on the PATH; it must be Java 17. Runs under Git Bash on
# Windows and on the ubuntu runner.
set -uo pipefail

SCRIPT_DIR=$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)
REPO_ROOT=$(cd "$SCRIPT_DIR/../.." && pwd)
readonly SCRIPT_DIR REPO_ROOT
TIMEOUT=${CONNECTOR_CHECK_TIMEOUT:-600}
if ! [[ "$TIMEOUT" =~ ^[0-9]+$ ]]; then
    echo "connector-check: CONNECTOR_CHECK_TIMEOUT must be a whole number of seconds, not '$TIMEOUT'" >&2
    echo "usage: connector-check.sh <template-dir> <mods-dir> [<kit-jar>]" >&2
    exit 2
fi
readonly TIMEOUT
REFUSAL='seamkit-fabric is running under Sinytra Connector next to Forge; '
REFUSAL+='install only the Forge build of Seam Kit (seamkit-forge).'
readonly REFUSAL
readonly DONE='Done ('
readonly START_FAILED='Failed to start the minecraft server'
readonly READY_REGEX='Done \([0-9.]+s\)! For help, type'
readonly CONNECTOR_REGEX='Found valid mod file [^ ]+ with \{connectormod\} mods'

usage() {
    echo "usage: connector-check.sh <template-dir> <mods-dir> [<kit-jar>]" >&2
    echo "       connector-check.sh --judge <control|kit> <case-dir> <exit-code> [<kit-jar>]" >&2
    exit 2
}

property() {
    sed -n "s/^$1=//p" "$REPO_ROOT/gradle.properties" | tr -d '\r'
}

version=$(property version)
default_kit_jar=$REPO_ROOT/fabric/build/libs/seamkit-fabric-$version.jar
mode=run
if [ "${1:-}" = --judge ]; then
    mode=judge
    [ $# -ge 4 ] && [ $# -le 5 ] || usage
    judge_case=$2
    judge_dir=$3
    judge_exit=$4
    kit_jar=${5:-$default_kit_jar}
    case "$judge_case" in control | kit) ;; *) usage ;; esac
    if ! [[ "$judge_exit" =~ ^[0-9]+$ ]]; then
        echo "connector-check: the exit code must be a whole number, not '$judge_exit'" >&2
        usage
    fi
else
    [ $# -ge 2 ] && [ $# -le 3 ] || usage
    template=$1
    mods_dir=$2
    kit_jar=${3:-$default_kit_jar}
fi

if [ "$mode" = run ]; then
    if [ ! -f "$template/.seamkit-template-complete" ]; then
        echo "connector-check: no complete server template at $template (run ./gradlew :forge:installSilentcheckServer)"
        exit 2
    fi
    shopt -s nullglob
    mod_jars=("$mods_dir"/*.jar)
    shopt -u nullglob
    if [ "${#mod_jars[@]}" -ne 2 ]; then
        echo "connector-check: $mods_dir must hold exactly the Connector and Forgified Fabric API jars" \
            "(run ./gradlew :forge:connectorCheckJars); it holds ${#mod_jars[@]} jars"
        exit 2
    fi
    if [ ! -f "$kit_jar" ]; then
        echo "connector-check: no kit jar at $kit_jar (run ./gradlew :fabric:remapJar)"
        exit 2
    fi

    java=java
    if [ -n "${JAVA_HOME:-}" ]; then
        java=$JAVA_HOME/bin/java
    fi
    if ! "$java" -version 2>&1 | grep -q 'version "17'; then
        echo "connector-check: $java is not Java 17 (set JAVA_HOME to a JDK 17)"
        exit 2
    fi
fi

windows=false
case "$(uname -s)" in
    MINGW* | MSYS* | CYGWIN*) windows=true ;;
esac
args_file=unix_args.txt
if [ "$windows" = true ]; then
    args_file=win_args.txt
fi
args_path="libraries/net/minecraftforge/forge/$(property minecraft_version)-$(property forge_version)/$args_file"

# The text is searched as a fixed string in the console log, the server log and any crash report.
has_text() {
    local dir=$1 text=$2
    grep -q -F -- "$text" "$dir/console.log" "$dir/logs/latest.log" "$dir"/crash-reports/*.txt 2> /dev/null
}

has_done() {
    local dir=$1
    grep -q -F -- "$DONE" "$dir/console.log" "$dir/logs/latest.log" 2> /dev/null
}

has_ready_line() {
    local dir=$1
    grep -q -E -- "$READY_REGEX" "$dir/console.log" "$dir/logs/latest.log" 2> /dev/null
}

has_start_failed() {
    local dir=$1
    grep -q -F -- "$START_FAILED" "$dir/console.log" "$dir/logs/latest.log" 2> /dev/null
}

connector_loaded() {
    local dir=$1
    grep -q -E -- "$CONNECTOR_REGEX" "$dir/logs/debug.log" 2> /dev/null
}

kit_jar_transformed() {
    local dir=$1
    grep -q -F -- "Jar $(basename "$kit_jar") transformed in" "$dir/logs/debug.log" 2> /dev/null
}

# Stops the server this script started: kill on Linux; on Git Bash the java.exe behind the shell's PID, by its
# Windows PID, with its child processes.
stop_server() {
    local pid=$1
    if [ "$windows" = true ]; then
        local winpid
        winpid=$(cat "/proc/$pid/winpid" 2> /dev/null || true)
        if [ -n "$winpid" ]; then
            taskkill //F //T //PID "$winpid" > /dev/null 2>&1 || true
        fi
    fi
    kill "$pid" 2> /dev/null || true
    sleep 5
    kill -9 "$pid" 2> /dev/null || true
}

# The PID of the server this script has running, or empty. The trap stops it if the script ends or is interrupted
# while it runs.
live_pid=

on_exit() {
    if [ -n "$live_pid" ]; then
        echo "connector-check: stopping the server it started (PID $live_pid)" >&2
        stop_server "$live_pid"
        live_pid=
    fi
}

trap on_exit EXIT
trap 'exit 130' INT
trap 'exit 143' TERM

# Runs one case's server to its end (or its timeout) and sets the globals exit_code and timed_out.
run_server() {
    local case_name=$1
    shift
    local dir=$REPO_ROOT/build/connector-check/$case_name
    rm -rf "$dir"
    mkdir -p "$dir"
    cp -R "$template/." "$dir/"
    rm -f "$dir/.seamkit-template-complete"
    printf 'eula=true\n' > "$dir/eula.txt"
    # As compat-server.sh: a flat world with explicit layers (1.20.1 logs an ERROR without them), any free port.
    local flat_settings='{"layers":[{"block":"minecraft:bedrock","height":1},{"block":"minecraft:dirt","height":2},'
    flat_settings+='{"block":"minecraft:grass_block","height":1}],"biome":"minecraft:plains"}'
    printf '%s\n' \
        'online-mode=false' \
        'level-type=minecraft\:flat' \
        "generator-settings=$flat_settings" \
        'generate-structures=false' \
        'server-port=0' \
        'server-ip=127.0.0.1' \
        'enable-rcon=false' \
        'enable-query=false' \
        'view-distance=2' \
        'simulation-distance=2' > "$dir/server.properties"
    mkdir -p "$dir/config"
    printf 'versionCheck = false\n' > "$dir/config/fml.toml"
    rm -rf "$dir/mods"
    mkdir -p "$dir/mods"
    cp "$@" "$dir/mods/"
    echo "connector-check: $case_name: mods: $(cd "$dir/mods" && ls | tr '\n' ' ')"
    printf 'stop\n' > "$dir/stdin.txt"

    (cd "$dir" && exec "$java" -Xmx2G -Duser.language=en -Duser.country=US "@$args_path" nogui \
        < stdin.txt > console.log 2>&1) &
    local pid=$!
    live_pid=$pid
    local waited=0
    timed_out=false
    while kill -0 "$pid" 2> /dev/null; do
        if [ "$waited" -ge "$TIMEOUT" ]; then
            timed_out=true
            stop_server "$pid"
            break
        fi
        sleep 2
        waited=$((waited + 2))
    done
    wait "$pid"
    exit_code=$?
    live_pid=
    echo "connector-check: $case_name: server exited with $exit_code after about $waited s"
}

fail_case() {
    local case_name=$1 dir=$2
    local clause="${*:3}"
    echo "connector-check: $case_name FAILED: $clause"
    echo "connector-check: last 60 lines of $case_name/console.log:"
    tail -n 60 "$dir/console.log" 2> /dev/null || true
    failed=1
}

judge_control() {
    local dir=$1
    if [ "$timed_out" = true ]; then
        fail_case control "$dir" "the server did not stop within $TIMEOUT s"
    elif has_start_failed "$dir"; then
        fail_case control "$dir" "\"$START_FAILED\": the server failed at startup"
    elif ! connector_loaded "$dir"; then
        fail_case control "$dir" "logs/debug.log has no \"Found valid mod file ... with {connectormod} mods\" line:" \
            "Connector was not loaded"
    elif ! has_ready_line "$dir"; then
        fail_case control "$dir" "no \"Done (<n>s)! For help, type\" line: the server did not finish starting"
    elif [ "$exit_code" -ne 0 ]; then
        fail_case control "$dir" "the server exited with $exit_code, not 0"
    else
        echo "connector-check: control passed"
    fi
}

judge_kit() {
    local dir=$1
    if [ "$timed_out" = true ]; then
        fail_case kit "$dir" "the server did not stop within $TIMEOUT s"
    elif ! connector_loaded "$dir"; then
        fail_case kit "$dir" "logs/debug.log has no \"Found valid mod file ... with {connectormod} mods\" line:" \
            "Connector was not loaded"
    elif ! kit_jar_transformed "$dir"; then
        fail_case kit "$dir" "logs/debug.log has no \"Jar $(basename "$kit_jar") transformed in\" line:" \
            "Connector did not load the kit jar"
    elif has_done "$dir"; then
        fail_case kit "$dir" "the server finished starting (\"$DONE\"): the kit did not stop it"
    elif ! has_start_failed "$dir"; then
        fail_case kit "$dir" "no \"$START_FAILED\" line: the server did not fail at startup"
    elif ! has_text "$dir" "$REFUSAL"; then
        fail_case kit "$dir" "the refusal text is in neither the console log, the log nor a crash report"
    else
        echo "connector-check: kit passed"
    fi
}

failed=0
exit_code=0
timed_out=false

if [ "$mode" = judge ]; then
    exit_code=$judge_exit
    "judge_$judge_case" "$judge_dir"
    exit "$failed"
fi

run_server control "${mod_jars[@]}"
judge_control "$REPO_ROOT/build/connector-check/control"

run_server kit "${mod_jars[@]}" "$kit_jar"
judge_kit "$REPO_ROOT/build/connector-check/kit"

exit "$failed"
