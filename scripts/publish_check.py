#!/usr/bin/env python3
"""Publish a text report as one or more GitHub check runs on the current commit.

Used by CI so build/test diagnostics are readable through the GitHub REST API
(GET /repos/{owner}/{repo}/commits/{sha}/check-runs) without downloading logs.

usage: publish_check.py <check-name> <report-file> [--encrypt <public-key.pem>]

With --encrypt the report is gzip-compressed, encrypted with a random AES-256
key (openssl enc, PBKDF2), and that key is RSA-OAEP encrypted with the given
public key. Only the holder of the private key can read it.
Requires env: GITHUB_TOKEN, GITHUB_REPOSITORY, GITHUB_SHA. Needs `checks: write`.
"""
import base64
import gzip
import json
import os
import subprocess
import sys
import tempfile
import urllib.error
import urllib.request

CHUNK = 60000


def post(payload):
    req = urllib.request.Request(
        f"https://api.github.com/repos/{os.environ['GITHUB_REPOSITORY']}/check-runs",
        data=json.dumps(payload).encode(),
        headers={
            "Authorization": f"Bearer {os.environ['GITHUB_TOKEN']}",
            "Accept": "application/vnd.github+json",
            "X-GitHub-Api-Version": "2022-11-28",
        },
        method="POST",
    )
    try:
        with urllib.request.urlopen(req) as r:
            return json.load(r)["id"]
    except urllib.error.HTTPError as e:
        body = e.read().decode("utf-8", "replace")[:500].replace("\n", " ")
        # Surface the reason as a workflow annotation (readable through the REST API).
        print(f"::error title=publish_check::HTTP {e.code} {body}")
        raise


def encrypt(data: bytes, pubkey: str) -> str:
    with tempfile.TemporaryDirectory() as d:
        key = os.path.join(d, "k.txt")
        subprocess.run(["openssl", "rand", "-hex", "-out", key, "32"], check=True)
        plain = os.path.join(d, "p.gz")
        with open(plain, "wb") as f:
            f.write(gzip.compress(data, 9))
        enc = os.path.join(d, "p.enc")
        subprocess.run(["openssl", "enc", "-aes-256-cbc", "-pbkdf2", "-salt", "-pass", f"file:{key}",
                        "-in", plain, "-out", enc], check=True)
        kenc = os.path.join(d, "k.enc")
        subprocess.run(["openssl", "pkeyutl", "-encrypt", "-pubin", "-inkey", pubkey,
                        "-pkeyopt", "rsa_padding_mode:oaep", "-in", key, "-out", kenc], check=True)
        return (base64.b64encode(open(kenc, "rb").read()).decode() + "\n----\n"
                + base64.b64encode(open(enc, "rb").read()).decode())


def main():
    name, path = sys.argv[1], sys.argv[2]
    data = open(path, "rb").read()
    if len(sys.argv) > 4 and sys.argv[3] == "--encrypt":
        text = encrypt(data, sys.argv[4])
        kind = "encrypted"
    else:
        text = data.decode("utf-8", "replace")
        kind = "plain"
    chunks = [text[i:i + CHUNK] for i in range(0, len(text), CHUNK)] or [""]
    n = len(chunks)
    for i, c in enumerate(chunks, 1):
        cid = post({
            "name": f"{name} {i}/{n}" if n > 1 else name,
            "head_sha": os.environ["GITHUB_SHA"],
            "status": "completed",
            "conclusion": "neutral",
            "output": {"title": f"{name} part {i} of {n} ({kind})", "summary": f"part {i} of {n}, {kind}", "text": c},
        })
        print(f"published {name} part {i}/{n} as check run {cid}")


if __name__ == "__main__":
    try:
        main()
    except Exception as ex:  # make the reason visible as an annotation
        import traceback
        tb = traceback.format_exc().replace("%", "%25").replace("\n", "%0A")
        print(f"::error title=publish_check::{ex!r}%0A{tb}")
        raise
