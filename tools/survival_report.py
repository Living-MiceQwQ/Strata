"""Count only server-side events. Pass the matching companion chat with --chat."""
import argparse
import gzip
import json
import re
from collections import Counter
from pathlib import Path


def report(path, chat=None):
    read = gzip.open if path.suffix == ".gz" else open
    events = Counter()
    replies = Counter()
    times = []
    with read(path, "rt", encoding="utf-8", errors="replace") as stream:
        for line in stream:
            if "[Server thread/" not in line:
                continue
            if "[strata] companion_death " in line:
                events["deaths"] += 1
            if "[strata] task_finished id=" in line:
                status = re.search(r" status=(\w+)", line)
                if status:
                    replies[status[1]] += 1
                if "timed out after" in line:
                    events["navigation_timeouts"] += 1
                for label in ("route_loop", "dangerous_route", "insufficient_air", "movement_blocked"):
                    if label + ":" in line:
                        events[label] += 1
            if "[strata-retreat]" in line:
                events["retreat_transitions"] += 1
                if " -> safe " in line:
                    events["disengaged"] += 1
                if " -> cornered " in line:
                    events["cornered"] += 1
                if re.search(r"\] (?:safe|idle|) -> (?:numen|breakout|cornered) ", line):
                    events["retreats"] += 1
            if "[strata-breath]" in line:
                events["air_rescues"] += 1
            if "[numen-path]" in line and "憋不住气" in line:
                events["air_rejections"] += 1
            if "[numen-path]" in line:
                duration = re.search(r"主线程这一刻寻路用了 ([0-9.]+)ms", line)
                if duration:
                    times.append(float(duration[1]))
    result = {k: events[k] for k in ("deaths", "navigation_timeouts", "air_rescues", "air_rejections",
              "dangerous_route", "route_loop", "insufficient_air", "movement_blocked")}
    result.update(tasks=dict(replies), path_over_50ms=sum(t >= 50 for t in times),
                  path_over_200ms=sum(t >= 200 for t in times), max_logged_ms=max(times, default=None),
                  retreat_starts=events["retreats"] or None, disengaged=events["disengaged"] if events["retreats"] else None,
                  disengagement_rate=events["disengaged"]/events["retreats"] if events["retreats"] else None)
    if chat:
        with open(chat, encoding="utf-8") as stream:
            messages = [json.loads(line) for line in stream if line.strip()]
        tools = [j.get("content", "") for j in messages if j.get("role") == "tool"]
        result.update(tool_errors=sum('"success":false' in x for x in tools),
                      urgent_interruptions=sum("an urgent " in x and "event arrived" in x for x in tools),
                      clearance_interruptions=sum("an urgent strata_clearance_tool" in x for x in tools),
                      wait_timeouts=sum("timeout — still not ready" in x for x in tools))
    return result


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("log", type=Path)
    parser.add_argument("--chat", type=Path)
    args = parser.parse_args()
    print(json.dumps(report(args.log, args.chat), indent=2))
