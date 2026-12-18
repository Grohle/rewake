# Porting Rewake to another tablet

Rewake has two layers, and they port very differently:

1. **The app** (alarms, clock faces, widgets, voice, web panel, MCP) is a normal Android app. It
   runs on **any arm64 tablet with Android 10 or newer**, rooted or not. Install it with
   `scripts/05-install-app.sh` and you are done.
   Pages: *Install: app only* in the [README](../README.md#install-app-only-any-tablet-10-minutes).
2. **The full system** (Google-free GSI, Tailscale as a system service, root daemon with charge
   limit, boot on power, RTC wake, double-tap to wake) depends on the hardware. This guide explains
   how to check a tablet and what to adapt.

## 1. Is your tablet a good candidate?

Connect it with USB debugging on and run:

```bash
adb shell getprop ro.product.model                 # model
adb shell getprop ro.product.cpu.abi               # must be arm64-v8a
adb shell getprop ro.treble.enabled                # must be true (Project Treble)
adb shell getprop ro.build.version.release         # Android version of the vendor
adb shell getprop ro.boot.dynamic_partitions       # true = 'super' partition (fastbootd needed)
adb shell getprop ro.boot.slot_suffix              # _a/_b = A/B device; empty = A-only
adb shell getprop ro.vndk.version                  # VNDK level the GSI must support
adb shell getprop ro.hardware                      # mtXXXX = MediaTek, qcom = Qualcomm...
```

You need:
- **An unlockable bootloader.** Check the vendor's policy: on some brands it is just *OEM
  unlocking* plus `fastboot flashing unlock`; others need a vendor tool; some never allow it.
- **Treble support**, so a Generic System Image (GSI) can boot on the vendor's kernel and drivers.
- **arm64.** Rewake's native parts (llama-server, Vosk, sherpa-onnx) are arm64 only.
- **At least 3 GB of RAM** for the whole voice stack kept loaded. With 2 GB, set *Keep models loaded*
  to 5 minutes, or skip the local LLM.

Search the device's XDA forum and the [Treble compatibility list](https://github.com/phhusson/treble_experimentations/wiki)
for "GSI" reports. Someone who booted any GSI on your model will save you hours.

## 2. Pick the GSI

Rewake was built on **LineageOS 21 (Android 14), `arm64_bvN`** (AndyYan's builds, TrebleDroid based):
- `arm64`: 64-bit;
- `bv`: A/B-style system-as-root, which is also right for most A-only devices with dynamic partitions;
- `N`: **no Google apps**. Use `vanilla` builds; Rewake does not need Google Play services.

Choose the newest Android version your vendor partition can boot. Usually that is up to 3–4 versions
above the stock one; Android 14 GSIs boot fine on the Tab K10's Android 11 vendor.

## 3. Flashing: what changes from device to device

[`scripts/01-flash-gsi.sh`](../scripts/01-flash-gsi.sh) does four things. Adapt each one:

| Step | Tab K10 | On other devices |
|---|---|---|
| Disable verified boot | `fastboot flash vbmeta_a/_b` and `vbmeta_system_a/_b` with `system/vbmeta-disabled.img` (empty vbmeta, flags=2) | Some devices have only `vbmeta`; some also need `vbmeta_vendor`. Flash every `vbmeta*` the device has (`fastboot getvar all`) |
| Boot on power | `fastboot oem off-mode-charge 0` | Often unsupported. Alternatives: a vendor-specific `oem` command, or none. Without it, the RTC wake alarm still powers the device on at alarm time if it was turned off |
| Make space | `fastboot delete-logical-partition product_a…` in fastbootd | Only for dynamic partitions. If `fastboot flash system` fails with "not enough space", delete `product`/COW partitions the GSI does not need |
| Flash | `fastboot flash system gsi.img` (userspace fastboot) | A-only devices without dynamic partitions flash `system` from the bootloader instead |

If the GSI bootloops, do a factory reset from recovery (`fastboot -w` or the recovery menu), then try
another build (`bgN` vs `bvN`, an older Android version). If the touch screen or sensors are dead,
the vendor is too old or too custom for that GSI; look for device-specific fixes in TrebleDroid's
*Phh Treble settings*.

## 4. The system image (step 3) is generic

[`scripts/03-build-system-image.sh`](../scripts/03-build-system-image.sh) and
[`scripts/device/build-image.sh`](../scripts/device/build-image.sh) work on any ext4 GSI:
1. Copy the GSI to the device.
2. Remove ext4 `shared_blocks` and grow the filesystem.
3. Add the Tailscale binaries, `rewake-boot.sh`, the `rewake.rc` init service, `hosts` and `resolv.conf`.
4. Append one SELinux rule, validated with `secilc`.
5. Stream the image back and flash it from fastbootd.

Things to check on another device:
- **`adb pull` of big files**: MediaTek's `adbd` dies on multi-GB pulls, hence the `nc`-over-Wi-Fi
  stream. If your device pulls large files fine, you can replace that part with `adb pull`.
- **SELinux policy**: the rule lets `init` start the service in the `su` domain (present in
  userdebug GSIs). The build validates the merged policy, so a mismatch fails before flashing.
- **Why not `adb remount`?** On this GSI, overlayfs changes did not survive reboots. Building the
  image offline is reliable everywhere.

## 5. The root daemon: device-specific parts

[`system/main.sh`](../system/main.sh) is a plain shell script in `/data/rewake/`. You can edit it and
restart the service (`adb shell 'stop rewake; start rewake'`) without reflashing. These parts depend
on the hardware:

### Charge limit

The Tab K10 (MediaTek) uses `/proc/mtk_battery_cmd/current_cmd`. Writing `0 1` stops charging
while the tablet keeps running from the charger; `0 0` resumes it.

> **Never `cat` MediaTek's `StopCharging_Test` / `StartCharging_Test` nodes**: reading them *acts*
> and can leave the battery not charging.

Common alternatives:

| Platform | Node | Values |
|---|---|---|
| Many Qualcomm | `/sys/class/power_supply/battery/input_suspend` | `1` = stop, `0` = charge |
| Qualcomm (newer) | `/sys/class/power_supply/battery/charge_control_limit` | level index |
| Generic kernels 5.x | `/sys/class/power_supply/battery/charge_control_end_threshold` | percentage |
| Some MediaTek | `/sys/devices/platform/charger/bypass_charger` or `/proc/mtk_battery_cmd/current_cmd` | – |

Find yours with `adb shell 'ls /sys/class/power_supply/*/'`, then watch
`adb shell dumpsys battery` while you write a value **once**. Adapt the `--- Charge limit` block.
If nothing works, set the limit to *Full* in the app: the rest of Rewake is unaffected.

### Double-tap to wake

The Tab K10's Himax panel exposes an `SMWP` node. Look for `gesture`, `wakeup` or `dt2w`
under `/sys/devices/platform/` or `/proc/touchpanel/`. TrebleDroid's settings app can also enable it on
many panels.

### RTC wake (power on at alarm time)

`/sys/class/rtc/rtc0/wakealarm` is standard. Whether the device actually powers on from *off*
depends on the bootloader. Test it: set an alarm, power off, wait.

### Time zone, Tailscale, firewall and watchdog

These are generic and should work unchanged.

## 6. The app on other screens

- Layouts adapt to landscape and portrait and to any size from about 7" up. The clock faces scale to
  whatever space they get.
- **Split layout** (*Settings → Home screen*) assumes a bar at 2/3 of the width; calibrate its position
  and width with the on-screen guide.
- **Always-on display**: the minimum brightness depends on the panel. *Idle brightness* can go all the way down to 0 %
  (the backlight's lowest step). Some panels turn black below a certain level; raise it until the time is visible.
- **Microphone**: the soft-speech (whisper) threshold is tuned for the Tab K10. If yours is more
  or less sensitive, turn *Whisper* off or open an issue with your device.

## 7. Report your device

If Rewake runs on your tablet, open an issue or a pull request. Include the model, the GSI you used,
what worked (charge limit, boot on power, double-tap) and any changes to the scripts. A list of
tested devices makes the next person's life much easier.
