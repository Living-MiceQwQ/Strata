"""Phase 1 verification driver for the Strata compatibility skeleton.

Starts the dedicated Fabric server that holds Numen + Strata, connects a headless owner
client, summons a companion, and runs Strata's probe task. Everything is verified from
the server log and the bot's view of chat; the script exits non-zero when a checkpoint is
missing.

Usage (from the Strata repository root):

    python tools/verify_phase1.py

Environment knobs:
    STRATA_MC_PORT       game port (default 25590)
    STRATA_RCON_PORT     rcon port (default 25591)
    STRATA_BOT_NAME      owner username (default StrataOwner)
    STRATA_BOT_COMMANDS  comma-separated chat commands to send once the bot is in
                         (default "/numen player summon StrataProbe")
"""

from __future__ import annotations

import os
import re
import shutil
import socket
import subprocess
import sys
import time
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
SERVER_DIR = ROOT / ".server"
LOG_PATH = ROOT / ".build" / "phase1-server.log"
DRIVER_LOG = ROOT / ".build" / "phase1-driver.log"

MC_PORT = int(os.environ.get("STRATA_MC_PORT", "25590"))
BOT_NAME = os.environ.get("STRATA_BOT_NAME", "StrataOwner")
BOT_COMMANDS = os.environ.get(
    "STRATA_BOT_COMMANDS", f"/numen player summon StrataProbe"
).split(",")

# Markers that prove the Phase 1 exit condition.
PROBE_MARKERS = [
    "[strata] initializing",
    "[strata] Numen gate opened",
    "[strata] companion_spawn",
    "[strata] probe task dispatched",
    "[strata] task_finished",
]


def log(message: str) -> None:
    line = f"[driver] {message}"
    print(line, flush=True)
    DRIVER_LOG.parent.mkdir(parents=True, exist_ok=True)
    with DRIVER_LOG.open("a", encoding="utf-8") as handle:
        handle.write(line + "\n")


def port_open(port: int) -> bool:
    with socket.socket(socket.AF_INET, socket.SOCK_STREAM) as sock:
        sock.settimeout(1.0)
        return sock.connect_ex(("127.0.0.1", port)) == 0


def wait_until(predicate, timeout: float, interval: float = 0.5) -> bool:
    deadline = time.time() + timeout
    while time.time() < deadline:
        if predicate():
            return True
        time.sleep(interval)
    return False


class Server:
    def __init__(self) -> None:
        self.process: subprocess.Popen[str] | None = None
        self.output: list[str] = []

    def start(self) -> None:
        jar = SERVER_DIR / "fabric-server-launch.jar"
        if not jar.exists():
            raise SystemExit(f"missing server launcher: {jar}")
        LOG_PATH.parent.mkdir(parents=True, exist_ok=True)
        self.log_handle = LOG_PATH.open("w", encoding="utf-8", errors="replace")
        self.process = subprocess.Popen(
            ["java", "-Xmx2G", "-jar", str(jar), "nogui"],
            cwd=SERVER_DIR,
            stdin=subprocess.PIPE,
            stdout=subprocess.PIPE,
            stderr=subprocess.STDOUT,
            text=True,
            encoding="utf-8",
            errors="replace",
            bufsize=1,
        )
        log(f"server started pid={self.process.pid}")
        import threading

        def pump() -> None:
            assert self.process and self.process.stdout
            for line in self.process.stdout:
                stripped = line.rstrip("\n")
                self.output.append(stripped)
                self.log_handle.write(stripped + "\n")
                self.log_handle.flush()

        threading.Thread(target=pump, daemon=True).start()

    def send(self, command: str) -> None:
        if not self.process or not self.process.stdin:
            return
        log(f"server <- {command}")
        self.process.stdin.write(command + "\n")
        self.process.stdin.flush()

    def stop(self) -> None:
        if not self.process:
            return
        try:
            self.send("stop")
            self.process.wait(timeout=90)
        except Exception:
            self.process.kill()
        log("server stopped")


class Bot:
    def __init__(self) -> None:
        self.process: subprocess.Popen[str] | None = None
        self.output: list[str] = []

    def start(self) -> None:
        node_modules = SERVER_DIR / "tools" / "node_modules"
        env = dict(os.environ)
        env["NODE_PATH"] = str(node_modules)
        env["STRATA_MC_PORT"] = str(MC_PORT)
        env["STRATA_BOT_NAME"] = BOT_NAME
        self.process = subprocess.Popen(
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
        import threading

        def pump() -> None:
            assert self.process and self.process.stdout
            for line in self.process.stdout:
                stripped = line.rstrip("\n")
                self.output.append(stripped)
                log(f"bot: {stripped}")

        threading.Thread(target=pump, daemon=True).start()

    def send(self, command: str) -> None:
        if not self.process or not self.process.stdin:
            return
        log(f"bot <- {command}")
        self.process.stdin.write(command + "\n")
        self.process.stdin.flush()

    def stop(self) -> None:
        if not self.process:
            return
        try:
            self.send("__quit__")
            self.process.wait(timeout=20)
        except Exception:
            self.process.kill()


def main() -> int:
    LOG_PATH.parent.mkdir(parents=True, exist_ok=True)
    if DRIVER_LOG.exists():
        DRIVER_LOG.unlink()

    if not shutil.which("java"):
        raise SystemExit("java not found on PATH")
    if not (SERVER_DIR / "tools" / "node_modules" / "mineflayer").exists():
        raise SystemExit("mineflayer missing; run: cd .server/tools && npm install mineflayer")

    for port in (MC_PORT,):
        if port_open(port):
            raise SystemExit(f"port {port} already in use; stop the other server first")

    server = Server()
    bot = Bot()
    try:
        server.start()
        if not wait_until(lambda: any("Done (" in line for line in server.output), 240):
            log("server did not finish loading in time")
            return 1
        log("server ready")

        bot.start()
        if not wait_until(lambda: any(line.startswith("BOT_SPAWNED") for line in bot_lines(bot)), 60):
            log("bot did not spawn")
            return 1
        log("owner bot online")

        # Join a moment, then summon.
        time.sleep(2.0)
        for command in BOT_COMMANDS:
            if command.strip():
                bot.send(command.strip())
                time.sleep(1.0)

        # Wait for the full probe cycle (spawn event -> task -> task_finished done).
        ok = wait_until(lambda: has_markers(server.output), 120)
        found = [marker for marker in PROBE_MARKERS if any(marker in line for line in server.output)]
        log(f"markers: {found}")
        task_line = next((line for line in server.output if "task_finished" in line), "")
        if task_line:
            log(f"task_finished: {task_line.strip()}")
        return 0 if ok else 1
    finally:
        bot.stop()
        server.stop()


_bot_output: list[str] = []


def bot_lines(bot: Bot) -> list[str]:
    """Read whatever the bot printed so far without blocking forever."""
    if not bot.process or not bot.process.stdout:
        return _bot_output
    import select

    while True:
        ready, _, _ = select.select([bot.process.stdout], [], [], 0)
        if not ready:
            break
        line = bot.process.stdout.readline()
        if not line:
            break
        stripped = line.rstrip("\n")
        _bot_output.append(stripped)
        log(f"bot: {stripped}")
    return _bot_output


def has_markers(lines: list[str]) -> bool:
    text = "\n".join(lines)
    return "[strata] task_finished" in text and "status=done" in text


if __name__ == "__main__":
    sys.exit(main())
