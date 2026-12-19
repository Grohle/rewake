<p align="center">
  <img src="docs/media/readme/hero.jpg" width="880" alt="Rewake: the word in orange behind a wooden Donut case holding a Lenovo Tab K10 in the split layout, with the Donut clock face, calendar, reminders and weather">
</p>

<p align="center">
  <b>Turn an old Android tablet into a beautiful, private smart alarm clock: iOS-style, no Google, no telemetry, with an offline voice assistant and remote control over Tailscale.</b>
</p>

<p align="center">
  <a href="https://github.com/Grohle/rewake/releases/latest"><img src="https://img.shields.io/github/v/release/Grohle/rewake?color=FF5F0F&label=release" alt="Latest release"></a>
  <a href="LICENSE"><img src="https://img.shields.io/badge/license-MIT-231912" alt="MIT licence"></a>
  <img src="https://img.shields.io/badge/Android-10%2B%20%C2%B7%20arm64-B98A5E" alt="Android 10+, arm64">
  <img src="https://img.shields.io/badge/tested%20on-Lenovo%20Tab%20K10-231912" alt="Tested on Lenovo Tab K10">
  <img src="https://img.shields.io/badge/voice-100%25%20offline-B98A5E" alt="Offline voice">
  <img src="https://img.shields.io/badge/languages-English%20%C2%B7%20Espa%C3%B1ol-76685B" alt="English and Spanish">
  <img src="https://img.shields.io/badge/built%20with-AI%20agents-76685B" alt="Built with AI agents">
</p>

<p align="center">
  <a href="https://buymeacoffee.com/grohle"><img src="docs/media/readme/donate.svg" height="52" alt="Buy me a coffee"></a>
</p>

---

Rewake is a launcher app and an optional minimal system image that turn a spare Android tablet into
a bedside alarm clock you actually want to look at. It shows the time big and beautiful. It wakes
you gently with a sunrise light and a slow volume ramp, keeps your calendar, reminders and weather
at a glance, and understands voice commands without sending a single word to the cloud. You can
manage it from your phone or any computer in the world through your own Tailscale network.

- **A real alarm clock**:
  - alarms that survive reboots, crashes and power cuts;
  - a sunrise light before the alarm and a gradual volume ramp you can tune (15 s to 10 min);
  - snooze per alarm, one-time alarms on a date, timers and a stopwatch.
- **Looks like it belongs on a nightstand**:
  - iOS-inspired design at 60 fps;
  - six clock faces, including mid-century flip, cream and donut clocks drawn in code;
  - an always-on display at minimum brightness that turns red at night;
  - a swipe that zooms the clock to full screen.
- **Your day at a glance**: Calendar (Google Calendar, iCloud or any ICS link), reminders with
  Todoist two-way sync, weather for several cities, and configurable home widgets.
- **Voice, offline**:
  - tap and speak in Spanish or English;
  - a Gemini-style overlay with live cards (alarm, timer, reminder, event, weather), confirmations, undo and follow-up questions;
  - spoken answers that whisper at night;
  - everything runs on the tablet (Vosk, a small Qwen3 model through llama.cpp, Piper voices); an optional cloud assistant (Gemini or OpenAI-compatible) plugs in through MCP.
- **Private by design**:
  - no Google services, no accounts, no analytics;
  - the web panel, Android remote and API only answer on your tailnet.
- **Made for a case**: a split layout for 3D-printed cases with a divider bar puts the clock on one side and the widgets and dock on the other.

> **A project directed by [Grohle](https://github.com/Grohle) and built mostly by AI agents.**
> Grohle set the goals, the design and the quality bar, and tested every build on the real
> tablet. The reverse engineering, the Kotlin code, the scripts and this documentation were
> written by AI coding agents (Claude) under that direction. All screenshots were taken on a real
> Lenovo Tab K10 running Rewake.

<p align="center">
  <img src="docs/media/readme/f_01_home.jpg" width="400" alt="Home screen">
  <img src="docs/media/readme/f_09_assistant.jpg" width="400" alt="Voice assistant with cards">
  <img src="docs/media/readme/f_04_calendar.jpg" width="400" alt="Calendar">
  <img src="docs/media/readme/f_13_aod.jpg" width="400" alt="Always-on display">
</p>

## Contents

- [What it does](#what-it-does)
- [Two ways to install](#two-ways-to-install)
- [Install: app only (any tablet, 10 minutes)](#install-app-only-any-tablet-10-minutes)
- [Install: the full Rewake system (step by step)](#install-the-full-rewake-system-step-by-step)
- [Using Rewake](#using-rewake)
- [Voice assistant](#voice-assistant)
- [Remote control: web panel, phone app, CLI and MCP](#remote-control-web-panel-phone-app-cli-and-mcp)
- [Building from source](#building-from-source)
- [How it works](#how-it-works)
- [Known issues](#known-issues)
- [Troubleshooting](#troubleshooting)
- [Changelog](CHANGELOG.md)
- [Support the project](#support-the-project)
- [Licence](#licence)
- [Acknowledgments](#acknowledgments)

## What it does

### Home screen and clock faces

The home screen is a big clock plus the widgets you choose: Calendar, Reminders, Weather, Up next and Events.
Arrange them in rows that share the width, or pick a preset in **Settings → Home screen**.
**Swipe right** and the clock zooms in until it is the only thing on the screen; swipe left and
the information comes back. The app can open on Home, on the clock, or on whichever you left last.

<p align="center"><img src="docs/media/clock_morph.gif" width="640" alt="Swipe to zoom the clock"></p>

Six faces, each with its own main and background colour. Mid-century textures (glossy plastic with grain,
recessed dials, split-flap cards that really flip when the minute changes) are drawn in code, so
they are sharp at any size and cost nothing:

<p align="center"><img src="docs/media/themes.png" width="820" alt="Modern, Flip, Flip black, Flip cards, Cream and Donut faces"></p>

### Alarms that do not fail

- Scheduled with `AlarmManager.setAlarmClock`, the most reliable alarm API on Android. Missed
  alarms are detected and fired after a reboot.
- With the full system, an RTC wake alarm and "boot on charger" settings power the tablet on by
  itself even if it was switched off.
- **Sunrise light**: the screen slowly brightens from black to a warm glow before the alarm.
- **Gradual volume**: the volume rises evenly in decibels, from almost silent to the chosen
  level. You choose how long: off, 15 s, 30 s or 1, 2, 5 or 10 minutes, with a preview button.
- Snooze length per alarm, one-time alarms on a given day, repeat days, built-in synthesized
  sounds or your own, and a ringing screen you can also stop with the volume buttons.
- Long-press any alarm, reminder or event to edit it, move it (reorder, shift by minutes, move to
  another day), duplicate it or delete it.

<p align="center">
  <img src="docs/media/readme/f_03_alarms.jpg" width="400" alt="Alarms">
  <img src="docs/media/readme/f_11_context_menu.jpg" width="400" alt="Long-press menu">
</p>

### Calendar, reminders, timers and weather

- **Calendar page** with a month grid and a day panel. Events come from any ICS address (Google
  Calendar's secret iCal address, iCloud, Nextcloud...) plus local events you add on the clock.
- **Reminders** with a time, an optional chime (volume and gradual), and an optional repeat
  every N minutes until you mark them done. They show as a card on screen. **Todoist** syncs
  both ways.
- **Timers** (several at once) and a **stopwatch** with laps, also by voice.
- **Weather** for several cities from Open-Meteo (no key, no account), hourly and 7-day.

<p align="center">
  <img src="docs/media/readme/f_06_reminders.jpg" width="400" alt="Agenda and reminders">
  <img src="docs/media/readme/f_07_weather.jpg" width="400" alt="Weather">
</p>

### Display and battery

- **Tap to wake** with a smooth brightness ramp up to the automatic level.
- **Always-on display** at the lowest brightness the panel allows (it can go below 1 %). It always
  sits on black, moves slowly to avoid burn-in and turns red at night.
- **Night mode** caps the brightness during the hours you set.
- **Charge limit** (full system on supported tablets): 50, 60, 70, 80, 90 % or full. The tablet
  stays plugged in forever and runs from the charger without wearing the battery.

### Made for the Donut

<p align="center">
  <img src="docs/media/readme/donut_frontal.jpg" width="820" alt="The Donut case from the front: a wooden bar divides the screen into the clock and the widgets">
</p>

Rewake has one layout drawn for a particular object: **Donut**, a wood-PLA bedside case for the Tab K10,
printed in one piece, with butane-orange feet. A 7 mm bar in its frame crosses the screen at two thirds of
its width (pixels 1250 to 1310), and Rewake draws each side right up to the wood. Turn it on in
**Settings → Home screen → Layout → Split**.

- **Clock pane (2/3)**: the time in your clock face, the date and the next alarm. The ringing screen,
  the sunrise light, reminder cards and the assistant appear only here.
- **Side pane (1/3)**: your widgets stacked, plus a dock with the assistant, Alarms, Calendar, Timers and
  Settings. Pages open in the clock pane, with a "‹ Clock" button to go back.
- **Clock only**: swipe right on either pane. The big pane keeps just the time; the small one shows the
  date in the style of your clock face (flip cards, a little cream clock, a little donut, or iOS-style text).
- **Always-on display**: the time in the big pane and the date in the small one, both on black, red at night,
  each walking slowly to prevent burn-in.
- **Calibration**: bar position (±80 px) and width, with an on-screen guide (red = must be under the bar).

<p align="center">
  <img src="docs/media/readme/donut_noche.jpg" width="820" alt="The Donut at night: only the time and the date glow red, everything else is dark">
</p>

<p align="center">
  <img src="docs/media/readme/f_split_donut.jpg" width="400" alt="Split layout with the donut clock face">
  <img src="docs/media/readme/f_split_clock_date.jpg" width="400" alt="Clock only: time in the big pane, date in the small one">
  <img src="docs/media/readme/f_split_aod_night.jpg" width="400" alt="Always-on display at night in the split layout">
  <img src="docs/media/readme/f_split_mockup.jpg" width="400" alt="Split layout with flip cards">
</p>

<p align="center">
  <img src="docs/media/readme/donut_despiece.jpg" width="820" alt="The Donut taken apart: the tablet slides out of the open side, the three buttons above, the four ball feet below">
</p>

<p align="center">
  The case, more renders and an interactive simulator of this layout: <a href="https://bertomiranda.net/donut/"><b>bertomiranda.net/donut</b></a>
</p>

### More screenshots

<p align="center">
  <img src="docs/media/readme/f_02_clock.jpg" width="400" alt="Clock only">
  <img src="docs/media/readme/f_05_timers.jpg" width="400" alt="Timers and stopwatch">
  <img src="docs/media/readme/f_08_settings.jpg" width="260" alt="Settings: battery, clock style, home screen">
  <img src="docs/media/readme/f_15_split_aod.jpg" width="400" alt="Split layout at rest: always-on display in the clock pane only">
</p>

## Two ways to install

| | **App only** | **Full Rewake system** |
|---|---|---|
| Works on | Any arm64 tablet with Android 10 or newer | Tablets with an **unlockable bootloader** and Project Treble (tested: Lenovo Tab K10) |
| Root, unlocking | No | Bootloader unlocked; LineageOS GSI (no Google) |
| Time | 10 minutes | 1–2 hours the first time |
| Clock, alarms, widgets, voice, themes, web panel | ✓ | ✓ |
| No Google services or telemetry at all | Depends on the tablet's ROM | ✓ |
| Remote control from anywhere | With the Tailscale app | ✓ built in (Tailscale runs as a system service) |
| Charge limit, boot on power, double-tap to wake | — | ✓ (device-specific, see [porting](docs/porting.md)) |
| Survives power cuts and boots straight into the clock | Partly | ✓ |

## Install: app only (any tablet, 10 minutes)

You need a computer with [`adb`](https://developer.android.com/tools/releases/platform-tools)
and USB debugging enabled on the tablet (Settings → About → tap "Build number" 7 times →
Developer options → USB debugging).

1. Download `rewake-1.0.3.apk` from the [latest release](https://github.com/Grohle/rewake/releases/latest).
2. Connect the tablet and run, from this repository:
   ```bash
   ./scripts/05-install-app.sh path/to/rewake-1.0.3.apk
   ```
   This installs the app, grants the permissions (microphone, notifications, display over other
   apps), whitelists it from battery optimisation, makes it the **home app** and compiles it ahead of
   time for a smooth 60 fps.
   Without a computer, install the APK by hand, open it, accept the permissions and choose Rewake as the
   home app (Android asks the first time you press Home).
3. On the tablet, open **Settings** (the last page) and:
   - add your city in *Weather locations*;
   - pick a clock face;
   - download the voice models in *Voice & AI* (about 40 MB for speech recognition, 64 MB for the voice, 382 MB for the
     optional local language model, all over Wi-Fi, once).
4. Optional: install the official Tailscale app and sign in, so the web panel and the phone app work
   from anywhere.

## Install: the full Rewake system (step by step)

This is what runs on the reference tablet: a **Lenovo Tab K10 (TB-X6C6X, MediaTek Helio P22T,
3 GB RAM)** with **LineageOS 21 GSI (Android 14)** and nothing else. The scripts are written
for that tablet; [docs/porting.md](docs/porting.md) explains what to check and change for yours.

> ⚠️ **Unlocking the bootloader wipes the tablet**, and flashing system images can brick it if you
> use the wrong files. Read every step first. Everything below assumes the **bootloader is already
> unlocked** (on the Tab K10: enable *OEM unlocking*, `adb reboot bootloader`, then
> `fastboot flashing unlock` and confirm with the volume keys).

### What you need

- The tablet, a USB cable, and Wi-Fi for the tablet and the computer on the same network (step 3 only).
- A computer with `adb` and `fastboot` (Platform Tools) and a bash shell. Linux, macOS and Windows
  with Git Bash all work; the scripts handle Windows paths.
- A **GSI**: the LineageOS 21 `arm64_bvN` image (unofficial builds by AndyYan, *vanilla* = no Google apps),
  uncompressed (`.img`).
- A [Tailscale](https://tailscale.com) account (free).

### Step 1. Flash the GSI

```bash
adb reboot bootloader
./scripts/01-flash-gsi.sh path/to/lineage-21.0-XXXXXXXX-UNOFFICIAL-arm64_bvN.img
```

The script:
1. Flashes a `vbmeta` with verification disabled on both slots.
2. Makes the tablet boot as soon as power is connected (`oem off-mode-charge 0`).
3. Reboots into userspace fastboot and frees space in the `super` partition.
4. Flashes the GSI.

The first boot takes 2–5 minutes.

### Step 2. Provision (no setup wizard, privacy settings, debloat)

```bash
./scripts/02-provision.sh --tz Europe/London --locale en-GB --wifi "MyWiFi" "password"
```

The script skips the setup wizard and turns off captive-portal checks, scanning and other phone-home
settings. It disables the lock screen, keeps the screen on while charging and removes the apps
listed in `scripts/debloat.txt`.

### Step 3. Build and flash the Rewake system image

```bash
./scripts/03-build-system-image.sh path/to/the-same-gsi.img --flash
```

The script modifies the GSI to add:
- the official static **Tailscale** binaries (checksum-verified);
- an **init service** that starts Rewake's root daemon at boot;
- a privacy `hosts` file and DNS settings;
- the SELinux rule the service needs.

The work happens **on the tablet itself**: it has the right ext4 and SELinux tools. The result is
streamed back over Wi-Fi, because a multi-GB `adb pull` kills `adbd` on this tablet. Then it is
flashed from userspace fastboot. Nothing is modified at runtime, so it survives reboots.

### Step 4. Root daemon and Tailscale

```bash
./scripts/04-setup-root-daemon.sh rewake
```

This installs `/data/rewake/main.sh` and joins your tailnet with the hostname `rewake`: open the
printed URL and approve the device. The daemon runs as root and handles:
- Tailscale in userspace mode, with logs disabled;
- a firewall that keeps network ADB local;
- the charge limit, the system time zone and the RTC wake alarm;
- double-tap to wake;
- a watchdog that restarts the app.

### Step 5. Install the app

```bash
cd android && ./gradlew :app:assembleRelease && cd ..     # or use the APK from the releases page
./scripts/05-install-app.sh
```

Done. The tablet now boots straight into Rewake. Open `http://rewake:8080` from any device on your
tailnet to manage it.

## Using Rewake

| Gesture | Where | What it does |
|---|---|---|
| Swipe left / right | Anywhere | Next / previous page. The pages are Home, Alarms, Calendar, Timers, Reminders, Weather and Settings; you can hide and reorder them |
| Swipe right | Home | Clock only (zoom). Swipe left to bring the widgets back |
| Tap | Home clock / widget | Opens Alarms / that widget's page |
| Long-press | Alarm, reminder, event | Menu: Edit, Move, Duplicate, Delete |
| Tap | Waveform button | Talk to the assistant |
| Long-press | Waveform button | Typed chat with the assistant |
| One tap anywhere | While you speak / while it speaks | Stop listening and answer / stop talking |
| Volume keys | While ringing | Snooze (or stop if snoozing is off) |

Everything is in English and Spanish (it follows the system language, or choose one in Settings).

## Voice assistant

Tap the waveform button and speak. Rewake answers with a short sentence (spoken aloud if you
want), plus **live cards** you can act on. Running timers count down inside the card, alarms have a
toggle, reminders a check circle, events a calendar tile, and everything has **Undo**.

<p align="center">
  <img src="docs/media/readme/f_10_confirm.jpg" width="400" alt="Confirmation with an alarm card">
  <img src="docs/media/readme/f_12_ringing.jpg" width="400" alt="Ringing screen">
</p>

Things you can say (Spanish or English, mixed in one sentence too):

- *"Despiértame mañana a las siete y cuarto"* / *"Wake me up at 6:45 on weekdays"*
- *"Pon un temporizador de diez minutos para la pasta y recuérdame mañana a las nueve llamar al banco"*
- *"Ponme algo para acordarme de sacar al perro el domingo a las diez"*
- *"Necesito despertarme pronto el lunes para coger un tren"* → *"¿A qué hora te despierto el lunes?"*
- *"Borra la alarma del gimnasio"* → asks to confirm
- *"¿Qué tengo mañana?"*, *"¿Va a llover?"*, *"¿Cuánto me queda para dormir?"*, *"Buenas noches"*
- *"Para el cronómetro"*, *"Pospón cinco minutos"* (while ringing), *"Apaga la alarma"*

How it stays fast on a 2018-class phone CPU (full details in [docs/voice.md](docs/voice.md)):

| Stage | What runs | Time on the Tab K10 |
|---|---|---|
| Speech to text | Vosk small (es/en), streaming, stops on silence or a tap | 2–3.5 s after you stop talking |
| Commands | Deterministic bilingual parser: alarms, timers, reminders, events, stopwatch, questions | instant (~1 s round trip) |
| Small talk | Grounded answers: next alarm, hours of sleep left, weather, agenda | instant |
| Anything else | Qwen3 0.6B (Q4_0) via llama.cpp, kept loaded but idle, JSON forced by a grammar, then validated | 6–11 s |
| Optional | Gemini / OpenAI-compatible / Gemini CLI bridge, with MCP tools | network |
| Speech | Piper voices through sherpa-onnx, streamed sentence by sentence | about 0.5× real time |

The local model **never invents actions**:
- it only sees requests that clearly ask for something;
- it cannot invent a time: if one is missing, Rewake asks;
- anything it guessed, or anything that deletes, needs your confirmation.

Answers are whispered during your night hours or when you speak softly.

## Remote control: web panel, phone app, CLI and MCP

Everything is served by the app itself on port 8080. Only devices on your tailnet can reach it
(`100.64.0.0/10`), plus your LAN if you allow it. You can add an access token.

- **Web panel / PWA**: `http://rewake:8080`. Alarms, reminders, agenda, timers, the assistant (with
  its history) and every setting, in the same sections as the clock's Settings. Phone-sized it
  navigates like iOS Settings; on a wide screen the list stays on the left. *Add to home screen* on
  your phone.
- **Android remote app**: `Rewake Remote` lists all your clocks with their status (time, next alarm,
  weather, battery; *Stop* and *Snooze* when one rings) and opens each one's panel. Clocks on your
  home network appear on their own. From the releases page, or scan the QR code in Settings →
  *Remote control*.
- **CLI**: [`tools/rewake.py`](tools/rewake.py), no dependencies:
  `rewake.py alarm 07:15 --days weekdays --label Work`, `rewake.py remind "Call the doctor" --date 2026-12-21 --time 10:00`,
  `rewake.py agenda 3`, `rewake.py ask "Plan my Saturday"`...
- **MCP server**: `http://rewake:8080/mcp`. Lets AI agents read and change alarms, reminders,
  events, timers and settings: Claude, Gemini CLI, or anything that speaks MCP.
- **Gemini with your Google account**: [`tools/gemini_bridge.py`](tools/gemini_bridge.py) runs
  Gemini CLI on a computer in your tailnet and lets the clock use it as its cloud assistant.

The full list of endpoints and MCP tools is in [docs/remote.md](docs/remote.md).

## Building from source

Requirements: JDK 17, the Android SDK (platform 34) and, for the local LLM binary, the NDK.

```bash
git clone https://github.com/Grohle/rewake && cd rewake
./scripts/fetch-sherpa.sh                 # offline TTS library (AAR, not committed)
ANDROID_NDK=/path/to/ndk ./scripts/build-llama-server.sh   # llama-server for arm64 (optional)
cd android && ./gradlew :app:assembleRelease
```

- Without `libllama_server.so`, the app still works: commands, small talk and the cloud assistant
  do not need it.
- Release signing reads `android/keystore.properties`. Without it, the debug key is used.
- The phone app is built with `./gradlew :remote:assembleRelease` and bundled into the main app
  so the clock can serve it.

## How it works

```
┌────────────── Lenovo Tab K10 · LineageOS 21 GSI (no Google) ──────────────┐
│ init ─▶ rewake service (root) ─▶ /data/rewake/main.sh                       │
│           tailscaled (userspace) · charge limit · RTC wake · time zone      │
│           double-tap to wake · firewall · watchdog                          │
│                                                                              │
│ Rewake app (launcher, Kotlin + Jetpack Compose)                              │
│   AlarmManager.setAlarmClock ── alarms, timers, reminders                    │
│   Display controller ── sunrise, ramps, AOD, night cap                       │
│   HTTP server :8080 ── web panel · REST API · MCP                            │
│   Voice ── Vosk → parser → llama-server (Qwen3) → cards → Piper (sherpa)     │
│   Sync ── Open-Meteo · ICS calendars · Todoist                               │
└──────────────────────────────────────────────────────────────────────────────┘
        ▲ Tailscale (your tailnet only)
        │
  phone app · browser · rewake.py CLI · AI agents (MCP) · Gemini CLI bridge
```

The details are in [docs/how-it-works.md](docs/how-it-works.md):
- the system image recipe, the SELinux rule and the root daemon;
- the alarm reliability strategy;
- how the UI holds 60 fps on a Helio P22T (about 97 % of frames on time);
- the voice pipeline.

## Known issues

- **Device-specific features** need porting on other tablets: the charge limit (the K10 uses
  MediaTek's `current_cmd` node) and double-tap to wake (Himax `SMWP` node). See
  [docs/porting.md](docs/porting.md).
- **Local model:** the 0.6 B model is good at commands but weak at general knowledge. Open questions go
  to the cloud assistant if you configured one.
- **Whispering:** soft-speech detection uses a fixed loudness threshold. If it whispers when it should not, turn
  *Whisper* off or tell us your microphone's level.
- **Wake word:** there is none, by design: the microphone is only on after you tap. It saves battery and
  keeps privacy.
- **Screen recording:** the MediaTek encoder cannot record at 1920×1200 (`screenrecord` falls back to 1280×720).

## Troubleshooting

- **The home app chooser appears after reinstalling**: run
  `adb shell cmd role add-role-holder android.app.role.HOME app.rewake 0`.
- **The Tailscale Android app as an always-on VPN crash-loops the system on the GSI.** Use the
  built-in daemon instead (step 4).
- **`adb pull` of large files kills `adbd`** on this tablet. Stream with `nc` over Wi-Fi, as
  step 3 does.
- **System changes made with `remount` do not persist** on this GSI. That is why step 3 builds a
  modified image offline.
- **Never `cat` the MediaTek charging test nodes** (`StopCharging_Test`, `StartCharging_Test`): reading them
  *acts*. The daemon uses `current_cmd` instead.
- **No sound from the assistant**: check *Settings → Voice & AI → Voice volume* and that a voice
  for your language is downloaded (▶ plays a test).
- **Recovery**: flash the stock firmware with the vendor's tool (Lenovo: *Rescue and Smart
  Assistant*) or re-run step 1 with a clean GSI.

## Support the project

Rewake is free and will stay free. If you enjoy it and want to support the time that goes into it,
you can buy me a coffee:

<p>
  <a href="https://buymeacoffee.com/grohle"><img src="docs/media/readme/donate.svg" height="52" alt="Buy me a coffee"></a>
</p>

Donations are voluntary and do not buy features or support. Bug reports, photos of your build, ideas
and pull requests help just as much.

## Licence

Rewake's own code is released under the [MIT licence](LICENSE).

The release APK bundles third-party components (see [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)).
One of them, **espeak-ng** inside sherpa-onnx, is GPL-3.0, so **the APK as a whole is distributed under
the GPL-3.0**. Its complete corresponding source is this repository plus the upstream projects at the
versions pinned in the build scripts. Models, voices, Tailscale and the GSI are downloaded by you from
their authors and are not redistributed here.

Rewake is an independent project, not affiliated with Lenovo, Google, Apple, Tailscale or LineageOS.

## Acknowledgments

- **[LineageOS](https://lineageos.org)** and **AndyYan**'s GSI builds, and the **TrebleDroid** project, which make a
  Google-free Android possible on cheap tablets.
- **[Tailscale](https://tailscale.com)** for a network that just works, even in userspace mode under `init`.
- **[llama.cpp](https://github.com/ggml-org/llama.cpp)**, **[Qwen](https://github.com/QwenLM/Qwen3)**,
  **[Vosk](https://alphacephei.com/vosk/)**, **[sherpa-onnx](https://github.com/k2-fsa/sherpa-onnx)**,
  **[Piper](https://github.com/rhasspy/piper)** and **[espeak-ng](https://github.com/espeak-ng/espeak-ng)** for local voice and AI.
- **[Open-Meteo](https://open-meteo.com)** for free weather data, **[Inter](https://rsms.me/inter/)** for the typeface,
  **[ZXing](https://github.com/zxing/zxing)** for QR codes.
- The mid-century clock faces are original drawings inspired by the general look of mid-century design objects, not
  copies of any product.
