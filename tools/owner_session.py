"""Run a headless owner session: connect, send commands, print chat, exit.

Used to drive the verification server by hand (summon, issue tokens, speak to the
companion). The bot script already relays stdin to chat; this wrapper makes that
scriptable in one shot.

Usage:
    python tools/owner_session.py --seconds 25 "/numen player summon StrataProbe" "/numen token create brain all"

Then copy the token that appears in the output into STRATA_MCP_TOKEN.
"""

from __future__ import annotations

import argparse
import os
import subprocess
import sys
import threading
import time
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
TOOLS = ROOT / ".server" / "tools"


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--seconds", type=float, default=25.0)
    parser.add_argument("--delay", type=float, default=2.0, help="seconds between commands")
    parser.add_argument("--initial-delay", type=float, default=2.0,
                        help="seconds to wait after the bot joins before the first command")
    parser.add_argument("commands", nargs="*")
    args = parser.parse_args()

    env = dict(os.environ)
    env["NODE_PATH"] = str(TOOLS / "node_modules")
    env.setdefault("STRATA_MC_PORT", "25590")
    env.setdefault("STRATA_BOT_NAME", "StrataOwner")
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
    online = threading.Event()

    def pump() -> None:
        assert bot.stdout
        for line in bot.stdout:
            line = line.rstrip("\n")
            print(line, flush=True)
            if line.startswith("BOT_SPAWNED"):
                online.set()

    threading.Thread(target=pump, daemon=True).start()
    if not online.wait(timeout=45):
        print("[driver] bot did not spawn", flush=True)
        bot.kill()
        return 1
    time.sleep(max(0.0, args.initial_delay))
    for command in args.commands:
        print(f"[driver] -> {command}", flush=True)
        assert bot.stdin
        bot.stdin.write(command + "\n")
        bot.stdin.flush()
        time.sleep(args.delay)
    time.sleep(max(0.0, args.seconds - args.delay * len(args.commands)))
    try:
        assert bot.stdin
        bot.stdin.write("__quit__\n")
        bot.stdin.flush()
        bot.wait(timeout=15)
    except Exception:
        bot.kill()
    return 0


if __name__ == "__main__":
    sys.exit(main())
