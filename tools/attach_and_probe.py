"""Attach to an already-running server, drive it as the owner, and check Phase 1 markers.

Used when the server is started outside this script (for example with Numen's Gradle
`runServer`, which is the fastest loop while the public maven hosts are unreachable).

Usage:
    python tools/attach_and_probe.py <server-log-path> [--seconds N]

It connects the headless owner bot, summons a companion, waits for the Strata probe cycle,
prints the matching log lines, and exits 0 when the cycle completed.
"""

from __future__ import annotations

import argparse
import os
import re
import subprocess
import sys
import threading
import time
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
SERVER_TOOLS = ROOT / ".server" / "tools"

BOT_NAME = os.environ.get("STRATA_BOT_NAME", "StrataOwner")
MC_PORT = os.environ.get("STRATA_MC_PORT", "25590")
SUMMON = os.environ.get("STRATA_SUMMON", "/numen player summon StrataProbe")


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("log", help="server log file to watch")
    parser.add_argument("--seconds", type=float, default=180.0)
    args = parser.parse_args()

    log_path = Path(args.log)
    if not log_path.exists():
        print(f"missing log: {log_path}", flush=True)
        return 2

    env = dict(os.environ)
    env["NODE_PATH"] = str(SERVER_TOOLS / "node_modules")
    env["STRATA_MC_PORT"] = MC_PORT
    env["STRATA_BOT_NAME"] = BOT_NAME
    bot = subprocess.Popen(
        ["node", str(ROOT / "tools" / "mc_owner_bot.js")],
        stdin=subprocess.PIPE,
        stdout=subprocess.PIPE,
        stderr=subprocess.STDOUT,
        text=True,
        encoding="utf-8",
        errors="replace",
        bufsize=1,
        env=env,
    )
    output: list[str] = []

    def pump() -> None:
        assert bot.stdout
        for line in bot.stdout:
            line = line.rstrip("\n")
            output.append(line)
            print(f"[bot] {line}", flush=True)

    threading.Thread(target=pump, daemon=True).start()

    def send(command: str) -> None:
        print(f"[driver] bot <- {command}", flush=True)
        assert bot.stdin
        bot.stdin.write(command + "\n")
        bot.stdin.flush()

    try:
        deadline = time.time() + args.seconds
        spawned = False
        sent = False
        while time.time() < deadline:
            if not spawned and any(line.startswith("BOT_SPAWNED") for line in output):
                spawned = True
                print("[driver] owner online", flush=True)
                time.sleep(2.0)
                send(SUMMON)
                sent = True
            if sent:
                text = log_path.read_text(encoding="utf-8", errors="replace")
                if "[strata] task_finished" in text and "status=done" in text:
                    print("[driver] PROBE_COMPLETED", flush=True)
                    for line in text.splitlines():
                        if "[strata]" in line:
                            print(line, flush=True)
                    return 0
            time.sleep(0.5)
        print("[driver] TIMEOUT waiting for the probe cycle", flush=True)
        text = log_path.read_text(encoding="utf-8", errors="replace")
        for line in text.splitlines():
            if "[strata]" in line or "numen" in line.lower():
                print(line, flush=True)
        return 1
    finally:
        try:
            send("__quit__")
            bot.wait(timeout=15)
        except Exception:
            bot.kill()


if __name__ == "__main__":
    sys.exit(main())
