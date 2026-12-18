#!/usr/bin/env bash
# Rewake - step 1: flash the LineageOS GSI.
# Requirements: bootloader ALREADY UNLOCKED, device in bootloader mode (adb reboot bootloader),
# platform-tools (adb/fastboot) in PATH.
#
#   ./01-flash-gsi.sh path/to/lineage-21.0-XXXXXXXX-UNOFFICIAL-arm64_bvN.img
#
set -euo pipefail
HERE=$(cd "$(dirname "$0")" && (pwd -W 2>/dev/null || pwd))   # pwd -W: Windows-style path on Git Bash
GSI=${1:?usage: $0 <gsi.img (uncompressed)>}
VBMETA="$HERE/../system/vbmeta-disabled.img"

[ -f "$GSI" ] || { echo "GSI image not found: $GSI"; exit 1; }
fastboot devices | grep -q . || { echo "No device in fastboot mode. Run: adb reboot bootloader"; exit 1; }
[ "$(fastboot getvar unlocked 2>&1 | awk '/unlocked:/{print $2}')" = "yes" ] || { echo "Bootloader is not unlocked."; exit 1; }

echo "==> Flashing vbmeta with verification disabled (both slots)"
for p in vbmeta_a vbmeta_b vbmeta_system_a vbmeta_system_b; do
  fastboot --disable-verity --disable-verification flash "$p" "$VBMETA"
done

echo "==> Boot when power is connected (no off-mode charging screen)"
fastboot oem off-mode-charge 0 || echo "   (not supported, skipping)"

echo "==> Rebooting to fastbootd (userspace fastboot)"
fastboot reboot fastboot
sleep 15
[ "$(fastboot getvar is-userspace 2>&1 | awk '/is-userspace:/{print $2}')" = "yes" ] || { echo "Not in fastbootd"; exit 1; }

echo "==> Freeing space in 'super': removing vendor product partition and stale OTA snapshots"
fastboot snapshot-update cancel || true
for p in product_a product_b product_a-cow product_b-cow system_a-cow vendor_a-cow vendor_b-cow; do
  fastboot delete-logical-partition "$p" 2>/dev/null || true
done

echo "==> Flashing the GSI to system (fastboot resizes the partition)"
fastboot flash system "$GSI"

echo "==> Rebooting. The first boot takes 2-5 minutes."
echo "    If it bootloops, wipe data from recovery (Factory data reset): unlocking normally already wipes it."
fastboot reboot
