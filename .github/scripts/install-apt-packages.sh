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
# Usage: install-apt-packages.sh   (CI only; needs sudo)
set -euo pipefail

# gawk too: .github/scripts/check-compat-log.sh needs GNU awk, and the runner's plain awk may be mawk.
readonly PACKAGES=(x11-xserver-utils libgl1-mesa-dri mesa-vulkan-drivers gawk)
readonly APT_OPTIONS=(-o Acquire::Retries=5 -o Acquire::http::Timeout=30 -o Acquire::https::Timeout=30)

start=$(date +%s)
sudo apt-get "${APT_OPTIONS[@]}" update
sudo DEBIAN_FRONTEND=noninteractive apt-get "${APT_OPTIONS[@]}" install -y "${PACKAGES[@]}"
echo "apt packages installed in $(( $(date +%s) - start )) s: ${PACKAGES[*]}"
