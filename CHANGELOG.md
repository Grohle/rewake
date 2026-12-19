# Changelog

## 1.0.4 (2026-12-19)

- **Rewake Remote 1.1.1**: opening a clock showed a black screen on some phones. The panel now opens
  in its own screen with a plain WebView, as in 1.0, and shows normally.

## 1.0.3 (2026-12-19)

- **Rewake Remote 1.1: all your clocks.** The phone app now opens on a list of clocks. Each card shows
  the clock's own face (theme and colours) with its time, the next alarm, weather, battery and how
  many alarms are on, refreshed live; a ringing clock gets *Snooze* and *Stop* on its card. Tap one to
  open its panel; *‹ Clocks* goes back. Clocks on the home network appear by themselves, with their
  Tailscale address so they keep working away from home; others are added with **+** by name or
  `100.x` address. Long-press to edit the address or token, reorder or remove. Clocks from 1.0 are
  kept.
- **New web panel**, in the style of the clock's Settings: a home page with the clock's time and
  weather, then Alarms, Reminders, Agenda, Timers and Assistant, and the ten Settings sections with
  their icons and values (Battery, Display & brightness, Clock style, Home screen, Alarm options,
  Calendar & reminders, Weather, Voice & assistant, Remote control, General). Each opens its own page,
  with the back gesture working. Everything that can be set on the clock can now be set from the
  phone: clock face and colours, split layout and its calibration, widget layout, pages, offline
  voice and models, conversation history, timers and stopwatch. Uses the clock's Inter font. On a
  wide screen the list stays on the left.
- **Clock name** (Settings → General → Name), shown in the remote app's list.
- API: `GET /api/info` (who the clock is and, with the token, a short status), `GET /api/chats`,
  `POST /api/chat/delete`. The clock announces itself on the local network as `_rewake._tcp`.

## 1.0.2 (2026-12-19)

- **Settings, by sections (iOS style).** Settings opens on a list of sections with coloured icons and
  what each one is set to: Battery, Display & brightness, Clock style, Home screen · Alarms, Calendar &
  reminders, Weather · Voice & assistant, Remote control, General. Tap one to open it. In the full
  layout the list stays on the left and the section on the right, like Settings on an iPad; in the
  split layout's clock pane they take turns, with "‹ Settings" or the back gesture.
- **Assistant history.** Past conversations are kept and can be read again: in the assistant, tap
  **History** for the list, grouped by day, and open one to read it (or delete it). **New** starts a
  new conversation and keeps the current one in the history; a message after 30 minutes of silence
  starts a new one too. They are deleted after **15 or 30 days** (Settings → Voice & AI → Keep
  conversations). Stored on the tablet only, in their own file.
- **Settings in the split layout.** The clock pane is too narrow for two columns, so Settings now
  uses one there: controls are no longer cut and the rows with a wide control (language, spoken
  replies, confirmation…) no longer leave empty gaps. A settings row whose control does not fit next
  to its title now puts it underneath, in any width.
- **Weather widget**: the temperature no longer wraps its "°" onto a second line in narrow widgets.

## 1.0.1 (2026-12-18)

Split layout for the **Donut split case**:
- **Clock-only mode in the split layout.** Swipe right on either pane. The big pane keeps only the
  time; the small pane shows the date in the style of the clock face:
  - flip cards (weekday · day · month), with the same flip animation as the clock;
  - a small cream clock or donut with the day in its dial;
  - iOS-style text.

  Swipe left to bring the widgets back. The choice is remembered, like the full layout's clock page.
- **Always-on display in the split layout**: the time in the big pane and the date (plus the next
  alarm) in the small one. Both are on black, red at night, and each walks on its own path to
  prevent burn-in. The date keeps clear of the frame's rounded corners.

Other changes:
- **No system pop-up when an alarm rings** while Rewake is on screen: the ringing screen is the only
  thing shown. If the tablet is off or another app is open, the system's full-screen alarm
  notification is still used as a safety net.
- **Night red**: softer, deeper red for the always-on display (it used to saturate to pure red).

## 1.0.0 (2026-12-18)

First public release.
- Launcher with alarms:
  - sunrise light and a gradual volume ramp in decibels (off, 15 s … 10 min);
  - timers, stopwatch, one-time alarms on a date.
- Calendar page (ICS + local events), reminders with Todoist two-way sync, weather for several
  cities, always-on display, charge limit.
- Six clock faces: Modern, Flip, Flip black, Flip cards, Cream, Donut. Swipe-to-zoom clock,
  configurable home widgets, hideable and reorderable pages, long-press menus.
- Split layout for a case with a divider bar, with calibration and an on-screen guide.
- Offline voice assistant in Spanish and English:
  - Vosk, a deterministic parser, grounded small talk;
  - Qwen3 0.6B through llama.cpp with grammar-constrained output;
  - live cards, confirmations, undo;
  - Piper voices with whisper mode.
- Remote control over Tailscale: web panel, Android remote app, REST API, MCP server, CLI and a
  Gemini CLI bridge.
- Scripts for a Google-free Lenovo Tab K10 (LineageOS GSI, on-device system image, root daemon) and
  a porting guide for other tablets.
