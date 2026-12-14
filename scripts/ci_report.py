#!/usr/bin/env python3
"""Summarise a CI step into a short text report (for publish_check.py).

usage: ci_report.py build <build.log> <out>      JUnit XML totals + failures + jar checksum + log tail
       ci_report.py gametest <gametest.log> <out> relevant game-test log lines + screenshot list
"""
import glob
import os
import re
import sys
import xml.etree.ElementTree as ET

kind, log, out = sys.argv[1:4]
lines = [l[:400] for l in open(log, errors="replace").read().splitlines()] if os.path.exists(log) else [f"(no {log})"]
rep = []
if kind == "build":
    total = fail = err = skip = 0
    failures = []
    for f in sorted(glob.glob("build/test-results/test/*.xml")):
        r = ET.parse(f).getroot()
        total += int(r.get("tests", 0)); fail += int(r.get("failures", 0))
        err += int(r.get("errors", 0)); skip += int(r.get("skipped", 0))
        for tc in r.iter("testcase"):
            for bad in list(tc.findall("failure")) + list(tc.findall("error")):
                failures.append(f"{tc.get('classname')}.{tc.get('name')}: {(bad.get('message') or '')[:300]}")
    rep.append(f"JUnit: tests={total} failures={fail} errors={err} skipped={skip}")
    for f in sorted(glob.glob("build/test-results/test/*.xml")):
        r = ET.parse(f).getroot()
        rep.append(f"  {r.get('name')}: {r.get('tests')} tests, {r.get('failures')} failures, {r.get('errors')} errors, {r.get('time')} s")
    rep += failures
    if os.path.exists("build/mineprism-bench.txt"):  # written by BenchmarkTest (machine-dependent numbers)
        rep.append("---- core benchmarks (CI runner) ----")
        rep += open("build/mineprism-bench.txt").read().splitlines()
    for s in sorted(glob.glob("build/libs/*.sha256")):
        rep.append("jar sha256: " + open(s).read().strip())
    rep.append("---- gradle log tail ----")
    rep += lines[-80:]
else:
    pat = re.compile(r"MinePrism gametest|GLX|backend|MinePrism|GameTest|gametest|AssertionError|Exception|screenshot|FAILED|BUILD|Took|Loading Minecraft|mineprism", re.I)
    sel = [l for l in lines if pat.search(l)]
    rep.append(f"relevant lines: {len(sel)} of {len(lines)}")
    rep += sel[-400:]
    rep.append("---- screenshots ----")
    rep += sorted(glob.glob("build/run/**/*.png", recursive=True) + glob.glob("run/screenshots/*.png")) or ["(none found)"]
    rep.append("---- log tail ----")
    rep += lines[-60:]
open(out, "w").write("\n".join(rep) + "\n")
print("\n".join(rep[:40]))
