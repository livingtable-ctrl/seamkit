#!/usr/bin/env bash
# Installs the apt packages that headlesshq/mc-runtime-test installs before it starts the game (action.yml at
# dfc8a2a, step "Run game with xvfb": x11-xserver-utils libgl1-mesa-dri mesa-vulkan-drivers), so the action's own
# install finds them present and has nothing to download. It also installs gawk, which check-compat-log.sh and
# compat-server.sh need (the runner's plain awk may be mawk).
#
# Why: the action runs a plain `apt-get install`. In run 47275794177 a slow mirror (57 kB/s, two 100-160 s stalls on
# mesa-vulkan-drivers) stretched it to 9 min 52 s before apt fell back to archive.ubuntu.com. Here every connection
# times out after 30 s and each download is retried up to 5 times, and the workflow step has its own time limit, so a
# slow mirror fails fast or falls back instead of hanging. The package lists are refreshed first: a stale list once
# asked for a build the mirrors had removed (HTTP 404, exit code 100, run 47274831516).
#
# The refresh is checked before anything is installed. In run 48714332586 (attempt 1) one runner's `apt-get update`
# fetched only packages.microsoft.com: its Ubuntu sources (on a healthy runner, `file:/etc/apt/apt-mirrors.txt
# Mirrorlist` and then azure.archive.ubuntu.com) were missing, so the install stopped at a bare "has no installation
# candidate" with exit code 100. So the refresh must succeed within UPDATE_TIME_LIMIT seconds, `apt-cache policy` must
# then show an index whose origin is Ubuntu, and every package must have a candidate. If not, the script waits and
# refreshes once more (unless RETRY_DEADLINE seconds have gone, so that the step's 6-minute limit is not hit first),
# then prints what apt sources it saw and stops with one ::error:: line, its last, that names the cause.
#
# Usage: install-apt-packages.sh [--plant <fault>]   (CI only; needs sudo)
#   --plant <fault>  Runs one planted fault of the check and installs nothing. The check must stop it with exit
#                    code 1 and a last line naming the cause, printed without ::error:: so that a caught fault does
#                    not mark the run. Every fault but missing-candidate runs apt "isolated": with its package lists
#                    in a temporary directory, its cache in memory and its own source list, so the runner's own
#                    sources, lists and cache are not touched. The faults:
#     no-ubuntu-archive  isolated, with only the source files that name packages.microsoft.com, as on that runner.
#                        Cause: "fetched no Ubuntu archive index (indexes only from:
#                        https://packages.microsoft.com/...)".
#     update-failure     isolated, with no sources, and an APT::Update::Pre-Invoke hook that fails, which makes
#                        `apt-get update` exit 100. Cause: "apt-get update failed with exit code 100".
#     update-timeout     isolated, with no sources, a hook that sleeps 30 s, a 5 s limit for each refresh and no
#                        time for a second try. Cause: "apt-get update did not finish within 5 s (try 1 of 2, ...)".
#     apt-cache-failure  isolated, with no sources for `apt-get update`, and a malformed source list for apt-cache
#                        only. Cause: "apt-cache policy failed with exit code 100".
#     missing-candidate  the real refresh, then also asks for PLANTED_PACKAGE, which no archive has.
#                        Cause: "no install candidate for seamkit-no-such-package".
set -euo pipefail

readonly ME=install-apt-packages.sh
readonly FAULTS='no-ubuntu-archive update-failure update-timeout apt-cache-failure missing-candidate'
# gawk too: .github/scripts/check-compat-log.sh needs GNU awk, and the runner's plain awk may be mawk.
PACKAGES=(x11-xserver-utils libgl1-mesa-dri mesa-vulkan-drivers gawk)
APT_OPTIONS=(-o Acquire::Retries=5 -o Acquire::http::Timeout=30 -o Acquire::https::Timeout=30)
UPDATE_TIME_LIMIT=150
RETRY_DEADLINE=120
readonly RETRY_DELAY_SECONDS=20
readonly TRIES=2
readonly PLANTED_PACKAGE=seamkit-no-such-package

usage() {
  echo "usage: $ME [--plant <fault>], fault one of: $FAULTS" >&2
  exit 2
}

# Prints the names in directory $1 on one line, or "none".
list_dir() {
  local names
  names=$(ls -A "$1" 2>/dev/null | tr '\n' ' ')
  echo "${names:-none}"
}

# Prints "present" or "absent" for file $1.
presence() {
  if [[ -e $1 ]]; then echo present; else echo absent; fi
}

# Points apt at a temporary directory with an empty source list and no source files (see "isolated" above).
isolate_apt() {
  plant_dir=$(mktemp -d)
  trap 'sudo rm -rf -- "$plant_dir"' EXIT
  # apt downloads as the _apt user, which must be able to reach the lists directory.
  chmod 755 "$plant_dir"
  sources_list=$plant_dir/sources.list
  sources_dir=$plant_dir/sources.list.d
  mkdir -p "$sources_dir" "$plant_dir/lists/partial"
  : > "$sources_list"
  # Empty cache paths: apt builds its cache in memory, so /var/cache/apt is not rewritten either.
  APT_OPTIONS+=(-o "Dir::Etc::sourcelist=$sources_list" -o "Dir::Etc::sourceparts=$sources_dir"
    -o "Dir::State::Lists=$plant_dir/lists" -o Dir::Cache::pkgcache= -o Dir::Cache::srcpkgcache=)
}

plant=''
if (( $# == 2 )) && [[ $1 == --plant ]]; then
  case $2 in
    no-ubuntu-archive | update-failure | update-timeout | apt-cache-failure | missing-candidate) plant=$2 ;;
    *) usage ;;
  esac
elif (( $# != 0 )); then
  usage
fi

error_prefix='::error::'
sources_list=/etc/apt/sources.list
sources_dir=/etc/apt/sources.list.d
apt_cache_extra=()
[[ -z $plant ]] || error_prefix=''
case $plant in
  no-ubuntu-archive)
    isolate_apt
    shopt -s nullglob
    for source_file in /etc/apt/sources.list.d/*.list /etc/apt/sources.list.d/*.sources; do
      if grep -q 'packages\.microsoft\.com' "$source_file"; then
        cp "$source_file" "$sources_dir/"
      fi
    done
    shopt -u nullglob
    if [[ $(list_dir "$sources_dir") == none ]]; then
      echo "$ME: planted fault not set up: no file in /etc/apt/sources.list.d names packages.microsoft.com." >&2
      exit 2
    fi
    # Two refreshes of packages.microsoft.com only: a shorter limit keeps the CI step within its own.
    UPDATE_TIME_LIMIT=60
    ;;
  update-failure)
    isolate_apt
    APT_OPTIONS+=(-o 'APT::Update::Pre-Invoke::=false')
    ;;
  update-timeout)
    isolate_apt
    APT_OPTIONS+=(-o 'APT::Update::Pre-Invoke::=sleep 30')
    UPDATE_TIME_LIMIT=5
    RETRY_DEADLINE=1
    ;;
  apt-cache-failure)
    isolate_apt
    echo 'not a source line' > "$plant_dir/malformed.list"
    apt_cache_extra=(-o "Dir::Etc::sourcelist=$plant_dir/malformed.list")
    ;;
  missing-candidate) PACKAGES+=("$PLANTED_PACKAGE") ;;
esac
readonly PACKAGES APT_OPTIONS UPDATE_TIME_LIMIT RETRY_DEADLINE
readonly APT_CACHE_OPTIONS=("${APT_OPTIONS[@]}" "${apt_cache_extra[@]}")
if [[ -n $plant ]]; then
  echo "$ME: planted fault $plant: apt sources: $(list_dir "$sources_dir"); apt-cache options: ${APT_CACHE_OPTIONS[*]}"
fi

# Sets `cause` and `advice` to what is wrong with the last refresh, or leaves `cause` empty when nothing is.
# $1: the exit code of `apt-get update`; $2: how many seconds it ran.
check_refresh() {
  local policy policy_status=0 line ubuntu_indexed=false candidate candidate_status package
  local -a uris=() missing=()
  cause=''
  advice=''
  # Timed by the clock, not by `timeout`'s exit code: that is 124 after its stop signal and 137 after its kill in
  # GNU coreutils, but the runner's `timeout` and `sudo` may be other implementations.
  if [[ $1 != 0 ]] && (( $2 >= UPDATE_TIME_LIMIT )); then
    cause="apt-get update did not finish within $UPDATE_TIME_LIMIT s"
    advice="a mirror is too slow; re-run the job"
    return
  elif [[ $1 != 0 ]]; then
    cause="apt-get update failed with exit code $1"
    advice="see apt's messages above; re-run the job if a mirror was down"
    return
  fi
  policy=$(LC_ALL=C apt-cache "${APT_CACHE_OPTIONS[@]}" policy) || policy_status=$?
  if (( policy_status != 0 )); then
    cause="apt-cache policy failed with exit code $policy_status"
    advice="see apt's messages above"
    return
  fi
  while IFS= read -r line; do
    # " 500 http://azure.archive.ubuntu.com/ubuntu resolute-updates/main amd64v3 Packages" (or "1001 ..."); skips
    # dpkg's status file.
    if [[ $line =~ ^[[:space:]]*-?[0-9]+[[:space:]]+([^/[:space:]][^[:space:]]*)[[:space:]] ]]; then
      [[ " ${uris[*]-} " == *" ${BASH_REMATCH[1]} "* ]] || uris+=("${BASH_REMATCH[1]}")
    # "     release v=26.04,o=Ubuntu,a=resolute-updates,n=resolute,l=Ubuntu,c=main,b=amd64v3"
    elif [[ $line =~ ^[[:space:]]+release[[:space:]](.*,)?o=Ubuntu(,|$) ]]; then
      ubuntu_indexed=true
    fi
  done <<< "$policy"
  if ! $ubuntu_indexed; then
    cause="apt-get update fetched no Ubuntu archive index (indexes only from: ${uris[*]-none})"
    advice="this runner's Ubuntu package sources are missing or unreachable; re-run the job"
    return
  fi
  for package in "${PACKAGES[@]}"; do
    candidate_status=0
    candidate=$(LC_ALL=C apt-cache "${APT_CACHE_OPTIONS[@]}" policy "$package" | sed -n 's/^ *Candidate: //p') \
      || candidate_status=$?
    if (( candidate_status != 0 )); then
      missing+=("$package (apt-cache exit code $candidate_status)")
    elif [[ -z $candidate || $candidate == '(none)' ]]; then
      missing+=("$package")
    fi
  done
  if (( ${#missing[@]} > 0 )); then
    cause="no install candidate for ${missing[*]}, although the Ubuntu archive is indexed"
    advice="check the package names for this Ubuntu release"
  fi
}

start=$(date +%s)
for (( try = 1; ; try++ )); do
  update_status=0
  update_start=$(date +%s)
  sudo timeout --kill-after=10 "$UPDATE_TIME_LIMIT" apt-get "${APT_OPTIONS[@]}" update || update_status=$?
  check_refresh "$update_status" $(( $(date +%s) - update_start ))
  [[ -n $cause ]] || break
  elapsed=$(( $(date +%s) - start ))
  if (( try == TRIES || elapsed >= RETRY_DEADLINE )); then
    echo "$ME: apt sources: $sources_list $(presence "$sources_list"); $sources_dir: $(list_dir "$sources_dir");" \
      "mirror list /etc/apt/apt-mirrors.txt $(presence /etc/apt/apt-mirrors.txt)"
    echo "${error_prefix}$ME: $cause (try $try of $TRIES, $elapsed s); $advice."
    exit 1
  fi
  echo "$ME: $cause; refreshing again in $RETRY_DELAY_SECONDS s."
  sleep "$RETRY_DELAY_SECONDS"
done
if [[ -n $plant ]]; then
  echo "$ME: planted fault $plant NOT caught: the check passed."
  exit 0
fi
sudo DEBIAN_FRONTEND=noninteractive apt-get "${APT_OPTIONS[@]}" install -y "${PACKAGES[@]}"
echo "apt packages installed in $(( $(date +%s) - start )) s: ${PACKAGES[*]}"
