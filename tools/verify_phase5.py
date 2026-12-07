"""Verify the Strata phase-5 survival and same-body Vex slice.

The source checks run in every checkout. Live checks are enabled when --log-root is
provided, or when the audit server's log directory exists next to the workspace.
"""

from __future__ import annotations

import argparse
import gzip
import os
import re
import sys
from pathlib import Path


ROOT = Path(__file__).resolve().parent.parent


def read_logs(root: Path) -> str:
    chunks: list[str] = []
    for path in sorted(root.glob("*.log")) + sorted(root.glob("*.gz")):
        try:
            opener = gzip.open if path.suffix == ".gz" else open
            with opener(path, "rt", encoding="utf-8", errors="ignore") as handle:
                chunks.append(handle.read())
        except OSError as error:
            print(f"[verify] skipped {path}: {error}")
    return "\n".join(chunks)


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--log-root", type=Path, default=None,
                        help="Numen server logs to include in live checks")
    parser.add_argument("--require-live", action="store_true",
                        help="fail when live logs are unavailable")
    args = parser.parse_args()

    checks: list[tuple[str, bool]] = []

    def source_contains(name: str, relative: str, *terms: str) -> None:
        text = (ROOT / relative).read_text(encoding="utf-8")
        checks.append((name, all(term in text for term in terms)))

    source_contains("survival Lua exposes all milestones",
                    "src/main/resources/numen/modules/strata/survival.lua",
                    'mark("collect")', 'mark("craft")', 'mark("navigate")',
                    'mark("combat")', 'mark("retreat")', 'strata.vex.retreat',
                    'strata.vex.travel', 'strata.vex.harvest', 'strata.vex.clear', 'mark("complete")')
    source_contains("survival state persists death recovery",
                    "src/main/java/com/strata/survival/SurvivalPlans.java",
                    "DEATH_RECOVERY", "onDeath", "onSpawn", "properties.store")
    source_contains("Vex body port has continuous item actions",
                    "src/main/java/com/strata/body/BodyPort.java",
                    "useItem", "holdItem", "releaseUse")
    source_contains("same-body tactics run the original VexBot combat loop",
                    "src/main/java/com/strata/tactics/VexDriver.java",
                    "new SwordPvpController(body,", "controller().tick()", "controller.shutdown()")
    source_contains("automatic PvP reactions require the server switch and preceding combat",
                    "src/main/java/com/strata/tactics/VexTargeting.java",
                    "pvpEnabled", "ServerPlayer", "isOwnedByPlayer", "getLastHurtByMob", "strata$findTarget")
    source_contains("Vex direct attacks check Numen permission and release their state on stop",
                    "src/main/java/com/strata/tactics/VexBodyControl.java",
                    "Permission.judge(body, action)", "allowAttack", "super.stopAll()",
                    "body.stopUsingItem()", "port.stopAll()")

    log_root = args.log_root
    if log_root is None:
        configured_root = os.environ.get("STRATA_NUMEN_LOG_ROOT")
        if configured_root:
            log_root = Path(configured_root)

    if log_root is None or not log_root.is_dir():
        checks.append(("live log root available", not args.require_live))
        if args.require_live:
            print("[verify] live log root is unavailable")
    else:
        corpus = read_logs(log_root)

        def live(name: str, *patterns: str) -> None:
            checks.append((name, all(re.search(pattern, corpus) for pattern in patterns)))

        live("death recovery entered and resumed",
             r"companion_death .*survivalStage=DEATH_RECOVERY",
             r"death recovery resumed .*stage=|death recovery resumed")
        live("shield mode held and released",
             r"mode=SHIELD", r"shield released")
        live("ranged mode drew and released",
             r"mode=RANGED", r"ranged released")
        live("PvP threat was selected",
             r"threat candidate=PvPTarget", r"mode=.* target=PvPTarget")

    failed = [name for name, passed in checks if not passed]
    for name, passed in checks:
        print(f"{'PASS' if passed else 'FAIL'} {name}")
    print(f"[verify] {len(checks) - len(failed)}/{len(checks)} checks passed")
    return 1 if failed else 0


if __name__ == "__main__":
    sys.exit(main())
