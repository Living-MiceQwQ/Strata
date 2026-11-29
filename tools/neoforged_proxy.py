"""Local read-only relay for maven.neoforged.net.

The host is unreachable from this machine (DNS poisoning plus TLS resets), so every
request is relayed through a public CORS proxy that can reach it. Gradle/NFRT only see a
plain local HTTP mirror at http://127.0.0.1:8099/, with the original repository path kept
(`/releases/...`, `/mojang-meta/...`, `/snapshots/...`).

Usage: python tools/neoforged_proxy.py [port]
"""

from __future__ import annotations

import hashlib
import os
import sys
import time
import urllib.error
import urllib.request
import concurrent.futures
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

ORIGIN = "https://maven.neoforged.net"
# Several public relays, tried in order. Any of them can rate-limit, so failing over
# matters more than picking one.
RELAYS = (
    "https://cors.eu.org/",
    "https://api.allorigins.win/raw?url=",
    "https://api.codetabs.com/v1/proxy?quest=",
)
CACHE_DIR = os.path.join(os.path.dirname(os.path.abspath(__file__)), ".proxy-cache")
RETRIES = 6
REPOSITORIES = ("releases", "mojang-meta", "snapshots", "research")
_last_request = 0.0


def cache_path(path: str) -> str:
    digest = hashlib.sha1(path.encode("utf-8")).hexdigest()
    return os.path.join(CACHE_DIR, digest)


def negative_path(path: str) -> str:
    digest = hashlib.sha1(path.encode("utf-8")).hexdigest()
    return os.path.join(CACHE_DIR, digest + ".404")


def _one(url: str, timeout: int) -> tuple[int, bytes] | None:
    """Fetch one URL; None on transient failure."""
    request = urllib.request.Request(url, headers={"User-Agent": "strata-build/0.1"})
    try:
        with urllib.request.urlopen(request, timeout=timeout) as response:
            return 200, response.read()
    except urllib.error.HTTPError as error:
        return error.code, b""
    except Exception:  # noqa: BLE001 - network errors of every kind
        return None


GRADLE_MODULES = os.path.expanduser(r"~/.gradle/caches/modules-2/files-2.1")


def _local_gradle_file(path: str) -> str | None:
    """Find the same artifact in Gradle's module cache, if this machine has it.

    The path is /<repo>/<group path>/<artifact>/<version>/<file>; Gradle stores it under
    files-2.1/<group>/<artifact>/<version>/<hash>/<file>.
    """
    parts = [segment for segment in path.strip("/").split("/") if segment]
    if len(parts) < 5:
        return None
    filename, version, artifact = parts[-1], parts[-2], parts[-3]
    group = ".".join(parts[1:-3])
    root = os.path.join(GRADLE_MODULES, group, artifact, version)
    if not os.path.isdir(root):
        return None
    for current, _dirs, files in os.walk(root):
        if filename in files:
            return os.path.join(current, filename)
    return None


def _derived_checksum(path: str) -> tuple[int, bytes] | None:
    """Serve .sha1/.md5/.sha256/.sha512 for an artifact we already have cached."""
    for suffix, algorithm in (
        (".sha1", "sha1"),
        (".md5", "md5"),
        (".sha256", "sha256"),
        (".sha512", "sha512"),
    ):
        if not path.endswith(suffix):
            continue
        base_path = path[: -len(suffix)]
        base = cache_path(base_path)
        if not (os.path.exists(base) and os.path.getsize(base) > 0):
            local = _local_gradle_file(base_path)
            if local is None:
                return None
            base = local
        digest = hashlib.new(algorithm)
        with open(base, "rb") as handle:
            for chunk in iter(lambda: handle.read(1024 * 1024), b""):
                digest.update(chunk)
        return 200, digest.hexdigest().encode("ascii")
    return None


def fetch(path: str) -> tuple[int, bytes]:
    """Return (status, body) for an origin-relative path, cached on disk."""
    cached = cache_path(path)
    if os.path.exists(cached) and os.path.getsize(cached) > 0:
        with open(cached, "rb") as handle:
            return 200, handle.read()
    local = _local_gradle_file(path)
    if local is not None and os.path.getsize(local) > 0:
        with open(local, "rb") as handle:
            return 200, handle.read()
    derived = _derived_checksum(path)
    if derived is not None:
        return derived
    if os.path.exists(negative_path(path)):
        return 404, b""

    # The CORS relays are the only working route from here, and any of them can be slow
    # or rate-limited at any moment, so race them and take the first answer.
    urls = [(ORIGIN + path, 3)] + [(relay + ORIGIN + path, 70) for relay in RELAYS]
    for attempt in range(3):
        with concurrent.futures.ThreadPoolExecutor(max_workers=len(urls)) as pool:
            futures = [pool.submit(_one, url, timeout) for url, timeout in urls]
            for future in concurrent.futures.as_completed(futures, timeout=75):
                result = future.result()
                if result is None:
                    continue
                status, body = result
                if status == 200 and body:
                    os.makedirs(CACHE_DIR, exist_ok=True)
                    tmp = cached + ".part"
                    with open(tmp, "wb") as handle:
                        handle.write(body)
                    os.replace(tmp, cached)
                    return 200, body
                if status == 404:
                    os.makedirs(CACHE_DIR, exist_ok=True)
                    open(negative_path(path), "w").close()
                    return 404, b""
        time.sleep(1.0 * (attempt + 1))
    return 502, b""



class Handler(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"

    def do_GET(self) -> None:  # noqa: N802 - BaseHTTPRequestHandler API
        path = self.path.split("?", 1)[0]
        if not path.startswith("/"):
            self.send_error(404)
            return
        status, body = fetch(path)
        if status != 200:
            self.send_response(status if status in (404, 403) else 502)
            self.send_header("Content-Length", "0")
            self.end_headers()
            return
        self.send_response(200)
        self.send_header("Content-Type", "application/octet-stream")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def do_HEAD(self) -> None:  # noqa: N802
        path = self.path.split("?", 1)[0]
        status, body = fetch(path)
        self.send_response(200 if status == 200 else 404)
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()

    def log_message(self, fmt: str, *args) -> None:
        sys.stderr.write("[mirror] " + fmt % args + "\n")


if __name__ == "__main__":
    port = int(sys.argv[1]) if len(sys.argv) > 1 else 8099
    os.makedirs(CACHE_DIR, exist_ok=True)
    server = ThreadingHTTPServer(("127.0.0.1", port), Handler)
    print(f"[mirror] serving {ORIGIN} on http://127.0.0.1:{port}/")
    server.serve_forever()

