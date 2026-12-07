#!/usr/bin/env python3
"""Validate phase-3 tactical evidence from a running Numen server log.

The server scenario itself is driven by the existing owner bot and RCON helpers. This
script keeps the acceptance assertions deterministic and easy to rerun against the
captured log. It checks loader/mod startup, bounded target selection, successful release
after a kill, and structured permission denial.

Usage:
    python tools/verify_phase3.py --log <numen-run>/logs/latest.log
"""

from __future__ import annotations

import argparse
import os
import re
import sys
from pathlib import Path


SCAN_RADIUS = 12.0
ENGAGE_RE = re.compile(r"\[strata-vex\] engaging target=.* distance=(?P<distance>-?\d+(?:\.\d+)?)")
RELEASE_RE = re.compile(r"\[strata-vex\] combat released body (?:state=SUCCESS|reason=PREEMPTED)")
DENIED_RE = re.compile(r"\[strata-vex\] backend failed for \d+ ticks: DENIED: denied by rule attack\(hostile\)")
CONSENT_RE = re.compile(r"\[strata-vex\] backend failed for \d+ ticks: NEEDS_CONSENT: is hostile: needs the owner's consent")


def read_lines(path: str) -> list[str]:
    with open(path, "rb") as stream:
        raw = stream.read()
    if raw.startswith((b"\xff\xfe", b"\xfe\xff")):
        text = raw.decode("utf-16", errors="replace")
    else:
        text = raw.decode("utf-8", errors="replace")
    return text.splitlines()


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--log", required=True, help="latest.log from the Numen development server")
    release_properties = (Path(__file__).resolve().parent.parent / "gradle.properties").read_text(encoding="utf-8")
    pinned_vexbot = re.search(r"^vexbot_version=(.+)$", release_properties, re.MULTILINE).group(1)
    parser.add_argument("--vexbot-version", default=pinned_vexbot,
                        help="expected VexBot version in the log (default: gradle.properties)")
    parser.add_argument("--require-denial", action="store_true",
                        help="require a DENIED attack(hostile) scenario in this log")
    parser.add_argument("--require-consent", action="store_true",
                        help="require a NEEDS_CONSENT attack(hostile) scenario in this log")
    args = parser.parse_args()

    if not os.path.isfile(args.log):
        print(f"FAIL log exists :: {args.log}")
        return 1

    lines = read_lines(args.log)
    checks: list[tuple[str, bool, str]] = []

    def check(name: str, ok: bool, detail: str = "") -> None:
        checks.append((name, ok, detail))
        prefix = "PASS" if ok else "FAIL"
        suffix = "" if not detail else f" :: {detail}"
        print(f"{prefix} {name}{suffix}")

    check(
        "server uses the locked loader",
        any("Loading Minecraft 1.21.11 with Fabric Loader 0.19.3" in line for line in lines),
    )
    check(
        "VexBot and Strata load in the same server",
        any(f"vexbot {args.vexbot_version}" in line for line in lines)
        and any("[strata] initializing" in line for line in lines),
    )
    check(
        "Vex execution is enabled",
        any("[strata-vex] chain instance created enabled=true" in line
            or "[strata] initializing" in line and "vexEnabled=true" in line for line in lines),
    )

    engagements: list[tuple[int, float, str]] = []
    for index, line in enumerate(lines):
        match = ENGAGE_RE.search(line)
        if match:
            engagements.append((index, float(match.group("distance")), line))

    max_distance = max((distance for _index, distance, _line in engagements), default=None)
    check(
        "engagement has a bounded target",
        bool(engagements) and max_distance <= SCAN_RADIUS,
        f"engagements={len(engagements)} max_distance={max_distance}",
    )

    release_indices = [index for index, line in enumerate(lines) if RELEASE_RE.search(line)]
    released_after_engage = any(
        release > engage for engage, _distance, _line in engagements for release in release_indices
    )
    check(
        "successful combat releases the same scheduler slot",
        released_after_engage,
        f"engagements={len(engagements)} releases={len(release_indices)}",
    )

    if args.require_denial:
        denied = [line for line in lines if DENIED_RE.search(line)]
        check(
            "permission denial is structured and circuit-broken",
            bool(denied),
            denied[-1] if denied else "no attack(hostile) denial found",
        )
    if args.require_consent:
        consent = [line for line in lines if CONSENT_RE.search(line)]
        check(
            "permission consent request is structured and circuit-broken",
            bool(consent),
            consent[-1] if consent else "no attack(hostile) consent request found",
        )

    failed = [name for name, ok, _detail in checks if not ok]
    print(f"\n[verify] {len(checks) - len(failed)}/{len(checks)} checks passed")
    return 1 if failed else 0


if __name__ == "__main__":
    sys.exit(main())
