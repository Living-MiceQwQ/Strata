#!/usr/bin/env python3
"""Run phase-3 live scenarios against the locked Numen development server.

The driver keeps the owner connection, RCON actions, and log markers in one process so
the combat target is injected while the original task is still running. It verifies
task retention across a Vex reflex and samples the server tick cost with twenty fresh
companions.
"""

from __future__ import annotations

import os
import re
import socket
import struct
import subprocess
import sys
import threading
import time
from pathlib import Path


ROOT = Path(__file__).resolve().parent.parent
BOT_SCRIPT = ROOT / "tools" / "mc_owner_bot.js"
BOT_TOOLS = ROOT / ".server" / "tools"
DEFAULT_LOG = ROOT.parent / "minecraft-numen-audit" / "numen" / "fabric" / "runs" / "server" / "logs" / "latest.log"
LOG = Path(os.environ.get("STRATA_SERVER_LOG", DEFAULT_LOG))
RCON_HOST = "127.0.0.1"
RCON_PORT = 25591
RCON_PASSWORD = "strata"
COMPANION = "StrataProbe"


def rcon(command: str) -> str:
    with socket.create_connection((RCON_HOST, RCON_PORT), timeout=10) as sock:
        def send(packet_id: int, kind: int, body: str) -> None:
            payload = struct.pack("<ii", packet_id, kind) + body.encode() + b"\x00\x00"
            sock.sendall(struct.pack("<i", len(payload)) + payload)

        def recv() -> str:
            raw = sock.recv(4)
            if len(raw) < 4:
                return ""
            length = struct.unpack("<i", raw)[0]
            data = b""
            while len(data) < length:
                chunk = sock.recv(length - len(data))
                if not chunk:
                    break
                data += chunk
            return data[8:-2].decode(errors="replace")

        send(1, 3, RCON_PASSWORD)
        recv()
        send(2, 2, command)
        return recv()


def log_lines() -> list[str]:
    raw = LOG.read_bytes()
    return raw.decode("utf-8", errors="replace").splitlines()


def body_position() -> tuple[float, float, float]:
    raw = rcon(f"data get entity {COMPANION} Pos")
    body = raw.split("[", 1)[1].split("]", 1)[0]
    return tuple(float(value.replace("d", "")) for value in body.split(","))


class Owner:
    def __init__(self) -> None:
        env = dict(os.environ)
        env["NODE_PATH"] = str(BOT_TOOLS / "node_modules")
        env["STRATA_MC_PORT"] = "25590"
        env["STRATA_BOT_NAME"] = "StrataOwner"
        self.process = subprocess.Popen(
            ["node", str(BOT_SCRIPT)],
            stdin=subprocess.PIPE,
            stdout=subprocess.PIPE,
            stderr=subprocess.STDOUT,
            text=True,
            encoding="utf-8",
            errors="replace",
            bufsize=1,
            env=env,
        )
        self.lines: list[str] = []
        self.spawned = threading.Event()
        assert self.process.stdout

        def pump() -> None:
            for line in self.process.stdout:
                line = line.rstrip("\n")
                self.lines.append(line)
                print(line, flush=True)
                if line.startswith("BOT_SPAWNED"):
                    self.spawned.set()

        threading.Thread(target=pump, daemon=True).start()
        if not self.spawned.wait(timeout=45):
            raise RuntimeError("owner bot did not join the server")

    def command(self, value: str, pause: float = 0.15) -> None:
        if self.process.poll() is not None:
            raise RuntimeError("owner bot disconnected before command: " + value)
        assert self.process.stdin
        self.process.stdin.write(value + "\n")
        self.process.stdin.flush()
        time.sleep(pause)

    def close(self) -> None:
        if self.process.poll() is not None:
            return
        assert self.process.stdin
        self.process.stdin.write("__quit__\n")
        self.process.stdin.flush()
        try:
            self.process.wait(timeout=15)
        except subprocess.TimeoutExpired:
            self.process.kill()


def wait_for_log(pattern: str, start: int, timeout: float = 15.0) -> tuple[int, str] | None:
    expression = re.compile(pattern)
    deadline = time.time() + timeout
    while time.time() < deadline:
        lines = log_lines()
        for index in range(start, len(lines)):
            if expression.search(lines[index]):
                return index, lines[index]
        time.sleep(0.25)
    return None


def tick_average(text: str) -> float | None:
    match = re.search(r"Average time per tick: ([0-9.]+)ms", text)
    return float(match.group(1)) if match else None


def main() -> int:
    checks: list[tuple[str, bool, str]] = []

    def check(name: str, ok: bool, detail: str = "") -> None:
        checks.append((name, ok, detail))
        print(("PASS " if ok else "FAIL ") + name + (" :: " + detail if detail else ""), flush=True)

    owner = Owner()
    try:
        for name in [f"StrataLoad{i:02d}" for i in range(1, 21)]:
            owner.command(f"/numen player despawn {name}", pause=1.5)
        owner.command(f"/numen player summon {COMPANION}", pause=1.5)
        time.sleep(2)
        # Clean body and world state before the same-tick recovery scenario.
        owner.command("/numen permission rules reset")
        owner.command("/numen strata stop")
        for command in (
            "gamerule minecraft:spawn_mobs false",
            "difficulty normal",
            "kill @e[type=minecraft:zombie]",
            "kill @e[type=minecraft:skeleton]",
            "kill @e[type=minecraft:creeper]",
            "kill @e[type=minecraft:spider]",
            "kill @e[type=minecraft:slime]",
            f"tp {COMPANION} 0 -59 0",
            f"give {COMPANION} minecraft:iron_sword",
        ):
            rcon(command)

        before = len(log_lines())
        owner.command("/numen strata probe long")
        time.sleep(0.8)
        x, y, z = body_position()
        for offset in (2.0, 2.5, 3.0):
            rcon(
                f"summon minecraft:zombie {x + offset:.2f} {y:.2f} {z:.2f} "
                "{PersistenceRequired:1b}"
            )
        rcon(
            "execute as @e[type=minecraft:zombie,sort=nearest,limit=1] "
            "run damage StrataProbe 1 minecraft:mob_attack by @s"
        )

        engaged = wait_for_log(r"\[strata-vex\] engaging target=Zombie", before, 12)
        released = wait_for_log(r"\[strata-vex\] combat released body state=SUCCESS", before, 12)
        check("combat reflex preempted the long task", engaged is not None, str(engaged))
        check("combat reflex released the body", released is not None, str(released))

        stop_marker = len(log_lines())
        owner.command("/numen strata stop")
        stopped = wait_for_log(r"task_finished id=\S+ task=strata\.probe\.walk status=stopped", stop_marker, 15)
        check("the original long task remained resumable after combat", stopped is not None, str(stopped))

        # Pressure sample. The bodies receive the normal spawn probe and share one scheduler thread.
        for command in (
            "kill @e[type=minecraft:zombie]",
            "kill @e[type=minecraft:skeleton]",
            "kill @e[type=minecraft:creeper]",
            "kill @e[type=minecraft:spider]",
        ):
            rcon(command)
        rcon(f"tp {COMPANION} 0 -59 0")
        baseline_text = rcon("tick query")
        baseline = tick_average(baseline_text)
        names = [f"StrataLoad{i:02d}" for i in range(1, 21)]
        for name in names:
            owner.command(f"/numen player despawn {name}", pause=1.5)
        for name in names:
            owner.command(f"/numen player summon {name}", pause=1.5)
        time.sleep(5)
        loaded_text = rcon("tick query")
        loaded = tick_average(loaded_text)
        delta = None if baseline is None or loaded is None else loaded - baseline
        check(
            "20-agent tick sample stayed within the 5 ms budget",
            delta is not None and delta <= 5.0,
            f"baseline={baseline}ms loaded={loaded}ms delta={delta}ms",
        )
        for name in names:
            owner.command(f"/numen player despawn {name}", pause=1.5)

    finally:
        owner.close()

    failed = [name for name, ok, _detail in checks if not ok]
    print(f"\n[verify] {len(checks) - len(failed)}/{len(checks)} checks passed")
    return 1 if failed else 0


if __name__ == "__main__":
    sys.exit(main())
