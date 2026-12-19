# Remote control: web panel, phone app, REST API, MCP and CLI

The Rewake app runs a small HTTP server on port **8080** (configurable in Settings). It answers only to:

- your **tailnet** (`100.64.0.0/10`, `fd7a:115c:a1e0::/48`);
- **localhost**;
- your **LAN**, only if *Settings → Remote control → Allow local network* is on.

If you set an **access token** in Settings, every API and MCP request must carry it, in any of these
forms:
- header `Authorization: Bearer <token>`;
- header `X-Token: <token>`;
- `?token=<token>` in the URL.

Without the full system, install the Tailscale app on the tablet and on your phone or computer.
With the full system, the tablet is reachable as `http://rewake:8080` (MagicDNS) or by its
`100.x.y.z` address.

## Web panel (PWA)

Open `http://rewake:8080` in any browser on your tailnet:
- edit alarms (with the gradual-volume duration), reminders, events and locations;
- start timers;
- change every setting;
- type voice commands and chat with the assistant.

On a phone, use *Add to home screen* and it behaves like an app. It follows the clock's language
(English or Spanish).

## Android remote app

`Rewake Remote` lists your clocks and opens each one. Get it from the releases page, or scan the QR
code in *Settings → Remote control*: the clock serves it at `/remote.apk`.

- **List of clocks**, each with its own face (theme and colours), its time, next alarm, weather,
  battery and alarms, refreshed live. A ringing clock shows *Snooze* and *Stop* right on its card.
- **Finding clocks**: clocks on the same home network appear on their own (mDNS, `_rewake._tcp`; the
  announcement carries the clock's Tailscale address, which is the one saved, so it keeps working away
  from home). Over Tailscale, the usual MagicDNS name `rewake` is tried; any other clock is added by
  name or `100.x` address with **+**. Long-press a card to change its address or token, reorder or
  remove it.
- **Inside a clock**: its panel full screen. *‹ Clocks* (or the back gesture from its first page)
  goes back to the list.
- The name in the list is set on each clock: *Settings → General → Name*.

## REST API

All endpoints are `POST /api/<name>` with a JSON body (the state is also available with
`GET /api/state`). Every call returns the full state.

| Endpoint | Body | Does |
|---|---|---|
| `info` (GET) | – | Who the clock is (`name`, `id`, `version`, `needsToken`). With the token, also a short status: time, next alarm, ringing, battery, weather, clock face. Used by the remote app's list |
| `chats` (GET), `chat/delete` | `{id}` | Past assistant conversations; delete one |
| `state` | – | Everything: alarms, reminders, events, timers, stopwatch, settings, weather, models, voice state |
| `alarm` | `{id?, hour, minute, label, days, date, enabled, snooze, snoozeMin, sound, volume, ramp}` | Create or update an alarm. `days` is a bit mask, Mon = 1 … Sun = 64. `ramp` is in seconds |
| `alarm/delete` | `{id}` | Delete an alarm |
| `task` | `{id?, title, due, sound, repeatMin, volume, ramp}` | Create or update a reminder. `due` is `YYYY-MM-DD` or `YYYY-MM-DDTHH:MM` |
| `task/delete`, `task/toggle` | `{id}` | Delete, or mark done/undone |
| `task/done`, `task/later` | `{ids, minutes?}` | Answer a reminder alert |
| `task/clear` | – | Remove completed reminders |
| `event`, `event/delete` | `{id?, title, date, start, end, location}` | Local calendar events |
| `timer/start` | `{seconds, label}` | Start a timer |
| `timer/cancel`, `timer/pause`, `timer/resume` | `{id?}` | Control timers |
| `stopwatch` | `{action: start \| stop \| reset \| lap}` | Stopwatch |
| `voice` | `{text, via?}` | Run a voice command as text. Returns `reply` and the cards in `chat` |
| `say` | `{text, play?}` | Speak a sentence with the offline voice (diagnostics) |
| `assistant`, `assistant/clear` | `{text}` | Cloud assistant chat |
| `settings` | any subset of the settings | Change settings (see `state.settings` for the names) |
| `location`, `location/delete`, `location/primary` | `{name, lat, lon, tz, primary?}` / `{id}` | Weather locations |
| `geocode`, `timezones` | `{q}` | Search helpers for the panel |
| `ring`, `stop`, `snooze` | `{minutes?}` | Test an alarm, stop or snooze the ringing one |
| `wake`, `message`, `banner/dismiss` | `{title, text}` | Wake the screen, or show a card on it |
| `preview`, `preview/stop` | `{sound}` | Preview an alarm sound |
| `refresh`, `todoist/sync` | – | Refresh weather, calendars and Todoist now |
| `model/download`, `model/delete` | `{id}` | Download or delete a voice or LLM model |

Example:

```bash
curl -s -X POST http://rewake:8080/api/alarm -H 'Content-Type: application/json' \
     -d '{"hour":6,"minute":45,"label":"Work","days":31,"ramp":120}'
```

## MCP server

`http://rewake:8080/mcp` speaks the Model Context Protocol (JSON-RPC over HTTP). Any MCP client can
connect: Claude Desktop or Claude Code, Gemini CLI, your own agents. The tools are:

| Tool | Description |
|---|---|
| `get_status` | Date, time zone, next alarm, battery, current weather, pending items |
| `list_alarms`, `create_alarm`, `update_alarm`, `delete_alarm` | Alarms: time, label, repeat days, one-time date, snooze length, `ramp_seconds` |
| `start_timer`, `list_timers`, `cancel_timer`, `pause_timer` | Timers |
| `stopwatch` | Start, stop, reset, lap, status |
| `list_reminders`, `create_reminder`, `update_reminder`, `complete_reminder`, `delete_reminder` | Reminders: date, time, chime, repeat until done |
| `get_agenda`, `list_local_events`, `create_event`, `delete_event` | Calendar |
| `get_weather` | Now, hourly and 7 days for any saved location |
| `show_message` | Show a card on the clock (for example the plan for the day) |
| `snooze_alarm`, `stop_alarm` | Act on the ringing alarm |
| `configure` | Charge limit, time zone, snooze length, sunrise minutes, always-on display, language |

`python3 tools/rewake.py mcp-config` prints a ready-to-paste MCP configuration.

## CLI

[`tools/rewake.py`](../tools/rewake.py) is a dependency-free client that talks MCP.

```bash
export REWAKE_URL=http://rewake:8080   # and REWAKE_TOKEN if you set one
rewake.py status
rewake.py alarm 07:15 --days weekdays --label Work
rewake.py remind "Call the doctor" --date 2026-12-21 --time 10:00
rewake.py event "Dinner" 2026-12-24 --start 21:00 --location "Home"
rewake.py agenda 3
rewake.py charge-limit 80
rewake.py ask "Plan my Saturday"
rewake.py tool create_alarm '{"time":"06:45","ramp_seconds":120}'
```

## Cloud assistant options

*Settings → AI assistant* lets the clock use a cloud model for open questions and planning, with
the same tools as the MCP server:

- **Gemini**: a free API key from Google AI Studio.
- **OpenAI-compatible**: OpenAI, OpenRouter, Ollama, LiteLLM... (base URL, key and model).
- **Gemini CLI bridge**: [`tools/gemini_bridge.py`](../tools/gemini_bridge.py). Run it on a
  computer in your tailnet that has Gemini CLI signed in with your Google account. The clock sends
  it questions and Gemini CLI answers using Rewake's MCP tools. No API key is stored on the tablet.

The local voice pipeline always tries first. The cloud is only asked when the local parser and model
can't handle a request, and only if you configured it.
