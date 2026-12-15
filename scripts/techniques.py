#!/usr/bin/env python3
"""Technique catalogue tool (docs/techniques/catalogue.json).

  python3 scripts/techniques.py search <words...>     ranked search over names, aliases and summaries
  python3 scripts/techniques.py list [--status S] [--category C]
  python3 scripts/techniques.py show <id-or-alias>
  python3 scripts/techniques.py add --name "Name" --category CAT [--alias A ...] [--note "..."]
                                                      adds an unresolved, catalogued entry (room for new techniques)
  python3 scripts/techniques.py validate              structural checks (code/test references are checked by the
                                                      JUnit test TechniqueCatalogTest, which reads the real sources)
  python3 scripts/techniques.py md                    regenerate docs/techniques/catalogue.md

Offline, standard library only. The mod bundles this file (assets/mineprism/catalogue.json) for the in-game
Techniques tab; it only reads it, never writes it.
"""
import argparse
import json
import os
import re
import sys

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
PATH = os.path.join(ROOT, "docs", "techniques", "catalogue.json")
MD = os.path.join(ROOT, "docs", "techniques", "catalogue.md")
LADDER = ["catalogued", "researched", "mechanic-verified", "implemented", "tested-unit", "tested-client"]
EVIDENCE = ["in-game", "code", "wiki", "community", "hypothesis", "server-specific", "unresolved"]


def load():
    with open(PATH, encoding="utf-8") as f:
        return json.load(f, object_pairs_hook=_no_dupes)


def _no_dupes(pairs):
    d = {}
    for k, v in pairs:
        if k in d:
            raise ValueError("duplicate key " + k)
        d[k] = v
    return d


def save(doc):
    with open(PATH, "w", encoding="utf-8") as f:
        f.write(json.dumps(doc, indent=1, ensure_ascii=False) + "\n")


def norm(s):
    return re.sub(r"[^a-z0-9]+", " ", s.lower()).strip()


def lookup(doc, key):
    k = norm(key)
    for t in doc["techniques"]:
        if norm(t["id"]) == k or norm(t["name"]) == k or k in (norm(a) for a in t.get("aliases", [])):
            return t
    return None


def search(doc, query):
    words = [w for w in norm(query).split(" ") if w]
    out = []
    for t in doc["techniques"]:
        head = norm(" ".join([t["id"], t["name"]] + t.get("aliases", [])))
        hay = norm(" ".join([head, t["category"], " ".join(t.get("kits", [])), t["summary"], t.get("notes", "")]))
        score, ok = 0, True
        for w in words:
            if w in head:
                score += 3
            elif w in hay:
                score += 1
            else:
                ok = False
        if ok and score:
            out.append((-score, t["id"], t))
    return [t for _, _, t in sorted(out, key=lambda x: (x[0], x[1]))]


def validate(doc):
    probs = []
    cats = set(doc["categories"])
    ids = set()
    for t in doc["techniques"]:
        w = t.get("id", "?") + ": "
        if t["id"] in ids:
            probs.append(w + "duplicate id")
        ids.add(t["id"])
        if not re.fullmatch(r"[a-z0-9][a-z0-9-]*", t["id"]):
            probs.append(w + "id must be lower-case-kebab")
        if t["category"] not in cats:
            probs.append(w + "unknown category " + t["category"])
        if t["status"] not in LADDER:
            probs.append(w + "unknown status " + t["status"])
            continue
        if t["evidence"] not in EVIDENCE:
            probs.append(w + "unknown evidence " + t["evidence"])
        lvl = LADDER.index(t["status"])
        impl = t.get("implementation", {})
        if t["evidence"] == "unresolved" and t["status"] != "catalogued":
            probs.append(w + "unresolved evidence allows only catalogued")
        if t["evidence"] != "unresolved" and not t.get("sources"):
            probs.append(w + "needs a source")
        if lvl >= 2 and t["evidence"] not in ("code", "in-game"):
            probs.append(w + "mechanic-verified needs code or in-game evidence")
        if lvl >= 3 and not impl.get("code"):
            probs.append(w + "implemented needs implementation.code")
        if lvl >= 4 and not impl.get("tests"):
            probs.append(w + "tested-unit needs implementation.tests")
        if lvl >= 5 and not impl.get("gametests"):
            probs.append(w + "tested-client needs implementation.gametests")
        if lvl < 3 and impl.get("code"):
            probs.append(w + "lists code below status implemented")
        kind = t.get("kind", "technique")
        if kind not in ("technique", "claim"):
            probs.append(w + "kind must be technique or claim")
        if kind == "claim":
            if t.get("verdict") not in ("true", "false", "partly", "unverified"):
                probs.append(w + "a claim needs verdict true/false/partly/unverified")
            if t.get("toggle"):
                probs.append(w + "a claim cannot have a switch")
            if lvl >= 3:
                probs.append(w + "a claim cannot be implemented")
        elif t.get("verdict"):
            probs.append(w + "only claims carry a verdict")
        if t.get("ambiguous") and len(t.get("meanings", [])) < 2:
            probs.append(w + "ambiguous needs two meanings")
        if impl.get("gametests"):
            # Same rule as TechniqueCatalog.validate: each label must occur in the game test source.
            gt_path = os.path.join(ROOT, "src/gametest/java/io/github/waldas1981/mineprism/gametest/MinePrismClientGameTest.java")
            gt = open(gt_path, encoding="utf-8").read() if os.path.isfile(gt_path) else ""
            for label in impl["gametests"]:
                if label not in gt:
                    probs.append(w + "game test step '%s' not found" % label)
    return probs


def line(t):
    flag = " [ambiguous]" if t.get("ambiguous") else ""
    pol = "" if t.get("policy", "allowed") == "allowed" else " (" + t["policy"] + ")"
    return "%-28s %-17s %-18s %s%s%s" % (t["id"], t["status"], t["category"], t["name"], flag, pol)


def markdown(doc):
    ts = doc["techniques"]
    counts = {s: sum(1 for t in ts if t["status"] == s) for s in LADDER}
    out = ["# Technique catalogue", "",
           "Generated from `catalogue.json` by `python3 scripts/techniques.py md`; do not edit by hand.", "",
           "**Status ladder:** catalogued → researched → mechanic-verified → implemented → tested-unit → tested-client. "
           "Only *implemented* and above are features; the JUnit test `TechniqueCatalogTest` checks that the code, unit "
           "tests and game-test steps named for those entries exist.", "",
           "**Sources:** `probe:N` = API probe round N against the 26.3 sources (see `docs/research/api-notes-26.3.md`); "
           "https links are pages read during research; `docs/...` points at this repository.", "",
           "| Status | Entries |", "|---|---|"]
    out += ["| %s | %d |" % (s, counts[s]) for s in LADDER]
    out += ["| **total** | **%d** |" % len(ts), ""]
    for cat in doc["categories"]:
        items = [t for t in ts if t["category"] == cat]
        if not items:
            continue
        out += ["## " + cat, "", "| Technique | Status | Evidence / confidence | Summary |", "|---|---|---|---|"]
        for t in items:
            name = t["name"] + (" *(ambiguous)*" if t.get("ambiguous") else "")
            if t.get("kind") == "claim":
                name += " *(fact check: " + t["verdict"] + ")*"
            if t.get("policy", "allowed") != "allowed":
                name += " *(" + t["policy"] + ")*"
            summ = t["summary"].replace("|", "\\|")
            if t.get("ambiguous"):
                summ += " Meanings: " + "; ".join(t["meanings"]).replace("|", "\\|")
            if t.get("notes"):
                summ += " — " + t["notes"].replace("|", "\\|")
            if t.get("combos"):
                summ += " <br>Combos: " + "; ".join(t["combos"]).replace("|", "\\|")
            if t.get("toggle"):
                summ += " <br>Switch: `" + t["toggle"] + "`"
            out.append("| %s | %s | %s / %s | %s |" % (name, t["status"], t["evidence"], t["confidence"], summ))
        out.append("")
    return "\n".join(out)


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    sub = ap.add_subparsers(dest="cmd", required=True)
    s = sub.add_parser("search"); s.add_argument("words", nargs="+")
    l = sub.add_parser("list"); l.add_argument("--status"); l.add_argument("--category")
    sh = sub.add_parser("show"); sh.add_argument("key")
    a = sub.add_parser("add"); a.add_argument("--name", required=True); a.add_argument("--category", required=True)
    a.add_argument("--alias", action="append", default=[]); a.add_argument("--note", default="")
    sub.add_parser("validate"); sub.add_parser("md")
    ns = ap.parse_args()
    doc = load()
    if ns.cmd == "search":
        for t in search(doc, " ".join(ns.words)):
            print(line(t))
    elif ns.cmd == "list":
        for t in doc["techniques"]:
            if (not ns.status or t["status"] == ns.status) and (not ns.category or t["category"] == ns.category):
                print(line(t))
    elif ns.cmd == "show":
        t = lookup(doc, ns.key)
        if not t:
            sys.exit("not found: " + ns.key)
        print(json.dumps(t, indent=1, ensure_ascii=False))
    elif ns.cmd == "add":
        if ns.category not in doc["categories"]:
            sys.exit("unknown category; one of: " + ", ".join(doc["categories"]))
        if lookup(doc, ns.name):
            sys.exit("already catalogued: " + lookup(doc, ns.name)["id"])
        tid = re.sub(r"[^a-z0-9]+", "-", ns.name.lower()).strip("-")
        doc["techniques"].append({
            "id": tid, "name": ns.name, "aliases": ns.alias, "category": ns.category, "kits": [],
            "summary": "Added by the user; meaning and 26.3 mechanics not yet researched.", "prerequisites": [],
            "steps": [], "timing": "", "version": "", "benefits": "", "risks": "", "counters": [],
            "evidence": "unresolved", "confidence": "none", "sources": [], "status": "catalogued", "policy": "allowed",
            "implementation": {"code": [], "tests": [], "gametests": []}, "ambiguous": False, "meanings": [],
            "notes": ns.note, "combos": [], "noComboReason": "not implemented", "toggle": ""})
        save(doc)
        print("added " + tid + " (catalogued, unresolved); run `md` to refresh the Markdown view")
    elif ns.cmd == "validate":
        probs = validate(doc)
        for p in probs:
            print(p)
        print("%d entries, %d problems" % (len(doc["techniques"]), len(probs)))
        sys.exit(1 if probs else 0)
    elif ns.cmd == "md":
        with open(MD, "w", encoding="utf-8") as f:
            f.write(markdown(doc) + "\n")
        print("wrote " + os.path.relpath(MD, ROOT))


if __name__ == "__main__":
    main()
