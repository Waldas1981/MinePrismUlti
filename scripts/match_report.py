#!/usr/bin/env python3
"""Summarise the opt-in local match log (logs/mineprism-matches.jsonl) per config hash.

Usage: python3 scripts/match_report.py [path/to/mineprism-matches.jsonl ...]

Groups sessions by the "config" hash so two settings can be compared on the agent's own measurements
(failed-action rate, reaction medians, failure/recovery log counts). It does not judge which config is "better":
few sessions, different opponents and different maps make small differences meaningless, so the session count
is always printed next to each number. Nothing here changes the mod's configuration.
"""
import json
import statistics
import sys
from collections import defaultdict


def load(paths):
    rows = []
    for p in paths:
        with open(p, encoding="utf-8") as f:
            for n, line in enumerate(f, 1):
                line = line.strip()
                if not line:
                    continue
                try:
                    rows.append(json.loads(line))
                except json.JSONDecodeError as e:
                    print(f"{p}:{n}: skipped ({e})", file=sys.stderr)
    return rows


def main(argv):
    paths = argv[1:] or ["logs/mineprism-matches.jsonl"]
    rows = load(paths)
    if not rows:
        print("no sessions")
        return 0
    groups = defaultdict(list)
    for r in rows:
        groups[r.get("config", "?")].append(r)
    for cfg, rs in sorted(groups.items(), key=lambda kv: -len(kv[1])):
        actions = sum(r.get("actions", 0) for r in rs)
        failures = sum(r.get("failures", 0) for r in rs)
        minutes = sum(r.get("ticks", 0) for r in rs) / 1200.0
        rate = f"{100.0 * failures / actions:.1f}%" if actions else "n/a"
        versions = sorted({f"{r.get('mod')}/{r.get('mc')}" for r in rs})
        print(f"config {cfg}: {len(rs)} session(s), {minutes:.1f} min, versions {', '.join(versions)}")
        print(f"  failed actions {failures}/{actions} ({rate})")
        reactions = defaultdict(list)
        for r in rs:
            for kind, v in (r.get("reaction") or {}).items():
                if v.get("median") is not None:
                    reactions[kind].append(v["median"])
        for kind, meds in sorted(reactions.items()):
            print(f"  reaction {kind}: median of session medians {statistics.median(meds):.1f} ticks "
                  f"(sessions={len(meds)})")
        ends = defaultdict(int)
        for r in rs:
            ends[r.get("end", "?")] += 1
        print("  ended: " + ", ".join(f"{k} x{v}" for k, v in sorted(ends.items(), key=lambda kv: -kv[1])))
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
