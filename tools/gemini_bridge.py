#!/usr/bin/env python3
"""
Gemini CLI <-> Rewake bridge.

Run it on a server/PC in your tailnet that has Gemini CLI installed and signed in with
your Google account ("Login with Google"). The clock sends questions over Tailscale and
Gemini CLI answers, using Rewake's MCP server to read/create alarms, reminders, events...

  1) npm install -g @google/gemini-cli   and run `gemini` once to sign in
  2) Add Rewake's MCP server to ~/.gemini/settings.json   (see: tools/rewake.py mcp-config)
  3) python3 gemini_bridge.py --port 8787 [--token SECRET] [--model gemini-2.5-pro]
  4) On the clock: Settings -> AI assistant -> "CLI bridge",
     URL http://<server>:8787/ask and the token if you set one.

Only accepts connections from the tailnet (100.64.0.0/10, fd7a:115c:a1e0::/48) and localhost.
"""
import argparse
import ipaddress
import json
import shutil
import subprocess
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

ALLOWED = [ipaddress.ip_network("100.64.0.0/10"), ipaddress.ip_network("127.0.0.0/8"),
           ipaddress.ip_network("fd7a:115c:a1e0::/48"), ipaddress.ip_network("::1/128")]


def allowed(ip: str) -> bool:
    try:
        a = ipaddress.ip_address(ip.split("%")[0])
        if a.version == 6 and a.ipv4_mapped:
            a = a.ipv4_mapped
        return any(a in n for n in ALLOWED)
    except ValueError:
        return False


class Handler(BaseHTTPRequestHandler):
    token = ""
    gemini = "gemini"
    model = ""

    def _send(self, code, obj):
        body = json.dumps(obj, ensure_ascii=False).encode()
        self.send_response(code)
        self.send_header("Content-Type", "application/json; charset=utf-8")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def do_POST(self):
        if not allowed(self.client_address[0]):
            return self._send(403, {"error": "tailnet only"})
        if self.token and self.headers.get("Authorization", "") != "Bearer " + self.token:
            return self._send(401, {"error": "token"})
        if self.path.rstrip("/") != "/ask":
            return self._send(404, {"error": "use POST /ask"})
        n = int(self.headers.get("Content-Length", "0") or 0)
        req = json.loads(self.rfile.read(min(n, 2_000_000)) or b"{}")
        history = "\n".join(f"{'User' if m.get('role') == 'user' else 'Assistant'}: {m.get('text', '')}"
                            for m in req.get("history", [])[-12:])
        prompt = (f"{req.get('system', '')}\n\nYou have the 'rewake' MCP server with tools to control the clock; "
                  f"use them when needed.\n\nPrevious conversation:\n{history}\n\n"
                  f"User: {req.get('prompt', '')}\nAssistant:")
        cmd = [self.gemini, "--approval-mode", "yolo", "-p", prompt]
        if self.model:
            cmd[1:1] = ["-m", self.model]
        try:
            out = subprocess.run(cmd, capture_output=True, text=True, timeout=280)
            reply = out.stdout.strip() or out.stderr.strip()[-800:] or "(no answer)"
        except subprocess.TimeoutExpired:
            reply = "⚠️ Gemini CLI took too long."
        self._send(200, {"reply": reply})

    def log_message(self, fmt, *args):
        print("%s %s" % (self.client_address[0], fmt % args))


def main():
    ap = argparse.ArgumentParser(description="Gemini CLI bridge for the Rewake clock")
    ap.add_argument("--port", type=int, default=8787)
    ap.add_argument("--token", default="")
    ap.add_argument("--model", default="")
    ap.add_argument("--gemini", default=shutil.which("gemini") or "gemini")
    a = ap.parse_args()
    Handler.token, Handler.gemini, Handler.model = a.token, a.gemini, a.model
    srv = ThreadingHTTPServer(("0.0.0.0", a.port), Handler)
    print(f"Gemini CLI bridge listening on :{a.port} (tailnet only)")
    srv.serve_forever()


if __name__ == "__main__":
    main()
