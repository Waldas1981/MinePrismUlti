#!/usr/bin/env python3
"""Developer tool: inspect Minecraft 26.3 / Fabric API signatures and decompiled code on CI.

Reads probe/requests.txt and writes the requested information to an output file.
Request lines (lines starting with ``#`` are comments):

  javap <fqcn>                    javap -p signatures of one class
  javap-pkg <package>             javap -p for every class directly in a package
  list <regex>                    class names (dotted) whose name matches regex
  src <fqcn> [regex [ctx]]        decompiled source of a class, optionally only
                                  lines matching regex with ctx lines of context
  srcname <SimpleName> [regex [ctx]]  same, finding the class by its simple name
  grep <regex> [path-regex]       grep the decompiled sources (max 400 hits)

The workflow encrypts the output with probe/probe-pubkey.pem before publishing it,
so decompiled Mojang code is never published in plain text.
"""
import re
import subprocess
import sys
import zipfile


def find_jar(cp_jars, member):
    for jar in cp_jars:
        try:
            with zipfile.ZipFile(jar) as z:
                if member in z.namelist():
                    return jar
        except Exception:
            pass
    return None


def main():
    req_file, cp_file, src_jar_list, out_file = sys.argv[1:5]
    cp = [l[4:].strip() for l in open(cp_file) if l.startswith("CP: ")]
    cp_jars = [p for p in cp if p.endswith(".jar")]
    mc_jar = find_jar(cp_jars, "net/minecraft/client/Minecraft.class")
    src_jars = [l.strip() for l in open(src_jar_list) if l.strip()]
    mc_src = None
    for s in src_jars:
        try:
            with zipfile.ZipFile(s) as z:
                if "net/minecraft/client/Minecraft.java" in z.namelist():
                    mc_src = s
                    break
        except Exception:
            pass

    out = open(out_file, "w")
    out.write(f"# minecraft jar: {mc_jar}\n# sources jar: {mc_src}\n")
    out.write("# classpath jars:\n" + "".join(f"#   {j}\n" for j in cp_jars) + "\n")
    classpath = ":".join(cp_jars)

    all_classes = []
    for jar in cp_jars:
        try:
            with zipfile.ZipFile(jar) as z:
                for n in z.namelist():
                    if n.endswith(".class") and "$" not in n:
                        all_classes.append(n[:-6].replace("/", "."))
        except Exception:
            pass
    all_classes = sorted(set(all_classes))

    src_zip = zipfile.ZipFile(mc_src) if mc_src else None
    src_names = src_zip.namelist() if src_zip else []

    def javap(names):
        if not names:
            return
        for i in range(0, len(names), 40):
            batch = names[i:i + 40]
            r = subprocess.run(["javap", "-p", "-cp", classpath] + batch, capture_output=True, text=True)
            out.write(r.stdout)
            if r.stderr:
                out.write("# javap stderr: " + r.stderr + "\n")

    for raw in open(req_file):
        line = raw.strip()
        if not line or line.startswith("#"):
            continue
        parts = line.split()
        cmd = parts[0]
        out.write(f"\n===== {line} =====\n")
        try:
            if cmd == "javap":
                javap(parts[1:])
            elif cmd == "javap-pkg":
                pkg = parts[1]
                names = [c for c in all_classes if c.rsplit(".", 1)[0] == pkg]
                out.write(f"# {len(names)} classes\n")
                javap(names)
            elif cmd == "list":
                rx = re.compile(parts[1])
                for c in all_classes:
                    if rx.search(c):
                        out.write(c + "\n")
            elif cmd in ("src", "srcname"):
                if cmd == "srcname":
                    found = [n for n in src_names if n.endswith("/" + parts[1] + ".java")]
                    if not found:
                        out.write("# source not found\n")
                        continue
                    if len(found) > 1:
                        out.write("# several matches, using the first: " + ", ".join(found) + "\n")
                    path = found[0]
                    out.write("# " + path + "\n")
                else:
                    path = parts[1].replace(".", "/") + ".java"
                if path not in src_names:
                    out.write("# source not found\n")
                    continue
                text = src_zip.read(path).decode("utf-8", "replace").splitlines()
                if len(parts) == 2:
                    for i, l in enumerate(text, 1):
                        out.write(f"{i:5d}: {l}\n")
                else:
                    rx = re.compile(parts[2])
                    ctx = int(parts[3]) if len(parts) > 3 else 6
                    keep = set()
                    for i, l in enumerate(text):
                        if rx.search(l):
                            keep.update(range(max(0, i - ctx), min(len(text), i + ctx + 1)))
                    last = -2
                    for i in sorted(keep):
                        if i != last + 1:
                            out.write("  ...\n")
                        out.write(f"{i + 1:5d}: {text[i]}\n")
                        last = i
            elif cmd == "grep":
                rx = re.compile(parts[1])
                prx = re.compile(parts[2]) if len(parts) > 2 else None
                hits = 0
                for n in src_names:
                    if not n.endswith(".java") or (prx and not prx.search(n)):
                        continue
                    for i, l in enumerate(src_zip.read(n).decode("utf-8", "replace").splitlines(), 1):
                        if rx.search(l):
                            out.write(f"{n}:{i}: {l.strip()}\n")
                            hits += 1
                            if hits >= 400:
                                break
                    if hits >= 400:
                        out.write("# hit limit reached\n")
                        break
            else:
                out.write("# unknown command\n")
        except Exception as e:  # keep going; report the error inline
            out.write(f"# error: {e!r}\n")
    out.close()


if __name__ == "__main__":
    main()
