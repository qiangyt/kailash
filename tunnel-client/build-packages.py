#
# Copyright (c) 2026 Yiting Qiang
# SPDX-License-Identifier: BUSL-1.1
#

from __future__ import annotations

import argparse
import base64
import hashlib
import os
import platform
import re
import shutil
import struct
import subprocess
import sys
import tarfile
import tempfile
import urllib.request
from dataclasses import dataclass
from pathlib import Path, PurePosixPath
from typing import Callable, Mapping, Sequence

REQUIRED_PIN_KEYS: frozenset[str] = frozenset(
    {
        "CHISEL_FORK_VERSION",
        "CHISEL_FORK_DARWIN_AMD64_SHA256",
        "CHISEL_FORK_DARWIN_ARM64_SHA256",
        "CHISEL_FORK_LINUX_AMD64_SHA256",
        "CHISEL_FORK_LINUX_ARM64_SHA256",
        "CHISEL_FORK_WINDOWS_AMD64_SHA256",
        "CHISEL_FORK_WINDOWS_ARM64_SHA256",
        "GO_VERSION",
        "GO_LINUX_AMD64_SHA256",
        "GO_LINUX_ARM64_SHA256",
        "NFPM_VERSION",
        "NFPM_LINUX_AMD64_SHA256",
        "NFPM_LINUX_ARM64_SHA256",
        "ZAPP_VERSION",
        "ZAPP_LINUX_AMD64_SHA256",
        "ZAPP_LINUX_ARM64_SHA256",
        "RESVG_VERSION",
        "RESVG_LINUX_AMD64_SHA256",
        "RESVG_LINUX_ARM64_SHA256",
        "RSRC_VERSION",
        "RSRC_LINUX_AMD64_SHA256",
        "RSRC_LINUX_ARM64_SHA256",
    }
)

PIN_KEY_RE: re.Pattern[str] = re.compile(r"[A-Z][A-Z0-9_]*")
DownloadFunc = Callable[[str, Path], None]

TUNNEL_ROOT: Path = Path(__file__).resolve().parent
PINS_PATH: Path = TUNNEL_ROOT / "pins.env"
STAGE_DIR: Path = TUNNEL_ROOT / "stage"
BUILD_DIST_DIR: Path = TUNNEL_ROOT / "dist" / "build"

DIST_DIR: Path = TUNNEL_ROOT / "dist"
GO_SRC_DIR: Path = TUNNEL_ROOT / "go-src"
GEN_ICONS_SCRIPT: Path = TUNNEL_ROOT / "packaging" / "icons" / "gen-icons.py"

CHISEL_URL_TEMPLATE: str = (
    "https://github.com/qiangyt/chisel/releases/download/v{version}/chisel_{goos}_{goarch}{suffix}"
)
GO_URL_TEMPLATE: str = "https://go.dev/dl/go{version}.linux-{arch}.tar.gz"
RSRC_URL_TEMPLATE: str = "https://github.com/akavel/rsrc/releases/download/v{version}/rsrc_linux_{arch}"

ICON_FILE_NAME: str = "kailash-tunnel-client.ico"

COFF_MACHINE_NUMBERS: dict[str, int] = {"amd64": 0x8664, "arm64": 0xAA64}

@dataclass(frozen=True)
class BuildTarget:

    goos: str
    goarch: str

    @property
    def dir_name(self) -> str:

        return f"{self.goos}-{self.goarch}"

    @property
    def exe_suffix(self) -> str:

        return ".exe" if self.goos == "windows" else ""

    @property
    def is_windows(self) -> bool:

        return self.goos == "windows"

TARGETS: tuple[BuildTarget, ...] = (
    BuildTarget(goos="linux", goarch="amd64"),
    BuildTarget(goos="linux", goarch="arm64"),
    BuildTarget(goos="darwin", goarch="amd64"),
    BuildTarget(goos="darwin", goarch="arm64"),
    BuildTarget(goos="windows", goarch="amd64"),
    BuildTarget(goos="windows", goarch="arm64"),
)

CommandRunner = Callable[[Sequence[str], Path, Mapping[str, str]], None]

def read_pins(path: Path) -> dict[str, str]:

    if not path.is_file():
        raise ValueError(f"pins 文件不存在：{path}")

    values: dict[str, str] = {}
    lines: list[str] = path.read_text(encoding="utf-8").splitlines()
    for line_number, raw_line in enumerate(lines, 1):
        line: str = raw_line.strip()
        if not line or line.startswith("#"):
            continue
        key, separator, value = line.partition("=")
        key = key.strip()
        value = value.strip()
        if not separator or PIN_KEY_RE.fullmatch(key) is None:
            raise ValueError(f"pins 文件 {path} 第 {line_number} 行格式错误：{raw_line!r}")
        if not value:
            raise ValueError(f"pins 文件 {path} 第 {line_number} 行键 {key} 的值为空")
        if key in values:
            raise ValueError(f"pins 文件 {path} 第 {line_number} 行键 {key} 重复")
        values[key] = value

    missing: list[str] = sorted(REQUIRED_PIN_KEYS - values.keys())
    if missing:
        raise ValueError(f"pins 文件 {path} 缺少必需键：{', '.join(missing)}")
    return values

def _file_sha256(path: Path) -> str:

    with path.open("rb") as source:
        return hashlib.file_digest(source, "sha256").hexdigest()

def download_url(url: str, destination: Path) -> None:

    request: urllib.request.Request = urllib.request.Request(url, headers={"User-Agent": "kailash-build"})
    with urllib.request.urlopen(request, timeout=60) as response, destination.open("wb") as target:
        shutil.copyfileobj(response, target)

def _validate_download_name(name: str) -> None:

    if not name or name in {".", ".."} or any(character in name for character in ("/", "\\", ":", "\x00")):
        raise ValueError(f"下载 name 必须是普通文件名，不能包含路径：{name!r}")

def fetch(
    name: str,
    url: str,
    sha256: str,
    stage_dir: Path,
    *,
    download: DownloadFunc = download_url,
) -> Path:

    _validate_download_name(name)
    stage_dir.mkdir(parents=True, exist_ok=True)
    target: Path = stage_dir / name

    if target.is_file():
        actual: str = _file_sha256(target)
        if actual == sha256:
            return target
        target.unlink()

    descriptor: int
    temporary_name: str
    descriptor, temporary_name = tempfile.mkstemp(prefix=f".{name}.", suffix=".tmp", dir=stage_dir)
    os.close(descriptor)
    temporary: Path = Path(temporary_name)
    try:
        try:
            download(url, temporary)
        except Exception as error:
            raise RuntimeError(
                f"下载工具 {name} 失败：url={url}，期望 sha256={sha256}，原因={error}"
            ) from error

        actual = _file_sha256(temporary)
        if actual != sha256:
            raise RuntimeError(
                f"工具 {name} 校验失败：url={url}，期望 sha256={sha256}，实际 sha256={actual}"
            )
        temporary.replace(target)
        return target
    finally:
        temporary.unlink(missing_ok=True)

def host_arch() -> str:

    machine: str = platform.machine().lower()
    aliases: dict[str, str] = {
        "x86_64": "amd64",
        "amd64": "amd64",
        "aarch64": "arm64",
        "arm64": "arm64",
    }
    if machine not in aliases:
        raise RuntimeError(f"不支持的构建机架构：{platform.machine()}")
    return aliases[machine]

def chisel_spec(target: BuildTarget, pins: Mapping[str, str]) -> tuple[str, str, str]:

    version: str = pins["CHISEL_FORK_VERSION"]
    suffix: str = target.exe_suffix
    cache_name: str = f"chisel-{version}-{target.dir_name}"
    url: str = CHISEL_URL_TEMPLATE.format(
        version=version, goos=target.goos, goarch=target.goarch, suffix=suffix
    )
    sha_key: str = f"CHISEL_FORK_{target.goos.upper()}_{target.goarch.upper()}_SHA256"
    return cache_name, url, sha_key

def install_chisel(
    target: BuildTarget,
    pins: Mapping[str, str],
    stage_dir: Path,
    out_dir: Path,
    *,
    download: DownloadFunc = download_url,
) -> Path:

    cache_name, url, sha_key = chisel_spec(target, pins)
    cached: Path = fetch(cache_name, url, pins[sha_key], stage_dir, download=download)
    out_dir.mkdir(parents=True, exist_ok=True)
    destination: Path = out_dir / f"chisel{target.exe_suffix}"
    shutil.copyfile(cached, destination)
    destination.chmod(0o755)
    return destination

def _extract_tar_members(archive: Path, destination: Path) -> None:

    with tarfile.open(archive, "r:gz") as tar:
        members: list[tarfile.TarInfo] = tar.getmembers()
        for member in members:
            if member.issym() or member.islnk() or member.isdev():
                raise RuntimeError(f"{archive} 包含符号链接/设备成员：{member.name}")
            parts: tuple[str, ...] = PurePosixPath(member.name).parts
            if member.name.startswith("/") or ".." in parts:
                raise RuntimeError(f"{archive} 包含越出解压目录的成员：{member.name}")
        tar.extractall(destination, members=members)

def ensure_go_toolchain(
    pins: Mapping[str, str],
    stage_dir: Path,
    *,
    download: DownloadFunc = download_url,
) -> Path:

    version: str = pins["GO_VERSION"]
    arch: str = host_arch()
    cache_name: str = f"go{version}-linux-{arch}.tar.gz"
    url: str = GO_URL_TEMPLATE.format(version=version, arch=arch)
    sha_key: str = f"GO_LINUX_{arch.upper()}_SHA256"
    archive: Path = fetch(cache_name, url, pins[sha_key], stage_dir, download=download)

    extract_dir: Path = stage_dir / f"go-toolchain-go{version}"
    go_bin: Path = extract_dir / "go" / "bin" / "go"
    if go_bin.is_file():
        return go_bin

    temporary_dir: Path = stage_dir / f".go-toolchain-go{version}.tmp"
    if temporary_dir.exists():
        shutil.rmtree(temporary_dir)
    temporary_dir.mkdir(parents=True)
    try:
        _extract_tar_members(archive, temporary_dir)
        extracted_bin: Path = temporary_dir / "go" / "bin" / "go"
        if not extracted_bin.is_file():
            raise RuntimeError(f"Go 工具链解压后找不到 go 二进制：{extracted_bin}")
        extracted_bin.chmod(0o755)
        temporary_dir.rename(extract_dir)
    finally:
        if temporary_dir.exists():
            shutil.rmtree(temporary_dir, ignore_errors=True)
    return go_bin

def run_command(argv: Sequence[str], cwd: Path, env: Mapping[str, str]) -> None:

    result: subprocess.CompletedProcess[str] = subprocess.run(
        list(argv), cwd=cwd, env=dict(env), capture_output=True, text=True, check=False
    )
    if result.returncode != 0:
        raise RuntimeError(
            f"命令失败（退出码 {result.returncode}）：{' '.join(argv)}\n"
            f"cwd={cwd}\nstdout={result.stdout}\nstderr={result.stderr}"
        )

def ensure_rsrc(
    pins: Mapping[str, str],
    stage_dir: Path,
    *,
    download: DownloadFunc = download_url,
) -> Path:

    version: str = pins["RSRC_VERSION"]
    arch: str = host_arch()
    cache_name: str = f"rsrc-{version}-linux-{arch}"
    url: str = RSRC_URL_TEMPLATE.format(version=version, arch=arch)
    sha_key: str = f"RSRC_LINUX_{arch.upper()}_SHA256"
    binary: Path = fetch(cache_name, url, pins[sha_key], stage_dir, download=download)
    binary.chmod(0o755)
    return binary

def syso_machine(data: bytes) -> int:

    if len(data) < 2:
        raise ValueError(f"不是 COFF 目标文件（只有 {len(data)} 字节）")
    return int(struct.unpack_from("<H", data)[0])

def generate_windows_syso(
    goarch: str,
    pins: Mapping[str, str],
    dist_dir: Path,
    stage_dir: Path,
    *,
    runner: CommandRunner = run_command,
    download: DownloadFunc = download_url,
) -> Path:

    icon_path: Path = dist_dir / "icons" / ICON_FILE_NAME
    if not icon_path.is_file():
        raise RuntimeError(
            f"找不到 {icon_path}；图标由 gen-icons.py 在编译前生成，缺它说明图标步骤没跑"
        )
    rsrc_bin: Path = ensure_rsrc(pins, stage_dir, download=download)
    syso_path: Path = dist_dir / f"resources_windows_{goarch}.syso"
    runner(
        [str(rsrc_bin), "-arch", goarch, "-ico", str(icon_path), "-o", str(syso_path)],
        dist_dir,
        dict(os.environ),
    )
    machine: int = syso_machine(syso_path.read_bytes())
    expected: int = COFF_MACHINE_NUMBERS[goarch]
    if machine != expected:
        raise RuntimeError(
            f".syso 的 machine 字段 0x{machine:04x} 和目标架构 {goarch}（0x{expected:04x}）"
            f"不一致：{syso_path}"
        )
    return syso_path

def _place_syso(syso_path: Path, package_dir: Path, goarch: str) -> Path:

    package_dir.mkdir(parents=True, exist_ok=True)
    placed: Path = package_dir / f"rsrc_windows_{goarch}.syso"
    shutil.copyfile(syso_path, placed)
    return placed

def go_build_command(
    go_bin: Path,
    target: BuildTarget,
    package: str,
    output: Path,
    version: str,
    *,
    windowsgui: bool,
) -> list[str]:

    ldflags: str = "-X main.version=" + version
    if windowsgui:

        ldflags = "-H windowsgui " + ldflags
    return [
        str(go_bin),
        "build",
        "-ldflags",
        ldflags,
        "-o",
        str(output),
        package,
    ]

def go_build_env(target: BuildTarget) -> dict[str, str]:

    env: dict[str, str] = dict(os.environ)
    env["CGO_ENABLED"] = "0"
    env["GOOS"] = target.goos
    env["GOARCH"] = target.goarch
    return env

def generate_icons(runner: CommandRunner = run_command) -> None:

    runner(
        [sys.executable, str(GEN_ICONS_SCRIPT)],
        TUNNEL_ROOT,
        dict(os.environ),
    )

def compile_target(
    target: BuildTarget,
    pins: Mapping[str, str],
    version: str,
    go_bin: Path,
    go_src_dir: Path,
    dist_dir: Path,
    stage_dir: Path,
    *,
    runner: CommandRunner = run_command,
    download: DownloadFunc = download_url,
) -> None:

    out_dir: Path = dist_dir / target.dir_name
    out_dir.mkdir(parents=True, exist_ok=True)

    install_chisel(target, pins, stage_dir, out_dir, download=download)

    def go_build(package: str, output: Path, *, windowsgui: bool) -> None:

        argv: list[str] = go_build_command(
            go_bin, target, package, output, version, windowsgui=windowsgui
        )
        runner(argv, go_src_dir, go_build_env(target))

    placed_syso: list[Path] = []
    try:
        if target.is_windows:
            syso_path: Path = generate_windows_syso(
                target.goarch, pins, dist_dir, stage_dir, runner=runner, download=download
            )
            cli_package_dir: Path = go_src_dir / "cmd" / "kailash-tunnel-client"
            ui_package_dir: Path = go_src_dir / "cmd" / "kailash-tunnel-client-ui"
            placed_syso.append(_place_syso(syso_path, cli_package_dir, target.goarch))
            go_build(
                "./cmd/kailash-tunnel-client", out_dir / "kailash-tunnel-client.exe", windowsgui=False
            )
            go_build(
                "./cmd/kailash-tunnel-client", out_dir / "kailash-tunnel-clientw.exe", windowsgui=True
            )
            placed_syso.append(_place_syso(syso_path, ui_package_dir, target.goarch))
            go_build(
                "./cmd/kailash-tunnel-client-ui",
                out_dir / "kailash-tunnel-client-ui.exe",
                windowsgui=True,
            )
        else:
            go_build(
                "./cmd/kailash-tunnel-client",
                out_dir / f"kailash-tunnel-client{target.exe_suffix}",
                windowsgui=False,
            )
            go_build(
                "./cmd/kailash-tunnel-client-ui",
                out_dir / f"kailash-tunnel-client-ui{target.exe_suffix}",
                windowsgui=False,
            )
    finally:

        for path in placed_syso:
            path.unlink(missing_ok=True)

def compile_all(
    pins: Mapping[str, str],
    version: str,
    *,
    stage_dir: Path = STAGE_DIR,
    dist_dir: Path = BUILD_DIST_DIR,
    go_src_dir: Path = GO_SRC_DIR,
    runner: CommandRunner = run_command,
    download: DownloadFunc = download_url,
) -> None:

    generate_icons(runner)
    go_bin: Path = ensure_go_toolchain(pins, stage_dir, download=download)
    for target in TARGETS:
        compile_target(
            target,
            pins,
            version,
            go_bin,
            go_src_dir,
            dist_dir,
            stage_dir,
            runner=runner,
            download=download,
        )

MACOS_APP_DIR_NAME: str = "Kailash Tunnel Client.app"

MACOS_CONTENTS_DIR_NAME: str = "Contents"
MACOS_MACOS_DIR_NAME: str = "MacOS"
MACOS_RESOURCES_DIR_NAME: str = "Resources"
MACOS_CLI_BIN_NAME: str = "kailash-tunnel-client"
MACOS_TRAY_BIN_NAME: str = "kailash-tunnel-client-ui"
MACOS_CHISEL_BIN_NAME: str = "chisel"
MACOS_EXECUTABLE_NAMES: tuple[str, ...] = (
    MACOS_CLI_BIN_NAME,
    MACOS_TRAY_BIN_NAME,
    MACOS_CHISEL_BIN_NAME,
)
MACOS_ICON_FILE_NAME: str = "kailash-tunnel-client.icns"
MACOS_INFO_PLIST_TEMPLATE: Path = TUNNEL_ROOT / "packaging" / "macos" / "Info.plist"

MACOS_MIN_SYSTEM_VERSION: str = "13.0"

VERSION_PLACEHOLDER: str = "{{VERSION}}"
MIN_MACOS_PLACEHOLDER: str = "{{MIN_MACOS}}"

def render_info_plist(template_path: Path, version: str, min_macos: str) -> str:

    text: str = template_path.read_text(encoding="utf-8")
    for placeholder, value in (
        (VERSION_PLACEHOLDER, version),
        (MIN_MACOS_PLACEHOLDER, min_macos),
    ):
        if placeholder not in text:
            raise RuntimeError(f"Info.plist 模板 {template_path} 缺少占位符 {placeholder}")
        text = text.replace(placeholder, value)
    if "{{" in text:
        raise RuntimeError(f"Info.plist 渲染后仍有未替换的占位符：{template_path}")
    return text

def _assert_no_bundle_signature(app_path: Path) -> None:

    seal: Path = app_path / MACOS_CONTENTS_DIR_NAME / "_CodeSignature"
    if seal.exists():
        raise RuntimeError(
            f"应用包里出现了整包签名封印 {seal}；设计 §9.4 明确应用包不签名"
            f"（三个可执行文件自带 ad hoc 签名，见 go.dev 与 fork release）"
        )

def assemble_macos_app(
    target: BuildTarget,
    version: str,
    build_dir: Path,
    icons_dir: Path,
    template_path: Path,
    out_dir: Path,
) -> Path:

    if target.goos != "darwin":
        raise RuntimeError(f"只有 darwin 目标能组装 .app，收到 {target.goos}-{target.goarch}")

    missing: list[str] = [
        name for name in MACOS_EXECUTABLE_NAMES if not (build_dir / name).is_file()
    ]
    if missing:
        raise RuntimeError(
            f"{build_dir} 缺少可执行文件 {', '.join(missing)}；"
            f"它们由 compile_target 产出，先编译再组装"
        )
    icon_source: Path = icons_dir / MACOS_ICON_FILE_NAME
    if not icon_source.is_file():
        raise RuntimeError(
            f"找不到 {icon_source}；.icns 由 gen-icons.py 生成，缺它说明图标步骤没跑"
        )

    plist_text: str = render_info_plist(template_path, version, MACOS_MIN_SYSTEM_VERSION)

    app_path: Path = out_dir / MACOS_APP_DIR_NAME
    macos_dir: Path = app_path / MACOS_CONTENTS_DIR_NAME / MACOS_MACOS_DIR_NAME
    resources_dir: Path = app_path / MACOS_CONTENTS_DIR_NAME / MACOS_RESOURCES_DIR_NAME
    macos_dir.mkdir(parents=True, exist_ok=True)
    resources_dir.mkdir(parents=True, exist_ok=True)

    (app_path / MACOS_CONTENTS_DIR_NAME / "Info.plist").write_text(plist_text, encoding="utf-8")
    for name in MACOS_EXECUTABLE_NAMES:
        destination: Path = macos_dir / name
        shutil.copyfile(build_dir / name, destination)
        destination.chmod(0o755)
    shutil.copyfile(icon_source, resources_dir / MACOS_ICON_FILE_NAME)

    _assert_no_bundle_signature(app_path)
    return app_path

ZAPP_URL_TEMPLATE: str = (
    "https://github.com/ironpark/zapp/releases/download/v{version}/zapp_Linux_{arch}.tar.gz"
)
ZAPP_ASSET_ARCH: dict[str, str] = {"amd64": "x86_64", "arm64": "arm64"}

DMG_FILE_NAME_TEMPLATE: str = "kailash-tunnel-client-{version}-macos-{goarch}.dmg"

def ensure_zapp(
    pins: Mapping[str, str],
    stage_dir: Path,
    *,
    download: DownloadFunc = download_url,
) -> Path:

    version: str = pins["ZAPP_VERSION"]
    arch: str = host_arch()
    cache_name: str = f"zapp-{version}-linux-{ZAPP_ASSET_ARCH[arch]}.tar.gz"
    url: str = ZAPP_URL_TEMPLATE.format(version=version, arch=ZAPP_ASSET_ARCH[arch])
    sha_key: str = f"ZAPP_LINUX_{arch.upper()}_SHA256"
    archive: Path = fetch(cache_name, url, pins[sha_key], stage_dir, download=download)

    extract_dir: Path = stage_dir / f"zapp-toolchain-{version}"
    zapp_bin: Path = extract_dir / "zapp"
    if zapp_bin.is_file():
        return zapp_bin

    temporary_dir: Path = stage_dir / f".zapp-toolchain-{version}.tmp"
    if temporary_dir.exists():
        shutil.rmtree(temporary_dir)
    temporary_dir.mkdir(parents=True)
    try:
        _extract_tar_members(archive, temporary_dir)
        extracted_bin: Path = temporary_dir / "zapp"
        if not extracted_bin.is_file():
            raise RuntimeError(f"zapp 压缩包解压后找不到 zapp 二进制：{extract_dir}")
        extracted_bin.chmod(0o755)
        temporary_dir.rename(extract_dir)
    finally:
        if temporary_dir.exists():
            shutil.rmtree(temporary_dir, ignore_errors=True)
    return zapp_bin

def build_macos_dmg(
    target: BuildTarget,
    pins: Mapping[str, str],
    version: str,
    app_path: Path,
    output_dir: Path,
    stage_dir: Path,
    *,
    runner: CommandRunner = run_command,
    download: DownloadFunc = download_url,
) -> Path:

    zapp_bin: Path = ensure_zapp(pins, stage_dir, download=download)
    output_dir.mkdir(parents=True, exist_ok=True)
    dmg_path: Path = output_dir / DMG_FILE_NAME_TEMPLATE.format(
        version=version, goarch=target.goarch
    )
    argv: list[str] = [
        str(zapp_bin),
        "dmg",
        "--no-config",
        "--app",
        str(app_path),
        "--out",
        str(dmg_path),
        "--no-sign",
        "--no-notarize",
    ]
    runner(argv, output_dir, dict(os.environ))
    if not dmg_path.is_file() or dmg_path.stat().st_size == 0:
        raise RuntimeError(f"zapp 未产出 DMG 或产物为空：{dmg_path}")
    return dmg_path

def build_macos_dmgs(
    pins: Mapping[str, str],
    version: str,
    *,
    dist_dir: Path = BUILD_DIST_DIR,
    output_dir: Path = DIST_DIR,
    stage_dir: Path = STAGE_DIR,
    runner: CommandRunner = run_command,
    download: DownloadFunc = download_url,
) -> list[Path]:

    outputs: list[Path] = []
    for target in TARGETS:
        if target.goos != "darwin":
            continue
        app_path: Path = assemble_macos_app(
            target,
            version,
            dist_dir / target.dir_name,
            dist_dir / "icons",
            MACOS_INFO_PLIST_TEMPLATE,
            dist_dir / f"app-{target.dir_name}",
        )
        outputs.append(
            build_macos_dmg(
                target,
                pins,
                version,
                app_path,
                output_dir,
                stage_dir,
                runner=runner,
                download=download,
            )
        )
    return outputs

PACKAGING_LINUX_DIR: Path = TUNNEL_ROOT / "packaging" / "linux"
NFPM_URL_TEMPLATE: str = (
    "https://github.com/goreleaser/nfpm/releases/download/v{version}/"
    "nfpm_{version}_Linux_{asset_arch}.tar.gz"
)

NFPM_ASSET_ARCH: dict[str, str] = {"amd64": "x86_64", "arm64": "arm64"}

DEB_PACKAGES: tuple[tuple[str, str], ...] = (
    ("base.yaml", "kailash-tunnel-client"),
    ("ui.yaml", "kailash-tunnel-client-ui"),
)

NFPM_BINARY_NAME: str = "nfpm"

DEB_BASE_EXPECTED_FILES: dict[str, str] = {
    "usr/lib/kailash-tunnel-client/kailash-tunnel-client": "-rwxr-xr-x",
    "usr/lib/kailash-tunnel-client/chisel": "-rwxr-xr-x",
    "usr/bin/kailash-tunnel-client": "l---------",
    "usr/lib/systemd/system/kailash-tunnel-client.service": "-rw-r--r--",
    "etc/logrotate.d/kailash-tunnel-client": "-rw-r--r--",
    "usr/share/doc/kailash-tunnel-client/copyright": "-rw-r--r--",
}
DEB_UI_EXPECTED_FILES: dict[str, str] = {
    "usr/lib/kailash-tunnel-client/kailash-tunnel-client-ui": "-rwxr-xr-x",
    "usr/share/applications/kailash-tunnel-client.desktop": "-rw-r--r--",
    "etc/xdg/autostart/kailash-tunnel-client-ui.desktop": "-rw-r--r--",
    "usr/share/doc/kailash-tunnel-client-ui/copyright": "-rw-r--r--",
    **{
        f"usr/share/icons/hicolor/{size}x{size}/apps/kailash-tunnel-client.png": "-rw-r--r--"
        for size in (16, 24, 32, 48, 64, 128, 256)
    },
}

HOST_SYSTEMD_UNIT_DIR: Path = Path("/usr/lib/systemd/system")

DebOutputFunc = Callable[[Sequence[str], Path, Mapping[str, str]], str]

def nfpm_spec(pins: Mapping[str, str]) -> tuple[str, str, str]:

    version: str = pins["NFPM_VERSION"]
    arch: str = host_arch()
    cache_name: str = f"nfpm-{version}-linux-{arch}.tar.gz"
    url: str = NFPM_URL_TEMPLATE.format(version=version, asset_arch=NFPM_ASSET_ARCH[arch])
    sha_key: str = f"NFPM_LINUX_{arch.upper()}_SHA256"
    return cache_name, url, sha_key

def ensure_nfpm(
    pins: Mapping[str, str],
    stage_dir: Path,
    *,
    download: DownloadFunc = download_url,
) -> Path:

    version: str = pins["NFPM_VERSION"]
    arch: str = host_arch()
    cache_name, url, sha_key = nfpm_spec(pins)
    archive: Path = fetch(cache_name, url, pins[sha_key], stage_dir, download=download)

    extract_dir: Path = stage_dir / f"nfpm-{version}-linux-{arch}"
    nfpm_bin: Path = extract_dir / NFPM_BINARY_NAME
    if nfpm_bin.is_file():
        return nfpm_bin

    temporary_dir: Path = stage_dir / f".nfpm-{version}-linux-{arch}.tmp"
    if temporary_dir.exists():
        shutil.rmtree(temporary_dir)
    temporary_dir.mkdir(parents=True)
    try:
        _extract_tar_members(archive, temporary_dir)
        extracted_bin: Path = temporary_dir / NFPM_BINARY_NAME
        if not extracted_bin.is_file():
            raise RuntimeError(f"nfpm 归档解压后找不到 {NFPM_BINARY_NAME} 二进制：{archive}")
        extracted_bin.chmod(0o755)
        temporary_dir.rename(extract_dir)
    finally:
        if temporary_dir.exists():
            shutil.rmtree(temporary_dir, ignore_errors=True)
    return nfpm_bin

def deb_command_output(argv: Sequence[str], cwd: Path, env: Mapping[str, str]) -> str:

    result: subprocess.CompletedProcess[str] = subprocess.run(
        list(argv), cwd=cwd, env=dict(env), capture_output=True, text=True, check=False
    )
    if result.returncode != 0:
        raise RuntimeError(
            f"命令失败（退出码 {result.returncode}）：{' '.join(argv)}\n"
            f"cwd={cwd}\nstdout={result.stdout}\nstderr={result.stderr}"
        )
    return result.stdout

def deb_output_name(package_name: str, version: str, arch: str) -> str:

    return f"{package_name}_{version}_{arch}.deb"

def deb_data_members(deb: Path, *, capture: DebOutputFunc = deb_command_output) -> dict[str, str]:

    listing: str = capture(["dpkg-deb", "-c", str(deb)], TUNNEL_ROOT, dict(os.environ))
    members: dict[str, str] = {}
    for line in listing.splitlines():
        if not line.strip():
            continue
        fields: list[str] = line.split(None, 5)
        if len(fields) != 6:
            raise RuntimeError(f"dpkg-deb -c 输出行无法解析：{line!r}（{deb}）")
        mode: str = fields[0]
        path_field: str = fields[5]
        if mode.startswith("d"):
            continue
        path: str = path_field.split(" -> ", 1)[0].removeprefix("./").rstrip("/")
        members[path] = mode
    return members

def deb_control_field(deb: Path, field: str, *, capture: DebOutputFunc = deb_command_output) -> str:

    output: str = capture(["dpkg-deb", "-f", str(deb), field], TUNNEL_ROOT, dict(os.environ))
    return output.strip()

def deb_verify_contents(deb: Path, package_name: str, version: str, arch: str, *, capture: DebOutputFunc = deb_command_output) -> None:

    expected: dict[str, str] = (
        DEB_BASE_EXPECTED_FILES if package_name == "kailash-tunnel-client" else DEB_UI_EXPECTED_FILES
    )
    members: dict[str, str] = deb_data_members(deb, capture=capture)
    missing: list[str] = sorted(set(expected) - set(members))
    extra: list[str] = sorted(set(members) - set(expected))
    if missing or extra:
        raise RuntimeError(
            f"{deb.name} 的数据成员与设计 §8.2 期望文件表不符："
            f"缺失 {missing}，多余 {extra}"
        )
    for path in sorted(expected):
        if members[path] != expected[path]:
            raise RuntimeError(
                f"{deb.name} 里 {path} 的权限位是 {members[path]}，期望 {expected[path]}"
            )

    actual_version: str = deb_control_field(deb, "Version", capture=capture)
    if actual_version != version:
        raise RuntimeError(f"{deb.name} 的 Version 是 {actual_version!r}，期望注入的 {version!r}")
    actual_arch: str = deb_control_field(deb, "Architecture", capture=capture)
    if actual_arch != arch:
        raise RuntimeError(f"{deb.name} 的 Architecture 是 {actual_arch!r}，期望注入的 {arch!r}")

    actual_depends: str = deb_control_field(deb, "Depends", capture=capture)
    wanted_depends: str = (
        "" if package_name == "kailash-tunnel-client"
        else f"kailash-tunnel-client (= {version}), libgtk-4-1 (>= 4.14)"
    )
    if actual_depends != wanted_depends:
        raise RuntimeError(
            f"{deb.name} 的 Depends 是 {actual_depends!r}，期望 {wanted_depends!r}"
        )

def deb_verify_systemd_unit(deb: Path, *, runner: CommandRunner = run_command) -> None:

    root: Path = Path(tempfile.mkdtemp(prefix="deb-verify-root."))
    try:
        runner(["dpkg-deb", "-x", str(deb), str(root)], TUNNEL_ROOT, dict(os.environ))
        shutil.copytree(HOST_SYSTEMD_UNIT_DIR, root / "usr/lib/systemd/system", dirs_exist_ok=True)
        runner(
            [
                "systemd-analyze", "verify", f"--root={root}",
                "/usr/lib/systemd/system/kailash-tunnel-client.service",
            ],
            TUNNEL_ROOT,
            dict(os.environ),
        )
    finally:
        shutil.rmtree(root, ignore_errors=True)

def package_deb(
    config_name: str,
    package_name: str,
    version: str,
    arch: str,
    nfpm_bin: Path,
    dist_dir: Path,
    *,
    runner: CommandRunner = run_command,
) -> Path:

    if version.startswith("v"):
        raise ValueError(f"deb 版本不能带 v 前缀（nfpm 会把它当版本的一部分）：{version!r}")
    dist_dir.mkdir(parents=True, exist_ok=True)
    env: dict[str, str] = dict(os.environ)
    env["VERSION"] = version
    env["ARCH"] = arch
    runner(
        [str(nfpm_bin), "package", "-f", config_name, "-p", "deb", "-t", str(dist_dir)],
        PACKAGING_LINUX_DIR,
        env,
    )
    output: Path = dist_dir / deb_output_name(package_name, version, arch)
    if not output.is_file():
        raise RuntimeError(
            f"nfpm 没有按设计 §9.2 的名字产出：期望 {output}（检查 nfpm 配置的 name/版本注入）"
        )
    return output

def package_all_debs(
    pins: Mapping[str, str],
    version: str,
    *,
    stage_dir: Path = STAGE_DIR,
    dist_dir: Path = DIST_DIR,
    runner: CommandRunner = run_command,
    capture: DebOutputFunc = deb_command_output,
    download: DownloadFunc = download_url,
) -> list[Path]:

    nfpm_bin: Path = ensure_nfpm(pins, stage_dir, download=download)
    outputs: list[Path] = []
    for target in TARGETS:
        if target.goos != "linux":
            continue
        for config_name, package_name in DEB_PACKAGES:
            deb: Path = package_deb(
                config_name, package_name, version, target.goarch, nfpm_bin, dist_dir, runner=runner
            )
            deb_verify_contents(deb, package_name, version, target.goarch, capture=capture)
            if package_name == "kailash-tunnel-client":
                deb_verify_systemd_unit(deb, runner=runner)
            outputs.append(deb)
    return outputs

TARBALL_TOP_DIR: str = "kailash-tunnel-client"

TARBALL_EXECUTABLE_NAMES: tuple[str, str, str] = (
    "kailash-tunnel-client",
    "kailash-tunnel-client-ui",
    "chisel",
)
TARBALL_README_NAME: str = "README.md"

TARBALL_README_SOURCE: Path = PACKAGING_LINUX_DIR / "tarball-README.md"

def targz_output_name(version: str, arch: str) -> str:

    return f"kailash-tunnel-client-{version}-linux-{arch}.tar.gz"

def package_linux_targz(
    version: str,
    arch: str,
    dist_dir: Path = BUILD_DIST_DIR,
    output_dir: Path = DIST_DIR,
) -> Path:

    build_dir: Path = dist_dir / f"linux-{arch}"
    sources: dict[str, Path] = {
        name: build_dir / name for name in (*TARBALL_EXECUTABLE_NAMES, TARBALL_README_NAME)
    }
    sources[TARBALL_README_NAME] = TARBALL_README_SOURCE
    for name, path in sources.items():
        if not path.is_file():
            raise RuntimeError(f"压缩包输入缺失：{name}（{path}）——先编译或补齐再打包")

    output_dir.mkdir(parents=True, exist_ok=True)
    output: Path = output_dir / targz_output_name(version, arch)
    with tarfile.open(output, "w:gz") as tar:
        directory: tarfile.TarInfo = tarfile.TarInfo(TARBALL_TOP_DIR)
        directory.type = tarfile.DIRTYPE
        directory.mode = 0o755
        directory.uid = directory.gid = 0
        directory.uname = directory.gname = ""
        tar.addfile(directory)
        for name in (*TARBALL_EXECUTABLE_NAMES, TARBALL_README_NAME):
            source: Path = sources[name]
            info: tarfile.TarInfo = tar.gettarinfo(str(source), arcname=f"{TARBALL_TOP_DIR}/{name}")

            info.mode = 0o755 if name in TARBALL_EXECUTABLE_NAMES else 0o644
            info.uid = info.gid = 0
            info.uname = info.gname = ""
            with source.open("rb") as handle:
                tar.addfile(info, handle)
    return output

def package_all_targzs(
    version: str,
    *,
    dist_dir: Path = BUILD_DIST_DIR,
    output_dir: Path = DIST_DIR,
) -> list[Path]:

    return [
        package_linux_targz(version, target.goarch, dist_dir, output_dir)
        for target in TARGETS
        if target.goos == "linux"
    ]

MSI_UPGRADE_CODES: dict[str, str] = {
    "amd64": "{E3B64705-A5C1-4659-B592-EA820AE2D86B}",
    "arm64": "{CD8A462D-4982-4C7E-B47C-F4FB6FE7CB6E}",
}

MSI_CONFIG_DIR: Path = TUNNEL_ROOT / "packaging" / "windows"
MSI_CONFIG_TEMPLATE: Path = MSI_CONFIG_DIR / "base.yaml"

MSI_UPGRADE_CODE_PLACEHOLDER: str = "${MSI_UPGRADE_CODE}"
MSI_RENDER_DIR: Path = TUNNEL_ROOT / "dist" / "msi"

MSI_OUTPUT_DIR: Path = TUNNEL_ROOT / "dist" / "packages"

MSI_PACKAGE_EXES: tuple[str, ...] = (
    "kailash-tunnel-client.exe",
    "kailash-tunnel-clientw.exe",
    "kailash-tunnel-client-ui.exe",
    "chisel.exe",
)

def msi_render_config(
    arch: str,
    *,
    template: Path = MSI_CONFIG_TEMPLATE,
    render_dir: Path = MSI_RENDER_DIR,
) -> Path:

    if arch not in MSI_UPGRADE_CODES:
        raise RuntimeError(
            f"没有架构 {arch} 的升级码（已知：{', '.join(sorted(MSI_UPGRADE_CODES))}）"
        )
    text: str = template.read_text(encoding="utf-8")
    count: int = text.count(MSI_UPGRADE_CODE_PLACEHOLDER)
    if count != 1:
        raise RuntimeError(
            f"{template} 里 {MSI_UPGRADE_CODE_PLACEHOLDER} 出现 {count} 次（应恰好 1 次）,"
            "模板被改坏了"
        )
    rendered: str = text.replace(
        MSI_UPGRADE_CODE_PLACEHOLDER, MSI_UPGRADE_CODES[arch]
    )
    render_dir.mkdir(parents=True, exist_ok=True)
    destination: Path = render_dir / f"windows-{arch}.nfpm.yaml"
    destination.write_text(rendered, encoding="utf-8")
    return destination

def msi_package(
    target: BuildTarget,
    pins: Mapping[str, str],
    version: str,
    *,
    stage_dir: Path = STAGE_DIR,
    dist_dir: Path = BUILD_DIST_DIR,
    output_dir: Path = MSI_OUTPUT_DIR,
    render_dir: Path = MSI_RENDER_DIR,
    runner: CommandRunner = run_command,
    download: DownloadFunc = download_url,
) -> Path:

    if not target.is_windows:
        raise ValueError(f"msi_package 只接受 Windows 目标，收到 {target.dir_name}")
    build_dir: Path = dist_dir / target.dir_name
    missing: list[str] = [
        name for name in MSI_PACKAGE_EXES if not (build_dir / name).is_file()
    ]
    if missing:
        raise RuntimeError(
            f"{build_dir} 缺少打包输入（先跑编译，--compile-only）：{', '.join(missing)}"
        )
    nfpm_bin: Path = ensure_nfpm(pins, stage_dir, download=download)
    rendered: Path = msi_render_config(target.goarch, render_dir=render_dir)
    env: dict[str, str] = dict(os.environ)
    env["VERSION"] = version
    env["ARCH"] = target.goarch
    output_dir.mkdir(parents=True, exist_ok=True)
    out_path: Path = output_dir / f"kailash-tunnel-client-{version}-win-{target.goarch}.msi"
    runner(
        [str(nfpm_bin), "package", "-p", "msi", "-f", str(rendered), "-t", str(out_path)],
        MSI_CONFIG_DIR,
        env,
    )
    return out_path

def _msi_msiinfo_output(
    msiinfo: Path, argv: Sequence[str], env: Mapping[str, str] | None
) -> str:

    merged_env: dict[str, str] = dict(os.environ)
    if env is not None:
        merged_env.update(env)
    result: subprocess.CompletedProcess[str] = subprocess.run(
        [str(msiinfo), *argv], capture_output=True, text=True, check=False, env=merged_env
    )
    if result.returncode != 0:
        raise RuntimeError(
            f"msiinfo {' '.join(argv)} 失败（退出码 {result.returncode}）：{result.stderr}"
        )
    return result.stdout.replace("\r", "")

def msi_export_table(msi_path: Path, table: str, *, msiinfo: Path, env: Mapping[str, str] | None = None) -> str:

    return _msi_msiinfo_output(msiinfo, ["export", str(msi_path), table], env)

def _msi_table_rows(table_text: str) -> list[list[str]]:

    rows: list[list[str]] = []
    for line in table_text.split("\n")[3:]:
        if not line:
            continue
        rows.append(line.split("\t"))
    return rows

def _msi_property(properties: list[list[str]], name: str) -> str:

    for row in properties:
        if len(row) >= 2 and row[0] == name:
            return row[1]
    return ""

def _msi_decode_script(custom_action_target: str) -> bytes:

    match: re.Match[str] | None = re.search(r"-EncodedCommand\s+(\S+)", custom_action_target)
    if match is None:
        raise RuntimeError(f"自定义动作 Target 里没有 -EncodedCommand：{custom_action_target[:80]}…")
    boot: str = base64.b64decode(match.group(1)).decode("utf-16-le")
    inner: re.Match[str] | None = re.search(r"FromBase64String\('([^']+)'\)", boot)
    if inner is None:
        raise RuntimeError("PowerShell 引导段里没有 FromBase64String 内嵌脚本")
    return base64.b64decode(inner.group(1))

def _msi_control_license(control_text: str, license_text: str) -> str:

    license_first: str = license_text.rstrip("\n").split("\n", 1)[0]
    license_last: str = license_text.rstrip("\n").rsplit("\n", 1)[-1]
    lines: list[str] = control_text.split("\n")
    start: int | None = None
    end: int | None = None
    for index, line in enumerate(lines):
        if start is None and license_first in line:
            start = index
        if start is not None and line.rstrip("\t") == license_last:
            end = index
            break
    if start is None or end is None:
        raise RuntimeError("Control 表里找不到许可框文字的首行或末行")
    segment: list[str] = lines[start : end + 1]

    segment[0] = license_first
    segment[-1] = license_last
    return "\n".join(segment)

def msi_verify_package(
    msi_path: Path,
    *,
    version: str,
    arch: str,
    msiinfo: Path,
    license_path: Path,
    scripts_dir: Path = MSI_CONFIG_DIR,
    env: Mapping[str, str] | None = None,
) -> None:

    if arch not in MSI_UPGRADE_CODES:
        raise RuntimeError(f"未知架构 {arch}，没有对应的升级码可核对")

    properties: list[list[str]] = _msi_table_rows(msi_export_table(msi_path, "Property", msiinfo=msiinfo, env=env))
    forbidden: list[str] = [name for name, _ in properties if name in ("ALLUSERS", "MSIINSTALLPERUSER")]
    if forbidden:
        raise RuntimeError(f"属性表出现了按机器安装的属性：{', '.join(forbidden)}（第 3 项）")
    product_version: str = _msi_property(properties, "ProductVersion")
    if product_version != version:
        raise RuntimeError(f"ProductVersion={product_version!r}，应为注入的 {version!r}（第 4 项）")
    upgrade_code: str = _msi_property(properties, "UpgradeCode")
    if upgrade_code != MSI_UPGRADE_CODES[arch]:
        raise RuntimeError(
            f"UpgradeCode={upgrade_code!r}，应为 {arch} 写死的 {MSI_UPGRADE_CODES[arch]!r}（第 5 项）"
        )
    suminfo: str = _msi_msiinfo_output(msiinfo, ["suminfo", str(msi_path)], env)
    if not any(line.startswith("Source: 10") for line in suminfo.split("\n")):
        raise RuntimeError(
            f"摘要信息字数统计不是 10（不需要提权标志缺失），suminfo 输出：\n{suminfo}（第 3 项）"
        )

    file_rows: list[list[str]] = _msi_table_rows(msi_export_table(msi_path, "File", msiinfo=msiinfo, env=env))
    long_names: set[str] = set()
    component_of: dict[str, str] = {}
    for row in file_rows:
        if len(row) < 3:
            continue
        file_name: str = row[2].split("|")[-1]
        long_names.add(file_name)
        component_of[file_name] = row[1]
    expected_files: set[str] = set(MSI_PACKAGE_EXES) | {"LICENSE"}
    if long_names != expected_files:
        raise RuntimeError(
            f"文件表内容不符：实际 {sorted(long_names)}，应为 {sorted(expected_files)}（第 1 项）"
        )
    component_rows: list[list[str]] = _msi_table_rows(
        msi_export_table(msi_path, "Component", msiinfo=msiinfo, env=env)
    )
    component_dirs: dict[str, str] = {
        row[0]: row[2] for row in component_rows if len(row) >= 3
    }
    bad_dirs: list[str] = [
        f"{name}->{component_of[name]}={component_dirs.get(component_of[name])}"
        for name in sorted(expected_files)
        if component_dirs.get(component_of[name]) != "INSTALLFOLDER"
    ]
    if bad_dirs:
        raise RuntimeError(f"文件组件没有全落 INSTALLFOLDER：{'; '.join(bad_dirs)}（第 1 项）")
    directory_rows: list[list[str]] = _msi_table_rows(
        msi_export_table(msi_path, "Directory", msiinfo=msiinfo, env=env)
    )
    install_folder_default: str = next(
        (row[2] for row in directory_rows if row and row[0] == "INSTALLFOLDER"), ""
    )
    if not install_folder_default.endswith("|Kailash Tunnel Client"):
        raise RuntimeError(
            f"目录表 INSTALLFOLDER 的 DefaultDir={install_folder_default!r}，"
            "应以 Kailash Tunnel Client 结尾（第 1 项）"
        )

    license_text: str = license_path.read_text(encoding="utf-8")
    control_text: str = msi_export_table(msi_path, "Control", msiinfo=msiinfo, env=env)
    embedded: str = _msi_control_license(control_text, license_text)
    if embedded != license_text.rstrip("\n"):
        raise RuntimeError("控件表许可框文字与 LICENSE 不逐字相同（第 2 项）")

    registry_rows: list[list[str]] = _msi_table_rows(
        msi_export_table(msi_path, "Registry", msiinfo=msiinfo, env=env)
    )
    if len(registry_rows) != 1:
        raise RuntimeError(
            f"注册表表有 {len(registry_rows)} 行数据，应只有 nfpm 记安装位置的一行（第 6 项）"
        )
    registry_row: list[str] = registry_rows[0]
    if len(registry_row) < 5 or registry_row[3] != "InstallFolder":
        raise RuntimeError(
            f"注册表表唯一一行不是 InstallFolder 记录：{registry_row}（第 6 项）"
        )
    if f"Software\\nFPM\\MSI\\{MSI_UPGRADE_CODES[arch]}\\" not in registry_row[2]:
        raise RuntimeError(
            f"注册表 Key {registry_row[2]!r} 不含本架构升级码路径（第 6 项）"
        )

    custom_rows: list[list[str]] = _msi_table_rows(
        msi_export_table(msi_path, "CustomAction", msiinfo=msiinfo, env=env)
    )
    expected_scripts: dict[str, str] = {
        "NfpmPreInstall": "preinstall.bat",
        "NfpmPostInstall": "postinstall.bat",
        "NfpmPreRemove": "preremove.bat",
    }
    custom_by_name: dict[str, str] = {
        row[0]: row[3] for row in custom_rows if len(row) >= 4
    }
    for action, script_name in expected_scripts.items():
        target_text: str | None = custom_by_name.get(action)
        if target_text is None:
            raise RuntimeError(f"自定义动作表缺 {action}（第 7 项）")
        script: bytes = _msi_decode_script(target_text)
        wanted: bytes = (scripts_dir / script_name).read_bytes()
        if script != wanted:
            raise RuntimeError(
                f"{action} 内嵌脚本和 {script_name} 不一致"
                f"（包内 {len(script)} 字节，文件 {len(wanted)} 字节）（第 7 项）"
            )
        decoded: str = script.decode("ascii")
        if "[INSTALLFOLDER]" in decoded:
            raise RuntimeError(f"{action} 的脚本里残留 [INSTALLFOLDER]（第 7 项）")
        if "%LOCALAPPDATA%\\Programs\\Kailash Tunnel Client\\" not in decoded:
            raise RuntimeError(
                f"{action} 的脚本没有写死的安装路径 %LOCALAPPDATA%\\Programs\\Kailash Tunnel Client\\（第 7 项）"
            )

    sequence_rows: list[list[str]] = _msi_table_rows(
        msi_export_table(msi_path, "InstallExecuteSequence", msiinfo=msiinfo, env=env)
    )
    expected_sequence: dict[str, tuple[str, str]] = {
        "NfpmPreInstall": ("3999", "NOT Installed"),
        "NfpmPostInstall": ("4001", "NOT Installed"),
        "NfpmPreRemove": ("3499", 'REMOVE="ALL" AND NOT UPGRADINGPRODUCTCODE'),
    }
    sequence_by_name: dict[str, tuple[str, str]] = {
        row[0]: (row[2], row[1]) for row in sequence_rows if len(row) >= 3
    }
    for action, (sequence, condition) in expected_sequence.items():
        actual: tuple[str, str] | None = sequence_by_name.get(action)
        if actual != (sequence, condition):
            raise RuntimeError(
                f"{action} 的序号/条件实际 {actual}，应为 ({sequence!r}, {condition!r})（第 8 项）"
            )

def main(argv: Sequence[str] | None = None) -> None:

    parser: argparse.ArgumentParser = argparse.ArgumentParser(
        prog="build-packages.py", description="构建 tunnel-client 的全部原生安装包。"
    )
    parser.add_argument(
        "--compile-only",
        action="store_true",
        help="只交叉编译不打包（调试用）",
    )
    parser.add_argument("--version", help="版本号，注入 Go 程序的 version 输出")
    args: argparse.Namespace = parser.parse_args(argv)
    if not args.compile_only:
        parser.error("目前只支持 --compile-only；完整主流程在计划 D Task 10 接线")
    if not args.version:
        parser.error("--compile-only 需要 --version <版本号>")
    pins: dict[str, str] = read_pins(PINS_PATH)
    compile_all(pins, args.version)
    print(f"六个目标编译完成（版本 {args.version}），产物在 {BUILD_DIST_DIR}/")

if __name__ == "__main__":
    main()
