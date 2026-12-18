#!/usr/bin/env python3
"""
rewake - command-line client for the Rewake alarm clock (over Tailscale).

Talks MCP (JSON-RPC) to http://rewake:8080/mcp. No dependencies.

  Environment: REWAKE_URL   (default http://rewake:8080)
               REWAKE_TOKEN (if you set an access token on the clock)

Examples:
  rewake.py status
  rewake.py alarms
  rewake.py alarm 07:15 --days weekdays --label Work
  rewake.py alarm-off 1234567890
  rewake.py remind "Call the doctor" --date 2026-12-21 --time 10:00
  rewake.py event "Dinner" 2026-12-24 --start 21:00 --location "Home"
  rewake.py agenda 3
  rewake.py weather [location]
  rewake.py charge-limit 80
  rewake.py timezone Europe/London
  rewake.py snooze 5 | stop | ring
  rewake.py message "Good morning!"
  rewake.py ask "Plan my Saturday"
  rewake.py tool create_alarm '{"time":"06:45"}'
  rewake.py tools
  rewake.py mcp-config          # snippet for ~/.gemini/settings.json (Gemini CLI)
"""
import json
import os
import sys
import urllib.error
import urllib.request

URL = os.environ.get("REWAKE_URL", "http://rewake:8080").rstrip("/")
TOKEN = os.environ.get("REWAKE_TOKEN", "")


def _req(path, body=None, timeout=120):
    data = None if body is None else json.dumps(body).encode()
    r = urllib.request.Request(URL + path, data=data, method="POST" if data is not None else "GET")
    r.add_header("Content-Type", "application/json")
    if TOKEN:
        r.add_header("Authorization", "Bearer " + TOKEN)
    with urllib.request.urlopen(r, timeout=timeout) as resp:
        raw = resp.read()
        return json.loads(raw) if raw else None


_id = 0


def mcp(method, params=None):
    global _id
    _id += 1
    out = _req("/mcp", {"jsonrpc": "2.0", "id": _id, "method": method, "params": params or {}})
    if "error" in out:
        raise SystemExit("Error: " + out["error"].get("message", "?"))
    return out["result"]


def tool(name, **args):
    args = {k: v for k, v in args.items() if v is not None}
    res = mcp("tools/call", {"name": name, "arguments": args})
    text = res["content"][0]["text"]
    try:
        return json.loads(text)
    except ValueError:
        return text


def show(x):
    print(x if isinstance(x, str) else json.dumps(x, ensure_ascii=False, indent=2))


def opt(argv, name, default=None):
    if name in argv:
        i = argv.index(name)
        v = argv[i + 1]
        del argv[i:i + 2]
        return v
    return default


def main(argv):
    if not argv or argv[0] in ("-h", "--help", "help"):
        print(__doc__)
        return
    cmd, a = argv[0], argv[1:]
    if cmd == "status":
        show(tool("get_status"))
    elif cmd == "alarms":
        for al in tool("list_alarms"):
            mark = "●" if al["enabled"] else "○"
            print(f"{mark} {al['time']}  {al['label']:<20} {al['repeat']:<18} id={al['id']}  {al.get('next') or ''}")
    elif cmd == "alarm":
        days = opt(a, "--days")
        snooze = opt(a, "--snooze")
        show(tool("create_alarm", time=a[0], label=opt(a, "--label"), days=days.split(",") if days else None,
                  snooze_minutes=int(snooze) if snooze else None))
    elif cmd in ("alarm-on", "alarm-off"):
        show(tool("update_alarm", id=int(a[0]), enabled=cmd == "alarm-on"))
    elif cmd == "delete-alarm":
        show(tool("delete_alarm", id=int(a[0])))
    elif cmd == "remind":
        date, time = opt(a, "--date"), opt(a, "--time")
        show(tool("create_reminder", title=a[0], date=date, time=time))
    elif cmd == "reminders":
        for t in tool("list_reminders"):
            print(("☑" if t["done"] else "☐") + f" {t['title']}  {t['date']} {t['time']}  id={t['id']}")
    elif cmd == "done":
        show(tool("complete_reminder", id=int(a[0])))
    elif cmd == "event":
        start, end, loc = opt(a, "--start"), opt(a, "--end"), opt(a, "--location")
        show(tool("create_event", title=a[0], date=a[1], start=start, end=end, location=loc))
    elif cmd == "agenda":
        for e in tool("get_agenda", days=int(a[0]) if a else 7):
            print(f"{e['day']}  {e['when']:<15} {e['title']}" + (f"  @ {e['location']}" if e["location"] else ""))
    elif cmd == "weather":
        show(tool("get_weather", location=a[0] if a else None))
    elif cmd == "charge-limit":
        show(tool("configure", charge_limit=int(a[0])))
    elif cmd == "timezone":
        show(tool("configure", time_zone=a[0]))
    elif cmd == "language":
        show(tool("configure", language=a[0]))
    elif cmd == "snooze":
        show(tool("snooze_alarm", minutes=int(a[0]) if a else None))
    elif cmd == "stop":
        show(tool("stop_alarm"))
    elif cmd == "ring":
        _req("/api/ring", {})
        print("ringing (test alarm)")
    elif cmd == "message":
        show(tool("show_message", text=" ".join(a)))
    elif cmd == "ask":
        print(_req("/api/assistant", {"text": " ".join(a)}, timeout=300).get("reply"))
    elif cmd == "tool":
        show(tool(a[0], **(json.loads(a[1]) if len(a) > 1 else {})))
    elif cmd == "tools":
        for t in mcp("tools/list")["tools"]:
            print(f"{t['name']:<20} {t['description']}")
    elif cmd == "mcp-config":
        cfg = {"mcpServers": {"rewake": {"httpUrl": URL + "/mcp", "trust": True}}}
        if TOKEN:
            cfg["mcpServers"]["rewake"]["headers"] = {"Authorization": "Bearer " + TOKEN}
        print(json.dumps(cfg, indent=2))
    else:
        raise SystemExit(f"Unknown command: {cmd}. Try 'rewake.py help'.")


if __name__ == "__main__":
    for stream in (sys.stdout, sys.stderr):
        try:
            stream.reconfigure(encoding="utf-8")
        except AttributeError:
            pass
    try:
        main(sys.argv[1:])
    except urllib.error.URLError as e:
        raise SystemExit(f"Can't reach {URL}: {e}. Is Tailscale up?")
