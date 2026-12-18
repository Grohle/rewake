#!/usr/bin/env bash
# Rewake - step 3: build the Rewake system image ON THE DEVICE and flash it.
#
#   ./03-build-system-image.sh path/to/clean-gsi.img [--flash]
#
# Why on the device? It has e2fsck/resize2fs/secilc that understand Android's ext4 and
# SELinux, and Windows doesn't. Why over Wi-Fi? On this MediaTek tablet, a multi-GB
# `adb pull` kills adbd, so the result is streamed back with netcat over Wi-Fi.
# The device and this computer must be on the same Wi-Fi/LAN (first build only).
set -euo pipefail
HERE=$(cd "$(dirname "$0")" && (pwd -W 2>/dev/null || pwd))   # pwd -W: Windows-style path on Git Bash
SYS="$HERE/../system"
GSI=${1:?usage: $0 <clean-gsi.img> [--flash]}
FLASH=${2:-}
OUT="$HERE/../out"; mkdir -p "$OUT"
export MSYS_NO_PATHCONV=1   # Git Bash on Windows: do not rewrite /data/... device paths
PY=$(command -v python3 || command -v python)

# --- 1. Tailscale static arm64 binaries (official), with SHA-256 verification
TS_VER=$(curl -fsSL "https://pkgs.tailscale.com/stable/?mode=json" | "$PY" -c "import json,sys;print(json.load(sys.stdin)['TarballsVersion'])")
TGZ="tailscale_${TS_VER}_arm64.tgz"
if [ ! -f "$OUT/$TGZ" ]; then
  echo "==> Downloading Tailscale $TS_VER"
  curl -fsSL -o "$OUT/$TGZ" "https://pkgs.tailscale.com/stable/$TGZ"
fi
WANT=$(curl -fsSL "https://pkgs.tailscale.com/stable/$TGZ.sha256" | tr -d '[:space:]')
GOT=$("$PY" -c "import hashlib,sys;print(hashlib.sha256(open(sys.argv[1],'rb').read()).hexdigest())" "$OUT/$TGZ")
[ "$WANT" = "$GOT" ] || { echo "Tailscale SHA-256 mismatch!"; exit 1; }
"$PY" -c "import tarfile,sys; tarfile.open(sys.argv[1]).extractall(sys.argv[2], filter='data')" "$OUT/$TGZ" "$OUT"
TSD="$OUT/tailscale_${TS_VER}_arm64"

# --- 2. Push everything (pushing is fine; only big pulls are a problem)
adb root >/dev/null; sleep 3; adb wait-for-device
W=/data/local/tmp/rewake
adb shell "rm -rf $W; mkdir -p $W"
echo "==> Pushing the base GSI image (~2.5 GB)"
adb push "$GSI" $W/sys.img
for f in rewake-boot.sh rewake.rc hosts resolv.conf sepolicy.cil; do adb push "$SYS/$f" $W/$f >/dev/null; done
adb push "$TSD/tailscaled" $W/tailscaled >/dev/null
adb push "$TSD/tailscale" $W/tailscale >/dev/null
adb push "$HERE/device/build-image.sh" $W/build-image.sh >/dev/null

# --- 3. Build on the device
adb shell "sh $W/build-image.sh" | tee "$OUT/build.log"
WANT=$(awk '/sys.img/{print $1}' "$OUT/build.log" | tail -1)

# --- 4. Stream the image back over Wi-Fi
IP=$(adb shell "ip -4 addr show wlan0" | awk '/inet /{print $2}' | cut -d/ -f1)
[ -n "$IP" ] || { echo "Device has no Wi-Fi IP"; exit 1; }
echo "==> Receiving the image from $IP:9000"
adb shell "cd $W && (nohup toybox nc -l -p 9000 < sys.img >/dev/null 2>&1 &)"; sleep 1
"$PY" - "$IP" "$OUT/rewake-system.img" <<'PYEOF'
import socket, sys, hashlib
s = socket.create_connection((sys.argv[1], 9000)); n = 0
with open(sys.argv[2], 'wb') as f:
    while True:
        b = s.recv(1 << 22)
        if not b: break
        f.write(b); n += len(b)
print("received", n, "bytes")
PYEOF
GOT=$("$PY" -c "import hashlib,sys
h=hashlib.sha256()
with open(sys.argv[1],'rb') as f:
  for b in iter(lambda:f.read(1<<24),b''): h.update(b)
print(h.hexdigest())" "$OUT/rewake-system.img")
[ "$WANT" = "$GOT" ] || { echo "Image SHA-256 mismatch ($WANT vs $GOT)"; exit 1; }
echo "==> $OUT/rewake-system.img  sha256=$GOT"
adb shell "rm -rf $W"

# --- 5. Flash (optional)
if [ "$FLASH" = "--flash" ]; then
  echo "==> Flashing"
  adb reboot bootloader; sleep 12
  fastboot reboot fastboot; sleep 15
  fastboot flash system "$OUT/rewake-system.img"
  fastboot reboot
  echo "==> Done. After boot run ./04-setup-root-daemon.sh"
else
  echo "Flash it with:  adb reboot bootloader && fastboot reboot fastboot && fastboot flash system $OUT/rewake-system.img && fastboot reboot"
fi
