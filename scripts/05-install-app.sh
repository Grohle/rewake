#!/usr/bin/env bash
# Rewake - step 5: install the Rewake app as the launcher, grant permissions, AOT-compile.
#
#   ./05-install-app.sh [path/to/rewake.apk]   (default: the Gradle release output)
#
set -euo pipefail
HERE=$(cd "$(dirname "$0")" && (pwd -W 2>/dev/null || pwd))   # pwd -W: Windows-style path on Git Bash
APK=${1:-"$HERE/../android/app/build/outputs/apk/release/app-release.apk"}
P=app.rewake
export MSYS_NO_PATHCONV=1   # Git Bash on Windows: do not rewrite /data/... device paths

[ -f "$APK" ] || { echo "APK not found: $APK (build it: cd android && ./gradlew :app:assembleRelease)"; exit 1; }
adb wait-for-device
adb install -r "$APK"

echo "==> Permissions"
for perm in POST_NOTIFICATIONS RECORD_AUDIO WRITE_SECURE_SETTINGS; do
  adb shell pm grant $P android.permission.$perm 2>/dev/null || true
done
adb shell appops set $P SYSTEM_ALERT_WINDOW allow
adb shell dumpsys deviceidle whitelist +$P >/dev/null

echo "==> Setting Rewake as the home app"
adb shell cmd package set-home-activity $P/.MainActivity
adb shell cmd role add-role-holder --user 0 android.app.role.HOME $P 0   # the HOME role (Android 10+)

echo "==> Ahead-of-time compiling (smooth 60 fps from the first run)"
adb shell cmd package compile -m speed -f $P

adb shell am force-stop $P
adb shell am start -n $P/.MainActivity >/dev/null
echo "==> Done. Web panel: http://<tailscale-name>:8080   MCP: http://<tailscale-name>:8080/mcp"
