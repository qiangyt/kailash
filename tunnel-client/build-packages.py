#
# Copyright (c) 2026 Yiting Qiang
# SPDX-License-Identifier: BUSL-1.1
#

from __future__ import annotations

import argparse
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

PACKAGING_LINUX_DIR: Path = TUNNEL_ROOT / "packaging" / "linux"
DIST_DIR: Path = TUNNEL_ROOT / "dist"
NFPM_URL_TEMPLATE: str = (
    "https://github.com/goreleaser/nfpm/releases/download/v{version}/"
    "nfpm_{version}_Linux_{release_arch}.tar.gz"
)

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
    release_arch: str = {"amd64": "x86_64", "arm64": "aarch64"}[arch]
    cache_name: str = f"nfpm-{version}-linux-{arch}.tar.gz"
    url: str = NFPM_URL_TEMPLATE.format(version=version, release_arch=release_arch)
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

if __name__ == "__main__":
    main()
