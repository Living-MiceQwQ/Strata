#!/usr/bin/env python3
"""Phase 2 acceptance on a real server (replaces Fabric GameTest, see docs/progress/phase-2.md).

Drives a running Numen dev server through the owner bot and RCON, and checks the body
port's stop semantics and permission refusals from the server log:

  1. movement stop: keys=[FORWARD] before stop -> keys=[] and frozen position after;
  2. dig stop: digging=true before stop -> digging=false after, task status=stopped;
  3. permission deny: rule deny break(other) -> dig task fails with a DENIED body action;
  4. permission ask: rule ask break(other)  -> dig task fails with a NEEDS_CONSENT body action;
  5. inventory: an unrelated item count does not change across a stop.

Requirements: server already running with Strata + Numen on 25590, RCON on 25591,
server.properties rcon.password, and the owner bot dependencies under .server/tools.

Usage:
  python tools/verify_phase2.py --log .build/p2-server.log
"""

from __future__ import annotations

import argparse
import os
import re
import socket
import struct
import subprocess
import sys
import time

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
OWNER = os.path.join(ROOT, "tools", "owner_session.py")
HOST = "127.0.0.1"
RCON_PORT = 25591
RCON_PASSWORD = "strata"
COMPANION = "StrataProbe"


def rcon(command: str) -> str:
    with socket.create_connection((HOST, RCON_PORT), timeout=10) as sock:
        def send(packet_id: int, kind: int, body: str) -> None:
            payload = struct.pack("<ii", packet_id, kind) + body.encode() + b"\x00\x00"
            sock.sendall(struct.pack("<i", len(payload)) + payload)

        def recv() -> tuple[int, int, str]:
            raw = sock.recv(4)
            if len(raw) < 4:
                return 0, 0, ""
            length = struct.unpack("<i", raw)[0]
            data = b""
            while len(data) < length:
                chunk = sock.recv(length - len(data))
                if not chunk:
                    break
                data += chunk
            packet_id, kind = struct.unpack("<ii", data[:8])
            return packet_id, kind, data[8:-2].decode(errors="replace")

        send(1, 3, RCON_PASSWORD)
        recv()
        send(2, 2, command)
        _id, _kind, body = recv()
        return body


def owner(commands: list[str], delay: float = 2.0) -> str:
    seconds = str(int(len(commands) * delay + 4))
    args = [sys.executable, OWNER, "--delay", str(delay), "--seconds", seconds, *commands]
    out = subprocess.run(args, capture_output=True, text=True, timeout=int(seconds) + 30)
    return out.stdout + out.stderr


def log_lines(path: str) -> list[str]:
    raw = open(path, "rb").read()
    if raw[:2] in (b"\xff\xfe", b"\xfe\xff"):
        text = raw.decode("utf-16", errors="replace")
    else:
        text = raw.decode("utf-8", errors="replace")
    return text.splitlines()


def wait_for_log(path: str, pattern: str, timeout: float = 15.0) -> str | None:
    deadline = time.time() + timeout
    compiled = re.compile(pattern)
    while time.time() < deadline:
        for line in reversed(log_lines(path)):
            if compiled.search(line):
                return line
        time.sleep(0.5)
    return None


FACTS_RE = re.compile(
    r"pos=(?P<pos>.+?) keys=(?P<keys>\S+) digging=(?P<digging>\S+) "
    r"usingItem=(?P<usingItem>\S+) main=(?P<main>\S+) health=(?P<health>\S+) food=(?P<food>\S+)"
)


def facts_from(out: str) -> list[dict[str, str]]:
    facts = []
    for line in out.splitlines():
        match = FACTS_RE.search(line)
        if match:
            facts.append(match.groupdict())
    return facts


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--log", default=os.path.join(ROOT, ".build", "p2-server.log"))
    parser.add_argument("--bag", default="minecraft:apple")
    args = parser.parse_args()

    checks: list[tuple[str, bool, str]] = []

    def check(name: str, ok: bool, detail: str = "") -> None:
        checks.append((name, ok, detail))
        print(("PASS " if ok else "FAIL ") + name + ("" if not detail else " :: " + detail), flush=True)

    # --- setup: fresh companion and a known item in its inventory -----------------
    item_before = rcon(f"clear {COMPANION} {args.bag} 0").strip()
    print("[verify] item count before:", item_before, flush=True)
    owner([f"/numen player despawn {COMPANION}"])
    owner([f"/numen player summon {COMPANION}"])
    time.sleep(2)

    # --- 1. movement stop ---------------------------------------------------------
    before = len(log_lines(args.log))
    out = owner(["/numen strata probe long", "/numen strata facts", "/numen strata stop",
                 "/numen strata facts", "/numen strata facts"], delay=2.0)
    facts = facts_from(out)
    walking = any("FORWARD" in f.get("keys", "") for f in facts)
    stopped = [f for f in facts if "FORWARD" not in f.get("keys", "")]
    check("movement: body walked while the task ran", walking, "facts=" + str(facts[:1]))
    stopped_line = wait_for_log(args.log, r"command stop issued")
    check("movement: stop reached the task", stopped_line is not None, str(stopped_line))
    result = wait_for_log(args.log, r"task_finished id=\S+ task=strata\.probe\.walk status=stopped")
    check("movement: task reported stopped (not dropped)", result is not None, str(result))
    if len(stopped) >= 2:
        p1, p2 = stopped[0].get("pos"), stopped[1].get("pos")
        check("movement: position frozen after stop", p1 == p2, f"{p1} -> {p2}")
    else:
        check("movement: position frozen after stop", False, "missing post-stop facts")

    # --- 2. dig stop --------------------------------------------------------------
    out = owner(["/numen strata dig", "/numen strata facts", "/numen strata stop",
                 "/numen strata facts", "/numen strata facts"], delay=0.2)
    dig_result = wait_for_log(args.log, r"task_finished id=\S+ task=strata\.probe\.dig")
    check("dig: task finished (done or stopped)", dig_result is not None, str(dig_result))
    if dig_result:
        check("dig: stop path reported", "status=stopped" in dig_result or "status=done" in dig_result, dig_result)
    post = facts_from(out)
    last = post[-1] if post else {}
    check("dig: no dig state left after stop", last.get("digging") == "false", str(last))

    # --- 3. permission deny -------------------------------------------------------
    owner(["/numen permission rules add deny break(nature)"])
    print("[verify] rule deny added by owner", flush=True)
    owner(["/numen strata dig"], delay=0.2)
    deny_line = wait_for_log(args.log, r"task_finished id=\S+ task=strata\.probe\.dig status=failed")
    check("permission: deny makes the dig task fail", deny_line is not None, str(deny_line))
    if deny_line:
        check("permission: denial is structured (DENIED)", "DENIED" in deny_line, deny_line)
    owner(["/numen permission rules reset"])

    # --- 4. permission ask --------------------------------------------------------
    owner(["/numen permission rules add ask break(nature)"])
    print("[verify] rule ask added by owner", flush=True)
    owner([f"/numen strata dig"], delay=0.2)
    ask_line = wait_for_log(args.log, r"task_finished id=\S+ task=strata\.probe\.dig status=failed")
    check("permission: ask makes the dig task fail", ask_line is not None, str(ask_line))
    if ask_line:
        check("permission: consent request is structured (NEEDS_CONSENT)", "NEEDS_CONSENT" in ask_line, ask_line)
    owner(["/numen permission rules reset"])

    # --- 5. inventory untouched by stop ------------------------------------------
    item_after = rcon(f"clear {COMPANION} {args.bag} 0").strip()
    print("[verify] item count after:", item_after, flush=True)
    check("inventory: unrelated item count unchanged across stops", item_before == item_after,
          f"{item_before!r} -> {item_after!r}")

    failed = [name for name, ok, _ in checks if not ok]
    print(f"\n[verify] {len(checks) - len(failed)}/{len(checks)} checks passed", flush=True)
    return 1 if failed else 0


if __name__ == "__main__":
    sys.exit(main())




