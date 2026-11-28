#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""Bulk-download every model listed in models.json into ./models.

Idempotent and resumable: existing valid .glb files are skipped, partial
downloads land in *.part and are only renamed once the magic bytes check out.
"""

import json
import os
import sys
import time
import urllib.parse
import urllib.request
from concurrent.futures import ThreadPoolExecutor, as_completed

ROOT = os.path.dirname(os.path.abspath(__file__))
WEB = os.path.join(ROOT, "web")
CACHE = os.path.join(ROOT, "models")

UP = "https://raw.githubusercontent.com/lihaohong6/BlueArchiveModels/06bb8e91b0b93ce9f8bf26c80ee94046fd1cb734/"
MIRRORS = [
    "https://ghfast.top/" + UP,
    "https://gh-proxy.com/" + UP,
    "https://ghproxy.net/" + UP,
]
UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) Chrome/158.0.0.0"
WORKERS = 5

os.makedirs(CACHE, exist_ok=True)

_lock = None
_done = 0
_failed = []
_total = 0
_bytes = 0
_t0 = time.time()


def valid(path):
    try:
        if os.path.getsize(path) < 1024:
            return False
        with open(path, "rb") as f:
            return f.read(4) == b"glTF"
    except OSError:
        return False


def download(filename):
    dest = os.path.join(CACHE, filename)
    if valid(dest):
        return filename, os.path.getsize(dest), True

    quoted = urllib.parse.quote(filename, safe="()")
    for base in MIRRORS:
        url = base + quoted
        try:
            req = urllib.request.Request(url, headers={"User-Agent": UA})
            with urllib.request.urlopen(req, timeout=180) as r:
                data = r.read()
            if len(data) < 1024 or data[:4] != b"glTF":
                continue
            tmp = dest + ".part"
            with open(tmp, "wb") as f:
                f.write(data)
            os.replace(tmp, dest)
            return filename, len(data), False
        except Exception:
            continue
    return filename, 0, False


def main():
    global _done, _total, _bytes
    manifest = json.load(open(os.path.join(WEB, "models.json"), encoding="utf-8"))
    files = []
    seen = set()
    for m in manifest["models"]:
        f = m.get("file")
        if f and f not in seen:
            seen.add(f)
            files.append(f)

    _total = len(files)
    have = sum(1 for f in files if valid(os.path.join(CACHE, f)))
    print(f"models: {_total} total, {have} already cached, {_total - have} to fetch", flush=True)

    with ThreadPoolExecutor(max_workers=WORKERS) as ex:
        futures = {ex.submit(download, f): f for f in files if not valid(os.path.join(CACHE, f))}
        for fut in as_completed(futures):
            name, size, cached = fut.result()
            _done += 1
            if size:
                _bytes += size
            else:
                _failed.append(name)
            if _done % 10 == 0 or _done == len(futures):
                el = time.time() - _t0
                rate = _bytes / el / 1048576 if el else 0
                print(
                    f"  [{_done}/{len(futures)}] {_bytes/1048576:.0f} MB  "
                    f"{rate:.2f} MB/s  failed={len(_failed)}",
                    flush=True,
                )

    if _failed:
        print("\nretrying failures once...", flush=True)
        for name in list(_failed):
            _, size, _ = download(name)
            if size:
                _failed.remove(name)

    total_bytes = sum(os.path.getsize(os.path.join(CACHE, f)) for f in files
                      if os.path.exists(os.path.join(CACHE, f)))
    print(f"\nDONE  {len(files) - len(_failed)}/{len(files)} models, "
          f"{total_bytes/1048576:.0f} MB on disk", flush=True)
    if _failed:
        print("FAILED:", ", ".join(_failed[:20]), flush=True)


if __name__ == "__main__":
    main()
