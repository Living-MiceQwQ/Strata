"""Minimal MCP client for the Phase 1 takeover/release check.

Numen's MCP endpoint is Streamable HTTP: POST JSON-RPC with both
`application/json` and `text/event-stream` in Accept, keep `Mcp-Session-Id`, and a
connected BRAIN token makes the external brain "drive" the companion — there is no
separate take-control call, and releasing means ending the session (DELETE) or going
idle.

What this checks:
1. the endpoint answers an initialize and a session opens;
2. `tools/call` on the companion's own `lua` tool actually runs a program on the body;
3. DELETE ends the session.

Usage:
    python tools/mcp_probe.py --token <token> --companion StrataProbe [--program "return numen.status.self()"]
"""

from __future__ import annotations

import argparse
import json
import sys
import time
import urllib.error
import urllib.request

ENDPOINT = "http://127.0.0.1:8765/mcp"
HEADERS = {"Accept": "application/json, text/event-stream", "Content-Type": "application/json"}


def decode(response) -> dict:
    content_type = response.headers.get("Content-Type", "")
    body = response.read().decode("utf-8", errors="replace")
    if "text/event-stream" in content_type:
        messages = []
        for line in body.splitlines():
            if line.startswith("data:"):
                data = line[5:].strip()
                if data:
                    messages.append(json.loads(data))
        if not messages:
            raise RuntimeError(f"empty SSE body: {body!r}")
        # The reply to our request is the last complete message.
        return messages[-1]
    return json.loads(body) if body else {}


def post(payload, session: str | None = None):
    headers = dict(HEADERS)
    if session:
        headers["Mcp-Session-Id"] = session
    request = urllib.request.Request(
        ENDPOINT, data=json.dumps(payload).encode("utf-8"), headers=headers, method="POST"
    )
    try:
        with urllib.request.urlopen(request, timeout=90) as response:
            return response, (decode(response) if response.status != 202 else {})
    except urllib.error.HTTPError as error:
        body = error.read().decode("utf-8", errors="replace")
        raise RuntimeError(f"HTTP {error.code}: {body}") from error


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--token", required=True)
    parser.add_argument("--companion", default="StrataProbe")
    parser.add_argument("--program", default="return numen.status.self()")
    parser.add_argument("--hold", type=float, default=8.0, help="seconds to stay connected")
    parser.add_argument("--no-delete", action="store_true", help="leave the session open")
    args = parser.parse_args()

    global ENDPOINT
    ENDPOINT = ENDPOINT  # allow future CLI override
    # Authenticate every POST with the token.
    original_post = post

    def authed(payload, session=None):
        request = None
        headers = dict(HEADERS)
        headers["Authorization"] = f"Bearer {args.token}"
        if session:
            headers["Mcp-Session-Id"] = session
        data = json.dumps(payload).encode("utf-8")
        request = urllib.request.Request(ENDPOINT, data=data, headers=headers, method="POST")
        try:
            with urllib.request.urlopen(request, timeout=90) as response:
                body = decode(response) if response.status != 202 else {}
                return response, body
        except urllib.error.HTTPError as error:
            body = error.read().decode("utf-8", errors="replace")
            raise RuntimeError(f"HTTP {error.code}: {body}") from error

    print("[mcp] initialize", flush=True)
    response, reply = authed(
        {
            "jsonrpc": "2.0",
            "id": 1,
            "method": "initialize",
            "params": {
                "protocolVersion": "2025-06-18",
                "capabilities": {},
                "clientInfo": {"name": "strata-probe", "version": "0.1"},
            },
        }
    )
    session = response.headers.get("Mcp-Session-Id")
    print(f"[mcp] session={session} reply={json.dumps(reply)[:300]}", flush=True)
    if not session:
        print("[mcp] no Mcp-Session-Id; protocol mismatch", flush=True)
        return 1

    authed({"jsonrpc": "2.0", "method": "notifications/initialized"}, session)

    _, tools = authed({"jsonrpc": "2.0", "id": 2, "method": "tools/list", "params": {}}, session)
    names = [tool.get("name") for tool in tools.get("result", {}).get("tools", [])]
    print(f"[mcp] tools={names}", flush=True)

    # Stay connected: a live BRAIN session is what makes the external brain the driver.
    time.sleep(args.hold)

    print(f"[mcp] tools/call lua program={args.program!r}", flush=True)
    _, call = authed(
        {
            "jsonrpc": "2.0",
            "id": 3,
            "method": "tools/call",
            "params": {
                "name": "lua",
                "arguments": {"companion": args.companion, "code": args.program},
            },
        },
        session,
    )
    print(f"[mcp] call result={json.dumps(call)[:1200]}", flush=True)
    ok = "result" in call and not call.get("result", {}).get("isError", False)

    if not args.no_delete:
        print("[mcp] DELETE session (release)", flush=True)
        headers = {"Accept": "application/json, text/event-stream", "Mcp-Session-Id": session,
                   "Authorization": f"Bearer {args.token}"}
        request = urllib.request.Request(ENDPOINT, headers=headers, method="DELETE")
        try:
            with urllib.request.urlopen(request, timeout=30) as response:
                print(f"[mcp] delete status={response.status}", flush=True)
        except urllib.error.HTTPError as error:
            print(f"[mcp] delete status={error.code}", flush=True)
    return 0 if ok else 1


if __name__ == "__main__":
    sys.exit(main())
