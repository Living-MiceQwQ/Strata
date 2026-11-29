"""Seed the local NeoForge maven relay cache from the Gradle module cache.

Some artifacts the build needs are already on this machine from earlier projects, but the
upstream maven is unreachable and its public relays rate-limit. Serving the cached bytes
through the same URL paths makes those resolutions instant and offline.

Usage: python tools/seed_proxy_cache.py
"""

from __future__ import annotations

import hashlib
import os
import shutil

GRADLE_MODULES = os.path.expanduser(r"~/.gradle/caches/modules-2/files-2.1")
CACHE_DIR = os.path.join(os.path.dirname(os.path.abspath(__file__)), ".proxy-cache")
# Groups published by the NeoForged/Forge toolchain that the build resolves from there.
GROUPS = (
    "net.neoforged",
    "net.neoforged.accesstransformers",
    "net.neoforged.fancymodloader",
    "net.neoforged.installertools",
    "net.neoforged.javadoctor",
    "net.neoforged.jst",
    "net.neoforged.moddev",
    "net.minecraftforge",
    "io.codechicken",
    "org.ow2.asm",
    "org.vineflower",
)


def cache_name(path: str) -> str:
    return hashlib.sha1(path.encode("utf-8")).hexdigest()


def main() -> int:
    os.makedirs(CACHE_DIR, exist_ok=True)
    seeded = 0
    for group in GROUPS:
        group_dir = os.path.join(GRADLE_MODULES, group)
        if not os.path.isdir(group_dir):
            continue
        group_path = group.replace(".", "/")
        for artifact in os.listdir(group_dir):
            artifact_dir = os.path.join(group_dir, artifact)
            if not os.path.isdir(artifact_dir):
                continue
            for version in os.listdir(artifact_dir):
                version_dir = os.path.join(artifact_dir, version)
                if not os.path.isdir(version_dir):
                    continue
                for root, _dirs, files in os.walk(version_dir):
                    for name in files:
                        source = os.path.join(root, name)
                        # Prefer the /releases path; mojang-meta artifacts are handled below.
                        for repo in ("releases", "mojang-meta"):
                            path = f"/{repo}/{group_path}/{artifact}/{version}/{name}"
                            target = os.path.join(CACHE_DIR, cache_name(path))
                            if not os.path.exists(target) and os.path.getsize(source) > 0:
                                shutil.copyfile(source, target)
                                seeded += 1
    print(f"seeded {seeded} files into {CACHE_DIR}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
