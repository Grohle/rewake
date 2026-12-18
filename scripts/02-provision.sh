#!/usr/bin/env bash
# Rewake - step 2: first-boot provisioning over ADB (skip setup wizard, privacy, debloat).
#
#   ./02-provision.sh [--tz Europe/London] [--locale en-US] [--wifi "SSID" "password"]
#
set -euo pipefail
HERE=$(cd "$(dirname "$0")" && (pwd -W 2>/dev/null || pwd))   # pwd -W: Windows-style path on Git Bash
TZ_NAME=""; LOCALE=""; SSID=""; PASS=""
while [ $# -gt 0 ]; do
  case "$1" in
    --tz) TZ_NAME=$2; shift 2;;
    --locale) LOCALE=$2; shift 2;;
    --wifi) SSID=$2; PASS=$3; shift 3;;
    *) echo "unknown option $1"; exit 1;;
  esac
done
export MSYS_NO_PATHCONV=1   # Git Bash on Windows: don't mangle /system/... paths

adb wait-for-device
adb root >/dev/null; sleep 3; adb wait-for-device

echo "==> Skipping the setup wizard"
adb shell settings put global device_provisioned 1
adb shell settings put secure user_setup_complete 1
adb shell pm disable-user --user 0 org.lineageos.setupwizard >/dev/null || true

echo "==> Privacy and 'always-on clock' settings"
while read -r cmd; do adb shell "$cmd" >/dev/null || echo "   failed: $cmd"; done <<'EOF'
settings put global captive_portal_mode 0
settings put global captive_portal_detection_enabled 0
settings put global captive_portal_http_url http://127.0.0.1
settings put global captive_portal_https_url http://127.0.0.1
settings put global ntp_server pool.ntp.org
settings put global auto_time 1
settings put global network_recommendations_enabled 0
settings put global wifi_scan_always_enabled 0
settings put global ble_scan_always_enabled 0
settings put global assisted_gps_enabled 0
settings put secure location_mode 0
settings put global restricted_networking_mode 0
settings put global package_verifier_enable 0
settings put global upload_apk_enable 0
settings put secure send_action_app_error 0
settings put global dropbox_max_files 0
settings put system screen_off_timeout 2147483647
settings put global stay_on_while_plugged_in 7
settings put system screen_brightness_mode 0
settings put system accelerometer_rotation 1
settings put secure lockscreen.disabled 1
locksettings set-disabled true
EOF

if [ -n "$TZ_NAME" ]; then
  echo "==> Time zone $TZ_NAME"
  adb shell settings put global auto_time_zone 0
  adb shell service call alarm 3 s16 "$TZ_NAME" >/dev/null
  adb shell setprop persist.sys.timezone "$TZ_NAME"
fi
if [ -n "$LOCALE" ]; then
  echo "==> Locale $LOCALE (applied after reboot)"
  adb shell setprop persist.sys.locale "$LOCALE"
fi
if [ -n "$SSID" ]; then
  echo "==> Wi-Fi $SSID"
  adb shell cmd wifi connect-network "'$SSID'" wpa2 "'$PASS'"
fi

echo "==> Removing unneeded system apps (user 0; reversible)"
grep -v '^\s*#' "$HERE/debloat.txt" | grep -v '^\s*$' | while read -r pkg; do
  r=$(adb shell pm uninstall -k --user 0 "$pkg" 2>&1 || true)
  case "$r" in *Success*) echo "   removed $pkg";; *) :;; esac
done

echo "==> Done. Next: ./03-build-system-image.sh"
