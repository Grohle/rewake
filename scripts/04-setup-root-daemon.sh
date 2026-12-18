#!/usr/bin/env bash
# Rewake - step 4: install the root daemon and join your tailnet.
#
#   ./04-setup-root-daemon.sh [hostname]      (default hostname: rewake)
#
set -euo pipefail
HERE=$(cd "$(dirname "$0")" && (pwd -W 2>/dev/null || pwd))   # pwd -W: Windows-style path on Git Bash
NAME=${1:-rewake}
export MSYS_NO_PATHCONV=1   # Git Bash on Windows: do not rewrite /data/... device paths

adb wait-for-device
until [ "$(adb shell getprop sys.boot_completed | tr -d '\r')" = "1" ]; do sleep 3; done
adb root >/dev/null; sleep 3; adb wait-for-device

adb shell "ls /system/bin/rewake-boot.sh >/dev/null" || { echo "The Rewake system image is not flashed (step 3)."; exit 1; }

echo "==> Installing /data/rewake/main.sh"
adb push "$HERE/../system/main.sh" /data/local/tmp/main.sh >/dev/null
adb shell "mkdir -p /data/rewake && chmod 700 /data/rewake && cp /data/local/tmp/main.sh /data/rewake/main.sh && chmod 700 /data/rewake/main.sh && rm /data/local/tmp/main.sh"
adb shell "stop rewake; start rewake"
sleep 8
adb shell "getprop init.svc.rewake; cat /data/rewake/status 2>/dev/null; tail -3 /data/rewake/log.txt"

echo "==> Joining your tailnet as '$NAME' (open the URL below and approve)"
adb shell "tailscale --socket=/data/tailscale/tailscaled.sock up --hostname=$NAME --accept-dns=false --timeout=120s" || true
adb shell "tailscale --socket=/data/tailscale/tailscaled.sock ip -4"
echo "==> Next: ./05-install-app.sh"
