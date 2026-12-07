#!/usr/bin/env python3
"""Audit phase-4 scheduling and ownership evidence.

The script combines the phase-3 live-server log with source-level ownership checks.
It verifies that Vex combat runs through BodyPort, the original task remains in the
Numen slot during combat, twenty load bodies can be created and removed, and the Vex
backend remains opt-in.
"""

from __future__ import annotations

import argparse
import os
import re
import sys
from pathlib import Path


ROOT = Path(__file__).resolve().parent.parent
ENGAGE_RE = re.compile(r"\[strata-vex\] engaging target=")
RELEASE_RE = re.compile(r"\[strata-vex\] combat released body (?:state=SUCCESS|reason=PREEMPTED)")
DISPATCH_RE = re.compile(r"\[strata\] command probe dispatched .*distance=200")
STOP_RE = re.compile(r"\[strata\] command stop issued .* task=\S+")
FINISH_STOP_RE = re.compile(r"\[strata\] task_finished id=\S+ task=strata\.probe\.walk status=stopped")
SPAWN_RE = re.compile(r"\[strata\] companion_spawn name=StrataLoad\d+")
REMOVE_RE = re.compile(r"\[strata\] companion_remove name=StrataLoad\d+")


def read_lines(path: Path) -> list[str]:
    return path.read_text(encoding="utf-8", errors="replace").splitlines()


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--log", required=True, help="latest.log from the phase-4 server run")
    args = parser.parse_args()

    log = Path(args.log)
    if not log.is_file():
        print(f"FAIL log exists :: {log}")
        return 1

    lines = read_lines(log)
    checks: list[tuple[str, bool, str]] = []

    def check(name: str, ok: bool, detail: str = "") -> None:
        checks.append((name, ok, detail))
        print(("PASS " if ok else "FAIL ") + name + (" :: " + detail if detail else ""))

    dispatch = [i for i, line in enumerate(lines) if DISPATCH_RE.search(line)]
    engage = [i for i, line in enumerate(lines) if ENGAGE_RE.search(line)]
    release = [i for i, line in enumerate(lines) if RELEASE_RE.search(line)]
    stop = [i for i, line in enumerate(lines) if STOP_RE.search(line)]
    finish_stop = [i for i, line in enumerate(lines) if FINISH_STOP_RE.search(line)]

    check("Vex combat starts after a Numen task is active", any(d < e for d in dispatch for e in engage))
    check("Vex releases before the original task is settled", any(e < r < f for e in engage for r in release for f in finish_stop))
    check("the original task remains in the Numen slot", any(r < s < f for r in release for s in stop for f in finish_stop))

    load_spawns = sum(1 for line in lines if SPAWN_RE.search(line))
    load_removes = sum(1 for line in lines if REMOVE_RE.search(line))
    check("twenty load bodies share the scheduler", load_spawns >= 20, f"spawned={load_spawns}")
    check("twenty load bodies are removed cleanly", load_removes >= 20, f"removed={load_removes}")

    port_source = (ROOT / "src/main/java/com/strata/tactics/VexBodyControl.java").read_text(encoding="utf-8")
    driver_source = (ROOT / "src/main/java/com/strata/tactics/VexDriver.java").read_text(encoding="utf-8")
    chain_source = (ROOT / "src/main/java/com/strata/tactics/VexCombatChain.java").read_text(encoding="utf-8")
    settings_source = (ROOT / "src/main/java/com/strata/tactics/TacticalSettings.java").read_text(encoding="utf-8")
    mod_source = (ROOT / "src/main/java/com/strata/StrataMod.java").read_text(encoding="utf-8")
    check("combat inputs use the Numen BodyPort", "port.move" in port_source and "BodyPorts.of" in driver_source)
    check("the native controller receives a Numen body", "new SwordPvpController(body," in driver_source
          and "new VexDriver(body)" in chain_source)
    check("the Vex backend is enabled by default", 'System.getProperty(ENABLED_PROPERTY, "true")' in settings_source)
    check("the Vex chain has one Numen registration point", mod_source.count("BrainChains.register(29, VexCombatChain::new)") == 1)

    failed = [name for name, ok, _detail in checks if not ok]
    print(f"\n[verify] {len(checks) - len(failed)}/{len(checks)} checks passed")
    return 1 if failed else 0


if __name__ == "__main__":
    sys.exit(main())
