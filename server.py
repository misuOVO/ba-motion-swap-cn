#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
Blue Archive Model Viewer - local mirror server.

Serves the static site from ./web and proxies model downloads through a
GitHub mirror (ghfast.top), caching each .glb to ./models so the second
load is instant and offline.

Usage:  python server.py [port]
"""

import os
import sys
import time
import threading
import urllib.parse
import urllib.request
from http.server import ThreadingHTTPServer, SimpleHTTPRequestHandler

ROOT = os.path.dirname(os.path.abspath(__file__))
WEB = os.path.join(ROOT, "web")
CACHE = os.path.join(ROOT, "models")

# Upstream: lihaohong6/BlueArchiveModels pinned commit from models.json
UPSTREAM = "https://raw.githubusercontent.com/lihaohong6/BlueArchiveModels/06bb8e91b0b93ce9f8bf26c80ee94046fd1cb734/"
MIRRORS = [
    "https://ghfast.top/" + UPSTREAM,
    "https://gh-proxy.com/" + UPSTREAM,
    "https://ghproxy.net/" + UPSTREAM,
    UPSTREAM,  # direct, in case the network allows it
]

UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) Chrome/158.0.0.0"

os.makedirs(CACHE, exist_ok=True)

_locks = {}
_locks_guard = threading.Lock()


def lock_for(name):
    with _locks_guard:
        return _locks.setdefault(name, threading.Lock())


def fetch_upstream(filename, dest):
    """Download one model through the mirror list. Returns bytes written."""
    quoted = urllib.parse.quote(filename, safe="()")
    errors = []
    for base in MIRRORS:
        url = base + quoted
        host = urllib.parse.urlparse(base).netloc
        t0 = time.time()
        try:
            req = urllib.request.Request(url, headers={"User-Agent": UA})
            with urllib.request.urlopen(req, timeout=120) as r:
                data = r.read()
            if len(data) < 1024 or not data[:4] == b"glTF":
                errors.append(f"{host}: bad payload ({len(data)}B)")
                continue
            tmp = dest + ".part"
            with open(tmp, "wb") as f:
                f.write(data)
            os.replace(tmp, dest)
            print(f"  ok   {filename}  {len(data)/1048576:.1f} MB  {time.time()-t0:.1f}s  via {host}")
            return len(data)
        except Exception as e:
            errors.append(f"{host}: {type(e).__name__} {e}")
    print(f"  FAIL {filename}")
    for e in errors:
        print("       " + e)
    return 0


class Handler(SimpleHTTPRequestHandler):
    # Always advertise UTF-8: the site's HTML/JS/CSS are UTF-8, and without an
    # explicit charset the browser falls back to GBK on a zh-CN system, which
    # mangles the icon glyphs (◐ ⚙ «) into mojibake.
    extensions_map = {
        **SimpleHTTPRequestHandler.extensions_map,
        ".html": "text/html; charset=utf-8",
        ".js": "text/javascript; charset=utf-8",
        ".mjs": "text/javascript; charset=utf-8",
        ".css": "text/css; charset=utf-8",
        ".json": "application/json; charset=utf-8",
        ".webp": "image/webp",
        ".glb": "model/gltf-binary",
    }

    def __init__(self, *a, **kw):
        super().__init__(*a, directory=WEB, **kw)

    def log_message(self, fmt, *args):
        # quiet the per-request noise; model fetches log themselves
        if "/model/" not in (args[0] if args else ""):
            super().log_message(fmt, *args)

    def do_GET(self):
        if self.path.startswith("/model/"):
            return self.serve_model()
        return super().do_GET()

    def end_headers(self):
        # Static files must revalidate: otherwise a browser that cached the
        # page before a fix keeps serving the stale (GBK-decoded) markup.
        # Model blobs keep their immutable cache header set in serve_model().
        if not self.path.startswith("/model/") and not getattr(self, "_no_cache_set", False):
            self.send_header("Cache-Control", "no-cache, must-revalidate")
        super().end_headers()

    def serve_model(self):
        raw = self.path[len("/model/"):]
        filename = urllib.parse.unquote(raw.split("?")[0])
        # never let the URL escape the cache dir
        if not filename or "/" in filename or "\\" in filename or ".." in filename:
            self.send_error(400, "bad model name")
            return

        dest = os.path.join(CACHE, filename)
        if not os.path.exists(dest):
            with lock_for(filename):
                if not os.path.exists(dest):
                    print(f"[fetch] {filename}")
                    fetch_upstream(filename, dest)

        if not os.path.exists(dest):
            self.send_error(502, "mirror fetch failed")
            return

        size = os.path.getsize(dest)
        self.send_response(200)
        self.send_header("Content-Type", "model/gltf-binary")
        self.send_header("Content-Length", str(size))
        self.send_header("Cache-Control", "public, max-age=31536000, immutable")
        self.end_headers()
        with open(dest, "rb") as f:
            while True:
                chunk = f.read(262144)
                if not chunk:
                    break
                try:
                    self.wfile.write(chunk)
                except (BrokenPipeError, ConnectionResetError):
                    return


def main():
    port = int(sys.argv[1]) if len(sys.argv) > 1 else 8848
    cached = [f for f in os.listdir(CACHE) if f.endswith(".glb")]
    total = sum(os.path.getsize(os.path.join(CACHE, f)) for f in cached)
    print("=" * 60)
    print("  Blue Archive Model Viewer  (local mirror)")
    print("=" * 60)
    print(f"  web root : {WEB}")
    print(f"  cache    : {CACHE}  ({len(cached)} models, {total/1048576:.0f} MB)")
    print(f"  open     : http://127.0.0.1:{port}/")
    print("  Ctrl+C to stop")
    print("=" * 60)
    srv = ThreadingHTTPServer(("127.0.0.1", port), Handler)
    srv.daemon_threads = True
    try:
        srv.serve_forever()
    except KeyboardInterrupt:
        print("\nstopped")


if __name__ == "__main__":
    main()
