#!/usr/bin/env python3
#
# Copyright (c) 2026 Yiting Qiang
# SPDX-License-Identifier: BUSL-1.1
#

from __future__ import annotations

import argparse
import hashlib
import os
import re
import shutil
import socket
import subprocess
import sys
from pathlib import Path

REPO_ROOT: Path = Path(__file__).resolve().parent
DOCS_DIR: Path = REPO_ROOT / "docs-site"

DOCS_VENV: Path = REPO_ROOT / "docs-site-venv"
REQUIREMENTS: Path = DOCS_DIR / "requirements.txt"
REQUIREMENTS_STAMP: Path = DOCS_VENV / ".requirements-sha256"
MKDOCS_YML: Path = REPO_ROOT / "mkdocs.yml"

FORBIDDEN_PATTERNS: tuple[str, ...] = (

    "192.168.", "gitea2.wxcount.com", "proxy.wxcount.com", "sk-tangka-",

    "wxcount-iam", "tangka", "wxcount-java",

    "ka_instance", "ka_slot", "ka_snapshot", "ka_user", "ka_audit_event",
    "ka_credential_group",

    "JpaCredentialGroupStore", "SlotDriverRegistry", "PluginManifestReader",
    "ClasspathVersionConflictDetector", "KailashItApplication", "SlotTimeoutSweeper",

    "kailash-prod-init", "kailash_ops", "kailash-instance.py",
    "configs/ops-accounts", "configs/users.json",
)

FORBIDDEN_PATTERNS_RE: tuple[str, ...] = (
    r"\b10\.\d+\.\d+\.\d+\b",
    r"\b172\.(1[6-9]|2\d|3[01])\.\d+\.\d+\b",
)

PAIRING_EXEMPT: frozenset[str] = frozenset({"README.md"})

def _venv_python() -> Path:
    return DOCS_VENV / "bin" / "python"

def _requirements_digest() -> str:
    return hashlib.sha256(REQUIREMENTS.read_bytes()).hexdigest()

def _bootstrap() -> None:

    if shutil.which("uv") is None:
        sys.exit("[docs] ✗ uv not found — install uv first (https://docs.astral.sh/uv/) or fix your PATH")
    if _venv_python().exists() and REQUIREMENTS_STAMP.exists() and REQUIREMENTS_STAMP.read_text().strip() == _requirements_digest():
        return
    print(f"[docs] bootstrapping {DOCS_VENV} (uv venv + uv pip install -r {REQUIREMENTS.name})")

    env: dict[str, str] = _child_env()
    subprocess.run(["uv", "venv", str(DOCS_VENV)], check=True, env=env)
    subprocess.run(
        ["uv", "pip", "install", "--python", str(_venv_python()), "-r", str(REQUIREMENTS)],
        check=True,
        env=env,
    )

    probe: int = subprocess.run(
        [str(_venv_python()), "-c", "import cairosvg"],
        capture_output=True,
        check=False,
    ).returncode
    if probe != 0:
        sys.exit("[docs] ✗ cairosvg import failed (the social plugin needs the system cairo library) — Debian/Ubuntu: sudo apt install libcairo2")
    REQUIREMENTS_STAMP.write_text(_requirements_digest())

def _fail_if_port_busy(port: int) -> None:

    probe: socket.socket = socket.socket()
    try:
        probe.bind(("0.0.0.0", port))
    except OSError:
        sys.exit(
            f"[docs] ✗ port {port} is already in use — find the process: ss -tlnp | grep :{port}; "
            f"if a previous serve did not exit cleanly, kill that mkdocs process and retry"
        )
    finally:
        probe.close()

def _child_env() -> dict[str, str]:

    env: dict[str, str] = dict(os.environ)
    for key in ("HTTP_PROXY", "HTTPS_PROXY", "NO_PROXY"):
        value = _env_file_value(key)
        if value:
            env.setdefault(key, value)
    return env

def _env_file_value(key: str) -> str:

    for name in (".env", ".env.local"):
        path: Path = REPO_ROOT / name
        if not path.is_file():
            continue
        for line in path.read_text(encoding="utf-8").splitlines():
            stripped: str = line.strip()
            if not stripped or stripped.startswith("#") or "=" not in stripped:
                continue
            k, _, v = stripped.partition("=")
            if k.strip() == key:
                return v.strip()
    return ""

def _run_mkdocs(args: list[str]) -> int:
    _bootstrap()
    return subprocess.run(
        [str(_venv_python()), "-m", "mkdocs", *args],
        cwd=str(REPO_ROOT),
        env=_child_env(),
        check=False,
    ).returncode

def _content_pages() -> list[Path]:

    return [
        p
        for p in sorted(DOCS_DIR.rglob("*.md"))
        if not any(part.startswith(".") for part in p.relative_to(DOCS_DIR).parts)
    ]

def _check_pairing() -> list[str]:

    problems: list[str] = []
    for page in _content_pages():
        if page.name.endswith(".zh.md"):
            base_name: str = page.name.removesuffix(".zh.md") + ".md"
            if base_name in PAIRING_EXEMPT:
                continue
            base: Path = page.with_name(base_name)
            if not base.exists():
                problems.append(
                    f"{page.relative_to(DOCS_DIR)} is an orphan zh page (no English twin {base_name})"
                )
            continue
        if page.name in PAIRING_EXEMPT:
            continue
        twin: Path = page.with_name(page.name.removesuffix(".md") + ".zh.md")
        if not twin.exists():
            problems.append(f"{page.relative_to(DOCS_DIR)} is missing its zh twin {twin.name}")
    return problems

def _check_forbidden() -> list[str]:

    hits: list[str] = []
    for target in [*_content_pages(), MKDOCS_YML]:
        text: str = target.read_text(encoding="utf-8")
        for pattern in FORBIDDEN_PATTERNS:
            if pattern in text:
                hits.append(f"{target.relative_to(REPO_ROOT)} contains forbidden string {pattern!r}")
        for pattern in FORBIDDEN_PATTERNS_RE:
            match: re.Match[str] | None = re.search(pattern, text)
            if match:
                hits.append(
                    f"{target.relative_to(REPO_ROOT)} contains forbidden pattern {pattern!r} (matched {match.group(0)!r})"
                )
    return hits

CONTROLLERS_GLOBS: tuple[str, ...] = (
    "kailash-app/src/main/java/com/wxcount/kailash/engine/**/controller/*.java",

    "kailash-cdp-relay/src/main/java/**/endpoint/*.java",
)

SERVLET_ENDPOINT_SPECS: tuple[tuple[str, str, tuple[str, ...]], ...] = (
    (
        "kailash-app/src/main/java/com/wxcount/kailash/mcp/McpServerConfiguration.java",
        "MCP_ENDPOINT",
        ("POST", "GET", "DELETE"),
    ),
)
API_REFERENCE: Path = DOCS_DIR / "api-reference.md"
API_REFERENCE_ZH: Path = DOCS_DIR / "api-reference.zh.md"
_CLASS_PREFIX_RE: re.Pattern[str] = re.compile(r'@RequestMapping\("([^"]+)"\)')
_METHOD_RE: re.Pattern[str] = re.compile(
    r"@(Get|Post|Put|Patch|Delete)Mapping(?:\(\s*(?:value\s*=\s*)?\"([^\"]*)\")?"
)

_DOC_ROW_RE: re.Pattern[str] = re.compile(r"^\| (`[^`|]+`(?: / `[^`|]+`)*) \| `(/api/[^`]+)` \|")
_METHOD_CELL_RE: re.Pattern[str] = re.compile(r"[A-Z]+")

def _normalize_path(path: str) -> str:

    return re.sub(r"\{[^}]*\}", "{}", path.split("?", 1)[0])

def _code_endpoints() -> set[str]:

    endpoints: set[str] = set()
    for pattern in CONTROLLERS_GLOBS:
        for src in sorted(REPO_ROOT.glob(pattern)):

            text: str = re.sub(r"/\*\*.*?\*/", "", src.read_text(encoding="utf-8"), flags=re.DOTALL)
            prefix_match = _CLASS_PREFIX_RE.search(text)
            prefix: str = prefix_match.group(1) if prefix_match else ""
            for method, path in _METHOD_RE.findall(text):
                endpoints.add(f"{method.upper()} {_normalize_path(prefix + path)}")
    return endpoints

def _servlet_endpoints() -> set[str]:

    endpoints: set[str] = set()
    for rel_path, constant, methods in SERVLET_ENDPOINT_SPECS:
        src: Path = REPO_ROOT / rel_path
        text = src.read_text(encoding="utf-8")
        declaration = re.search(rf'String {constant}\s*=\s*"([^"]+)"', text)
        if declaration is None:
            raise SystemExit(
                f"[docs] ✗ {rel_path} no longer declares String {constant} — "
                "update SERVLET_ENDPOINT_SPECS in docs.py"
            )
        for method in methods:
            endpoints.add(f"{method} {_normalize_path(declaration.group(1))}")
    return endpoints

def _doc_endpoints(page: Path) -> set[str]:

    endpoints: set[str] = set()
    for line in page.read_text(encoding="utf-8").splitlines():
        row = _DOC_ROW_RE.match(line.strip())
        if row:
            for method in _METHOD_CELL_RE.findall(row.group(1)):
                endpoints.add(f"{method} {_normalize_path(row.group(2))}")
    return endpoints

def _check_endpoints() -> list[str]:

    problems: list[str] = []
    code: set[str] = _code_endpoints() | _servlet_endpoints()
    for page in (API_REFERENCE, API_REFERENCE_ZH):
        doc: set[str] = _doc_endpoints(page)
        for endpoint in sorted(code - doc):
            problems.append(f"{page.name} missing endpoint: {endpoint}")
        for endpoint in sorted(doc - code):
            problems.append(f"{page.name} has an endpoint not present in code: {endpoint}")
    return problems

def _check_conflict_markers() -> list[str]:

    boundary = re.compile(r"^(?:<{7}|>{7})(?:\s|$)")
    separator = re.compile(r"^(?:={7}|\|{7})(?:\s|$)")
    problems: list[str] = []
    for target in _content_pages():
        text = target.read_text(encoding="utf-8")
        lines = text.splitlines()
        in_conflict = any(boundary.match(line) for line in lines)
        for line_number, line in enumerate(lines, 1):

            if boundary.match(line) or (in_conflict and separator.match(line)):
                problems.append(
                    f"{target.relative_to(REPO_ROOT)}:{line_number} contains a Git conflict marker: {line}"
                )
    return problems

def _cmd_check() -> int:
    rc: int = _run_mkdocs(["build", "--strict"])
    if rc != 0:
        return rc
    problems: list[str] = (
        _check_pairing()
        + _check_forbidden()
        + _check_conflict_markers()
        + _check_endpoints()
    )
    for problem in problems:
        print(f"[docs] ✗ {problem}")
    if problems:
        return 1
    print(
        "[docs] ✓ strict build + bilingual pairing (both directions) + internal-trace scan + "
        "conflict-marker scan + endpoint comparison (controllers + servlet registrations) all green"
    )
    return 0

def main() -> int:
    parser: argparse.ArgumentParser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("command", nargs="?", choices=["serve", "build", "check"], default=None)
    args: argparse.Namespace = parser.parse_args()
    if args.command is None:
        _bootstrap()
        print(f"[docs] ✓ venv ready: {DOCS_VENV}")
        return 0
    if args.command == "check":
        return _cmd_check()
    if args.command == "serve":
        _fail_if_port_busy(8000)
        return _run_mkdocs(["serve", "--dev-addr", "0.0.0.0:8000"])
    return _run_mkdocs([args.command])

if __name__ == "__main__":
    sys.exit(main())
