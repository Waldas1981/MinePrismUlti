#!/usr/bin/env python3
"""Print the tail of a log file as a single GitHub Actions error annotation.

usage: annotate_tail.py <title> <file> [lines]
Annotations are readable through the REST API (check-run annotations), unlike raw logs.
"""
import sys

title, path = sys.argv[1], sys.argv[2]
n = int(sys.argv[3]) if len(sys.argv) > 3 else 60
try:
    lines = open(path, errors="replace").read().splitlines()[-n:]
except OSError as e:
    lines = [f"cannot read {path}: {e}"]
msg = "\n".join(lines)[-30000:]
msg = msg.replace("%", "%25").replace("\r", "%0D").replace("\n", "%0A")
print(f"::error title={title}::{msg}")
