# How Rewake works

## 1. The system: a GSI plus three small additions

The tablet runs an unmodified **LineageOS 21 GSI** (Android 14, no Google apps). Rewake adds only:

| File | What it is |
|---|---|
| `/system/bin/tailscaled`, `/system/bin/tailscale` | Official static arm64 Tailscale binaries (SHA-256 checked at build time) |
| `/system/etc/init/rewake.rc` | An init service, `rewake`, started on `sys.boot_completed`, restarted if it dies |
| `/system/bin/rewake-boot.sh` | Starts `/data/rewake/main.sh` (so the daemon can be updated without reflashing) |
| `/system/etc/hosts`, `resolv.conf` | Telemetry and connectivity-check domains blocked; DNS 1.1.1.1 and 9.9.9.9 |
| SELinux CIL rule | `(allow init su (process (transition …)))` and `(allow su system_file (file (entrypoint)))`: lets `init` run the service as root in the `su` domain |

The image is built **on the device** by `scripts/device/build-image.sh`:

```
dd system.img → truncate +size → e2fsck -fy → resize2fs → e2fsck -E unshare_blocks
            → loop mount → copy files + chcon labels → append CIL → secilc validation → umount
```

The order matters: the filesystem must grow *before* `unshare_blocks`, which needs free space. The
result is streamed to the computer with `nc` over Wi-Fi and flashed from fastbootd.

## 2. The root daemon (`system/main.sh`)

A loop that wakes every 5 seconds and does:

- **Tailscale**:
  - `tailscaled --tun=userspace-networking --no-logs-no-support`, with `HOME` and `TS_LOGS_DIR` set;
    under `init` there is no `HOME`, and tailscaled panics without them;
  - restarted if it dies;
  - it writes the tablet's tailnet name and address to a file the app reads (QR codes in Settings).
- **Firewall**: `iptables` drops network ADB (port 5555) except on loopback; userspace Tailscale
  traffic arrives on `lo`.
- **Charge limit**: hysteresis of 3 points on MediaTek's `current_cmd`. The tablet keeps running from
  the charger while the battery rests.
- **Time zone**: `service call alarm 3 s16 <zone>`, the same call the Settings app makes.
- **RTC wake alarm**: writes the next alarm time to `/sys/class/rtc/rtc0/wakealarm`, so a tablet
  that was turned off powers on in time.
- **Double-tap to wake** on the Himax touch panel.
- **Watchdog**: starts the app again if it is not running.

The app talks to the daemon through a small `key=value` file it writes in its own data directory
(`root.conf`). There are no sockets, no `su` binary, and nothing that other apps could call.

## 3. The app

Kotlin and Jetpack Compose with no Material components: an iOS-like look built from
`BasicText`, `Canvas` and springs. Main pieces:

| Component | Role |
|---|---|
| `Store` | Single state (`AppState`) as a `StateFlow`, persisted to JSON. Every change goes through it |
| `AlarmScheduler` / `AlarmService` | `AlarmManager.setAlarmClock` for alarms, timers and reminders; a foreground service rings with a perceptual (dB) volume ramp and restores the volume afterwards |
| `DisplayController` | Brightness state machine: ACTIVE, IDLE (always-on display), SUNRISE (pre-alarm light) and post-alarm. Ramps use a perceptual log scale at ≤ 30 Hz |
| `RemoteServer` / `Api` / `Mcp` | HTTP server on :8080: web panel, REST API, MCP JSON-RPC. Tailnet, localhost and optional LAN only |
| `Refresher` | Open-Meteo weather, ICS calendars and Todoist sync, in the background |
| `Voice` / `Conversation` / `CommandParser` / `LocalLlm` / `Speech` | The voice assistant (see [voice.md](voice.md)) |
| `ui/` | Pages, clock faces (`ClockThemes.kt`), cards, context menus, split layout |

### Alarm reliability

- `setAlarmClock` alarms are exempt from Doze and shown in the status bar. The app also whitelists
  itself from battery optimisation.
- On boot, and whenever the state changes, all alarms are rescheduled. Alarms missed while the
  device was off are detected and fired.
- One-time alarms clear their date after ringing. Snooze is stored per alarm, so it survives a crash.
- The ringing screen is a separate activity shown over the lock screen. It stays bright, accepts the
  volume keys, and stops after *Stop ringing after* minutes.

### 60 fps on a Helio P22T

Measured with `dumpsys gfxinfo`: about 97 % of frames on time (UI thread p50 6.4 ms,
RenderThread 10.9 ms).

- Every pager page is a cached **offscreen layer**: swiping only moves textures.
- Values that animate every frame (the clock zoom, the background blur, the brightness) are read in
  `graphicsLayer` or draw lambdas, never in composition, so they don't recompose anything.
- The clock recomposes **once a minute**. Seconds, when shown, are an isolated composable.
- The app is compiled ahead of time (`cmd package compile -m speed`).
- The clock zoom is a *shared-element* morph driven by the pager offset. The home page does not slide;
  the clock group is scaled and translated so its digits (or face) land in the centre, while the
  widgets slide aside and fade.

### Clock faces

`ClockThemes.kt` draws every face with `Canvas`:
- shells with vertical gradients and a specular band;
- recessed dials with an inner shadow (16 faint offset strokes clipped to the shape);
- a tileable 96×96 noise bitmap in overlay blend mode for the matte plastic grain;
- radial shading for the donut tube.

Split-flap cards are two clipped halves; when the minute changes, the top flap rotates down
(`rotationX`) and the new bottom flap follows.

## 4. Data and privacy

- Everything lives in the app's private storage: `state.json`, the models and a small config file.
  There is no account and no cloud backup.
- **Outgoing traffic**:
  - Open-Meteo (weather);
  - your ICS calendar URLs and Todoist, only if configured;
  - model downloads, only when you press *Download*;
  - Tailscale's coordination server;
  - the cloud assistant, only if you configure one.
- `02-provision.sh` turns off captive-portal checks, Wi-Fi and Bluetooth scanning and similar phone-home features,
  and points network time to `pool.ntp.org`. The `hosts` file blocks common telemetry domains.
