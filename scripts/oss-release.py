#!/usr/bin/env python3
#
# Copyright (c) 2026 Yiting Qiang
# SPDX-License-Identifier: BUSL-1.1
#

from __future__ import annotations

import argparse
import filecmp
import gzip
import hashlib
import re
import shutil
import subprocess
import sys
import tempfile
import urllib.request
import zipfile
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
MAVEN_CONFIG = ROOT / ".mvn" / "maven.config"
CHISEL_VERSION = "1.12.0"
CHISEL_ARM64_SHA256 = "2ec6152cd2c74fe0146d4d79e4e7aa174521368c56e433d55e023a92ea404ec3"
CHROME_ZIP_MIN_BYTES = 100 * 1024 * 1024

CAMELLIA_CORE_JAR_RE = re.compile(r"^BOOT-INF/lib/camellia-redis-proxy-core-.+-wx\.\d+[^/]*\.jar$")
CAMELLIA_NETTY_VERSION = "4.2.19.Final"
CAMELLIA_NETTY_JAR_RE = re.compile(r"^BOOT-INF/lib/netty-[^/]+\.jar$")

CAMELLIA_NETTY_PINNED_RE = re.compile(
    rf"^BOOT-INF/lib/netty-.+?-{re.escape(CAMELLIA_NETTY_VERSION)}(?:-[^/]+)?\.jar$"
)

def _run(cmd: list[str], cwd: Path = ROOT) -> None:
    print(f"[oss-release] + {' '.join(cmd)}", flush=True)
    subprocess.run(cmd, cwd=str(cwd), check=True)

def read_revision() -> str:
    text = MAVEN_CONFIG.read_text(encoding="utf-8")
    match = re.search(r"^-Drevision=(\S+)\s*$", text, re.MULTILINE)
    if match is None:
        raise SystemExit(f"[oss-release] ERROR: no -Drevision line in {MAVEN_CONFIG}")
    return match.group(1)

def _module_jar(module: str, version: str) -> Path:
    jar = ROOT / module / "target" / f"{module}-{version}.jar"
    if not jar.is_file():
        raise SystemExit(
            f"[oss-release] ERROR: {module} has no target/{module}-{version}.jar — "
            "run the Maven build step first"
        )
    return jar

def _stage_jar(module: str, version: str) -> Path:
    staging = ROOT / module / "target" / "docker"
    if staging.exists():
        shutil.rmtree(staging)
    staging.mkdir(parents=True)
    dest = staging / "app.jar"
    shutil.copy2(_module_jar(module, version), dest)
    return dest

def _stage_license(context: str) -> None:
    dest = ROOT / context / "target" / "docker" / "LICENSE"
    dest.parent.mkdir(parents=True, exist_ok=True)
    shutil.copyfile(ROOT / "LICENSE", dest)

def _stage_camellia_mit_license(context: str) -> None:

    dest = ROOT / context / "target" / "docker" / "camellia-MIT"
    dest.parent.mkdir(parents=True, exist_ok=True)
    shutil.copyfile(ROOT / context / "camellia-MIT", dest)

def assert_camellia_jar_contents(camellia_jar: Path) -> None:

    with zipfile.ZipFile(camellia_jar) as zf:
        entries = zf.namelist()
    core_hits = [e for e in entries if CAMELLIA_CORE_JAR_RE.match(e)]
    if not core_hits:
        raise SystemExit(
            f"[oss-release] ERROR: {camellia_jar} lacks the fork-coordinate jar — "
            "BOOT-INF/lib/camellia-redis-proxy-core-*-wx.*.jar not found "
            "(upstream original mixed in? dependencies must use the fork coordinates, "
            "version carries the -wx. suffix)"
        )
    netty_jars = [e for e in entries if CAMELLIA_NETTY_JAR_RE.match(e)]
    if not netty_jars:
        raise SystemExit(
            f"[oss-release] ERROR: {camellia_jar} has no netty jar under BOOT-INF/lib — "
            "not a repackaged fat jar?"
        )
    bad_netty = [e for e in netty_jars if not CAMELLIA_NETTY_PINNED_RE.match(e)]
    if bad_netty:
        raise SystemExit(
            f"[oss-release] ERROR: netty version drift in {camellia_jar} "
            f"(expected {CAMELLIA_NETTY_VERSION} everywhere):\n  " + "\n  ".join(bad_netty)
        )
    print(
        f"[oss-release] camellia jar content contract OK: {core_hits[0]} + "
        f"netty {len(netty_jars)} jars all {CAMELLIA_NETTY_VERSION}",
        flush=True,
    )

def _app_provided_jars(app_jar: Path) -> set[str]:
    provided: set[str] = set()
    with zipfile.ZipFile(app_jar) as zf:
        for entry in zf.namelist():
            if entry.startswith("BOOT-INF/lib/") and entry.endswith(".jar"):
                provided.add(Path(entry).name)
    return provided

def _copy_plugin_runtime_deps(driver_rel: str, output: Path) -> list[Path]:
    _run(
        [
            "./mvnw",
            "-q",
            "dependency:copy-dependencies",
            "-DincludeScope=runtime",
            f"-DoutputDirectory={output}",
            "-pl",
            driver_rel,
        ]
    )
    return sorted(output.glob("*.jar"))

def collect_plugins(version: str) -> Path:
    dist = ROOT / "kailash-app" / "target" / "plugins-builtin"
    if dist.exists():
        shutil.rmtree(dist)
    dist.mkdir(parents=True)

    app_jar = _module_jar("kailash-app", version)
    app_provided = _app_provided_jars(app_jar)
    written: dict[str, Path] = {}
    tmpdirs: list[Path] = []

    def put(jar: Path) -> bool:
        prior = written.get(jar.name)
        if prior is not None:
            if filecmp.cmp(prior, jar, shallow=False):
                return False
            raise SystemExit(
                "[oss-release] ERROR: same-name jar content conflict:\n"
                f"  first : {prior}\n  later : {jar}\n"
                "check version/dependency alignment before building"
            )
        shutil.copy2(jar, dist / jar.name)
        written[jar.name] = jar
        return True

    for plugin_dir in sorted(ROOT.glob("plugins/kailash-plugin-*")):
        submodules = [
            d
            for d in sorted(plugin_dir.iterdir())
            if d.is_dir() and d.name.startswith(plugin_dir.name + "-")
        ]
        if not submodules:
            raise SystemExit(f"[oss-release] ERROR: {plugin_dir.name} has no sdk/driver submodule")
        driver_rel: str | None = None
        for sub in submodules:
            jar = sub / "target" / f"{sub.name}-{version}.jar"
            if not jar.is_file():
                raise SystemExit(
                    f"[oss-release] ERROR: {sub.name} has no target/{sub.name}-{version}.jar — "
                    "run the Maven build step first"
                )
            put(jar)
            if sub.name.endswith("-driver"):
                driver_rel = sub.relative_to(ROOT).as_posix()
        if driver_rel is None:
            raise SystemExit(f"[oss-release] ERROR: {plugin_dir.name} is missing its -driver submodule")

        tmpdir = Path(tempfile.mkdtemp(prefix=f"oss-release-deps-{plugin_dir.name}-"))
        tmpdirs.append(tmpdir)
        for dep in _copy_plugin_runtime_deps(driver_rel, tmpdir):
            if dep.name in app_provided:
                continue
            put(dep)

    for tmpdir in tmpdirs:
        shutil.rmtree(tmpdir, ignore_errors=True)

    print(f"[oss-release] plugin jars collected: {len(written)}", flush=True)
    return dist

def stage_jars(version: str) -> None:
    for module in ("kailash-app", "kailash-cdp-relay-app", "kailash-agent"):
        _stage_jar(module, version)
        print(f"[oss-release] staged {module}/target/docker/app.jar", flush=True)

    camellia_jar = _stage_jar("kailash-camellia", version)
    assert_camellia_jar_contents(camellia_jar)
    print("[oss-release] staged kailash-camellia/target/docker/app.jar", flush=True)
    for context in (
        "kailash-app",
        "kailash-cdp-relay-app",
        "kailash-agent",
        "kailash-chrome",
        "kailash-chisel",
        "kailash-init",
        "kailash-camellia",
    ):
        _stage_license(context)

    _stage_camellia_mit_license("kailash-camellia")

def _download(url: str, dest: Path) -> None:
    dest.parent.mkdir(parents=True, exist_ok=True)
    request = urllib.request.Request(url, headers={"User-Agent": "kailash-oss-release"})
    with urllib.request.urlopen(request, timeout=120) as response, dest.open("wb") as out:
        shutil.copyfileobj(response, out)
    if dest.stat().st_size == 0:
        raise SystemExit(f"[oss-release] ERROR: downloaded empty file from {url}")

def download_chrome() -> None:
    dockerfile = (ROOT / "kailash-chrome" / "Dockerfile").read_text(encoding="utf-8")
    match = re.search(r"COPY (chrome-linux64-[\d.]+\.zip)", dockerfile)
    if match is None:
        raise SystemExit("[oss-release] ERROR: chrome zip name not found in kailash-chrome/Dockerfile")
    zip_name = match.group(1)
    version = zip_name[len("chrome-linux64-") : -len(".zip")]
    url = (
        "https://storage.googleapis.com/chrome-for-testing-public/"
        f"{version}/linux64/chrome-linux64.zip"
    )
    dest = ROOT / "kailash-chrome" / zip_name
    print(f"[oss-release] downloading {url}", flush=True)
    _download(url, dest)
    if dest.stat().st_size < CHROME_ZIP_MIN_BYTES:
        raise SystemExit(
            f"[oss-release] ERROR: chrome zip too small ({dest.stat().st_size} bytes): {dest}"
        )
    print(f"[oss-release] chrome zip ready: {dest} ({dest.stat().st_size} bytes)", flush=True)

def download_chisel() -> None:
    for arch in ("amd64", "arm64"):
        url = (
            "https://github.com/jpillora/chisel/releases/download/"
            f"v{CHISEL_VERSION}/chisel_{CHISEL_VERSION}_linux_{arch}.gz"
        )
        gz = ROOT / "kailash-chisel" / f"chisel-{CHISEL_VERSION}-linux-{arch}.gz"
        dest = ROOT / "kailash-chisel" / f"chisel-linux-{arch}"
        print(f"[oss-release] downloading {url}", flush=True)
        _download(url, gz)
        if arch == "arm64":
            actual = hashlib.sha256(gz.read_bytes()).hexdigest()
            if actual != CHISEL_ARM64_SHA256:
                raise SystemExit(
                    f"[oss-release] ERROR: chisel arm64 sha256 mismatch: {actual} != {CHISEL_ARM64_SHA256}"
                )
        dest.write_bytes(gzip.open(gz, "rb").read())
        dest.chmod(0o755)
        print(f"[oss-release] chisel {arch} ready: {dest}", flush=True)

def _simple_version(path: Path, pattern: str, label: str) -> str:
    match = re.search(pattern, path.read_text(encoding="utf-8"), re.MULTILINE)
    if match is None:
        raise SystemExit(f"[oss-release] ERROR: cannot read version from {path} ({label})")
    return match.group(1)

def check_versions() -> None:
    version = read_revision()
    checks = {
        "clients/kailash-client-python/pyproject.toml": r'^version\s*=\s*"([^"]+)"',
        "clients/kailash-client-typescript/package.json": r'"version"\s*:\s*"([^"]+)"',
        "clients/kailash-client-javascript/package.json": r'"version"\s*:\s*"([^"]+)"',
        "clients/kailash-client-rust/Cargo.toml": r'^version\s*=\s*"([^"]+)"',
    }
    for rel, pattern in checks.items():
        found = _simple_version(ROOT / rel, pattern, rel)
        if found != version:
            raise SystemExit(
                f"[oss-release] ERROR: version drift — {rel} is {found}, maven.config is {version}"
            )
    lock = (ROOT / "clients/kailash-client-rust/Cargo.lock").read_text(encoding="utf-8")
    lock_match = re.search(
        r'\nname = "kailash-client"\nversion = "([^"]+)"', lock
    )
    if lock_match is None or lock_match.group(1) != version:
        raise SystemExit(
            "[oss-release] ERROR: version drift — clients/kailash-client-rust/Cargo.lock "
            f"is not {version}"
        )
    print(f"[oss-release] version check OK: {version}", flush=True)

def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("command", choices=[
        "version", "check-versions", "stage-jars", "collect-plugins",
        "check-camellia-jar", "download-chrome", "download-chisel",
    ])
    args = parser.parse_args()

    if args.command == "version":
        print(read_revision())
        return 0
    if args.command == "check-versions":
        check_versions()
        return 0
    if args.command == "stage-jars":
        stage_jars(read_revision())
        return 0
    if args.command == "check-camellia-jar":
        assert_camellia_jar_contents(_module_jar("kailash-camellia", read_revision()))
        return 0
    if args.command == "collect-plugins":
        collect_plugins(read_revision())
        return 0
    if args.command == "download-chrome":
        download_chrome()
        return 0
    if args.command == "download-chisel":
        download_chisel()
        return 0
    return 1

if __name__ == "__main__":
    sys.exit(main())
