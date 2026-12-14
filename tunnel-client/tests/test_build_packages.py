#
# Copyright (c) 2026 Yiting Qiang
# SPDX-License-Identifier: BUSL-1.1
#

from __future__ import annotations

import argparse
import hashlib
import importlib.util
import io
import plistlib
import re
from importlib.machinery import ModuleSpec
from pathlib import Path
from types import ModuleType
from typing import Any, Mapping, Protocol, Sequence, cast
import shutil
import struct
import sys
import tarfile

import pytest

BUILD_PACKAGES_PATH: Path = Path(__file__).resolve().parents[1] / "build-packages.py"

REQUIRED_KEYS: tuple[str, ...] = (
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
)

class Downloader(Protocol):

    def __call__(self, url: str, destination: Path) -> None: ...

class CommandRunner(Protocol):

    def __call__(self, argv: Sequence[str], cwd: Path, env: Mapping[str, str]) -> None: ...

class OutputCapture(Protocol):

    def __call__(self, argv: Sequence[str], cwd: Path, env: Mapping[str, str]) -> str: ...

class BuildPackages(Protocol):

    TARGETS: Sequence[Any]

    MSI_UPGRADE_CODES: Mapping[str, str]

    MSI_PACKAGE_EXES: Sequence[str]

    MSI_CONFIG_DIR: Path

    def read_pins(self, path: Path) -> dict[str, str]: ...

    def fetch(
        self,
        name: str,
        url: str,
        sha256: str,
        stage_dir: Path,
        *,
        download: Downloader,
    ) -> Path: ...

    def host_arch(self) -> str: ...

    def chisel_spec(self, target: Any, pins: Mapping[str, str]) -> tuple[str, str, str]: ...

    def install_chisel(
        self,
        target: Any,
        pins: Mapping[str, str],
        stage_dir: Path,
        out_dir: Path,
        *,
        download: Downloader,
    ) -> Path: ...

    def ensure_go_toolchain(
        self,
        pins: Mapping[str, str],
        stage_dir: Path,
        *,
        download: Downloader,
    ) -> Path: ...

    def ensure_rsrc(
        self,
        pins: Mapping[str, str],
        stage_dir: Path,
        *,
        download: Downloader,
    ) -> Path: ...

    def syso_machine(self, data: bytes) -> int: ...

    def generate_windows_syso(
        self,
        goarch: str,
        pins: Mapping[str, str],
        dist_dir: Path,
        stage_dir: Path,
        *,
        runner: CommandRunner = ...,
        download: Downloader = ...,
    ) -> Path: ...

    def go_build_command(
        self,
        go_bin: Path,
        target: Any,
        package: str,
        output: Path,
        version: str,
        *,
        windowsgui: bool,
    ) -> list[str]: ...

    def compile_all(
        self,
        pins: Mapping[str, str],
        version: str,
        *,
        stage_dir: Path = ...,
        dist_dir: Path = ...,
        go_src_dir: Path = ...,
        runner: CommandRunner = ...,
        download: Downloader = ...,
    ) -> None: ...

    DEB_BASE_EXPECTED_FILES: Mapping[str, str]
    DEB_UI_EXPECTED_FILES: Mapping[str, str]
    TARBALL_TOP_DIR: str
    TARBALL_EXECUTABLE_NAMES: Sequence[str]
    TARBALL_README_SOURCE: Path

    def nfpm_spec(self, pins: Mapping[str, str]) -> tuple[str, str, str]: ...

    def ensure_nfpm(
        self,
        pins: Mapping[str, str],
        stage_dir: Path,
        *,
        download: Downloader = ...,
    ) -> Path: ...

    def deb_output_name(self, package_name: str, version: str, arch: str) -> str: ...

    def deb_data_members(self, deb: Path, *, capture: OutputCapture = ...) -> dict[str, str]: ...

    def deb_control_field(
        self, deb: Path, field: str, *, capture: OutputCapture = ...
    ) -> str: ...

    def deb_verify_contents(
        self,
        deb: Path,
        package_name: str,
        version: str,
        arch: str,
        *,
        capture: OutputCapture = ...,
    ) -> None: ...

    def deb_verify_systemd_unit(self, deb: Path, *, runner: CommandRunner = ...) -> None: ...

    def package_deb(
        self,
        config_name: str,
        package_name: str,
        version: str,
        arch: str,
        nfpm_bin: Path,
        dist_dir: Path,
        *,
        runner: CommandRunner = ...,
    ) -> Path: ...

    def package_all_debs(
        self,
        pins: Mapping[str, str],
        version: str,
        *,
        stage_dir: Path = ...,
        dist_dir: Path = ...,
        runner: CommandRunner = ...,
        capture: OutputCapture = ...,
        download: Downloader = ...,
    ) -> list[Path]: ...

    def targz_output_name(self, version: str, arch: str) -> str: ...

    def package_linux_targz(
        self,
        version: str,
        arch: str,
        dist_dir: Path = ...,
        output_dir: Path = ...,
    ) -> Path: ...

    def package_all_targzs(
        self,
        version: str,
        *,
        dist_dir: Path = ...,
        output_dir: Path = ...,
    ) -> list[Path]: ...

    def msi_render_config(
        self,
        arch: str,
        *,
        template: Path = ...,
        render_dir: Path = ...,
    ) -> Path: ...

    def msi_package(
        self,
        target: Any,
        pins: Mapping[str, str],
        version: str,
        *,
        stage_dir: Path = ...,
        dist_dir: Path = ...,
        output_dir: Path = ...,
        render_dir: Path = ...,
        runner: CommandRunner = ...,
        download: Downloader = ...,
    ) -> Path: ...

    PLATFORMS: Sequence[str]
    MAVEN_CONFIG_PATH: Path
    DEFAULT_MSIINFO_PATH: Path
    CHECKSUMS_FILE_NAME: str

    def read_maven_version(self, path: Path) -> str: ...

    def compile_platforms(
        self,
        platforms: Sequence[str],
        pins: Mapping[str, str],
        version: str,
        *,
        stage_dir: Path = ...,
        dist_dir: Path = ...,
        go_src_dir: Path = ...,
        runner: CommandRunner = ...,
        download: Downloader = ...,
    ) -> None: ...

    def platform_input_files(
        self,
        platform: str,
        *,
        tunnel_root: Path = ...,
        repo_root: Path = ...,
    ) -> list[Path]: ...

    def compute_platform_fingerprint(
        self,
        platform: str,
        version: str,
        *,
        tunnel_root: Path = ...,
        repo_root: Path = ...,
    ) -> str: ...

    def fingerprint_file_path(self, platform: str, dist_dir: Path) -> Path: ...

    def platform_artifact_names(self, platform: str, version: str) -> list[str]: ...

    def msi_output_name(self, version: str, arch: str) -> str: ...

    def all_artifact_names(self, version: str) -> list[str]: ...

    def platform_artifacts_present(
        self, platform: str, version: str, dist_dir: Path
    ) -> bool: ...

    def resolve_msiinfo(self) -> Path: ...

    def assert_built_cli_version(
        self, version: str, *, capture: OutputCapture = ...
    ) -> None: ...

    def assert_app_plist_versions(self, version: str) -> None: ...

    def package_platform(
        self,
        platform: str,
        pins: Mapping[str, str],
        version: str,
        *,
        runner: CommandRunner = ...,
        download: Downloader = ...,
        capture: OutputCapture = ...,
        output_dir: Path = ...,
    ) -> None: ...

    def build_selected_platforms(
        self,
        selected: Sequence[str],
        pins: Mapping[str, str],
        version: str,
        *,
        runner: CommandRunner = ...,
        download: Downloader = ...,
        capture: OutputCapture = ...,
        dist_dir: Path = ...,
    ) -> list[str]: ...

    def write_checksums(
        self, artifact_names: Sequence[str], output_dir: Path
    ) -> Path: ...

    def assert_release_files_complete(
        self,
        selected: Sequence[str],
        version: str,
        output_dir: Path,
        *,
        include_checksums: bool,
    ) -> None: ...

    def finalize_outputs(
        self, selected: Sequence[str], version: str, *, output_dir: Path = ...
    ) -> None: ...

    def make_arg_parser(self) -> argparse.ArgumentParser: ...

    def selected_platforms(self, args: argparse.Namespace) -> list[str]: ...

    def main(self, argv: Sequence[str] | None = None) -> None: ...

def load_module() -> ModuleType:

    spec: ModuleSpec | None = importlib.util.spec_from_file_location(
        "tunnel_client_build_packages_under_test", BUILD_PACKAGES_PATH
    )
    assert spec is not None and spec.loader is not None
    module: ModuleType = importlib.util.module_from_spec(spec)
    sys.modules[spec.name] = module
    spec.loader.exec_module(module)
    return module

class FakeDownloader:

    def __init__(self, content: bytes, error: OSError | None = None) -> None:
        self.content: bytes = content
        self.error: OSError | None = error
        self.calls: list[tuple[str, Path]] = []

    def __call__(self, url: str, destination: Path) -> None:

        self.calls.append((url, destination))
        if self.error is not None:
            raise self.error
        destination.write_bytes(self.content)

def sha256(content: bytes) -> str:

    return hashlib.sha256(content).hexdigest()

def valid_pins_text() -> str:

    return "\n".join(f"{key}=value-{index}" for index, key in enumerate(REQUIRED_KEYS)) + "\n"

def test_cache_hit_does_not_download(tmp_path: Path) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    stage: Path = tmp_path / "stage"
    stage.mkdir()
    cached: Path = stage / "tool-1.0.tar.gz"
    cached.write_bytes(b"cached")
    downloader: FakeDownloader = FakeDownloader(b"replacement")

    result: Path = build.fetch(
        "tool-1.0.tar.gz", "https://example.test/tool", sha256(b"cached"), stage, download=downloader
    )

    assert result == cached
    assert cached.read_bytes() == b"cached"
    assert downloader.calls == []

def test_bad_cache_is_deleted_and_downloaded_again(tmp_path: Path) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    stage: Path = tmp_path / "stage"
    stage.mkdir()
    cached: Path = stage / "tool-1.0.tar.gz"
    cached.write_bytes(b"bad cache")
    downloader: FakeDownloader = FakeDownloader(b"good")
    calls: list[tuple[str, Path]] = []

    def download(url: str, destination: Path) -> None:

        assert not cached.exists()
        calls.append((url, destination))
        downloader(url, destination)

    result: Path = build.fetch(
        "tool-1.0.tar.gz", "https://example.test/tool", sha256(b"good"), stage, download=download
    )

    assert result == cached
    assert cached.read_bytes() == b"good"
    assert len(calls) == 1
    assert len(downloader.calls) == 1

def test_cache_miss_downloads(tmp_path: Path) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    stage: Path = tmp_path / "stage"
    downloader: FakeDownloader = FakeDownloader(b"good")

    result: Path = build.fetch(
        "tool-1.0.tar.gz", "https://example.test/tool", sha256(b"good"), stage, download=downloader
    )

    assert result == stage / "tool-1.0.tar.gz"
    assert result.read_bytes() == b"good"
    assert len(downloader.calls) == 1

def test_bad_download_reports_context_and_cleans_temporary_file(tmp_path: Path) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    stage: Path = tmp_path / "stage"
    downloader: FakeDownloader = FakeDownloader(b"bad")
    expected: str = sha256(b"good")

    with pytest.raises(RuntimeError) as error:
        build.fetch(
            "tool-1.0.tar.gz", "https://example.test/tool", expected, stage, download=downloader
        )

    message: str = str(error.value)
    assert "tool-1.0.tar.gz" in message
    assert "https://example.test/tool" in message
    assert expected in message
    assert sha256(b"bad") in message
    assert list(stage.iterdir()) == []

def test_download_failure_reports_expected_hash_and_cleans_partial_write(tmp_path: Path) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    stage: Path = tmp_path / "stage"
    expected: str = sha256(b"good")

    def partial_download(url: str, destination: Path) -> None:

        destination.write_bytes(b"partial")
        raise OSError("connection reset")

    with pytest.raises(RuntimeError) as error:
        build.fetch(
            "tool-1.0.tar.gz",
            "https://example.test/tool",
            expected,
            stage,
            download=partial_download,
        )

    message: str = str(error.value)
    assert "tool-1.0.tar.gz" in message
    assert "https://example.test/tool" in message
    assert expected in message
    assert "connection reset" in message
    assert list(stage.iterdir()) == []

@pytest.mark.parametrize("name", ["../outside.bin", "sub/tool.bin", "sub\\tool.bin", "", ".", ".."])
def test_fetch_rejects_names_outside_stage(tmp_path: Path, name: str) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    stage: Path = tmp_path / "stage"
    stage.mkdir()
    outside: Path = tmp_path / "outside.bin"
    outside.write_bytes(b"outside")
    downloader: FakeDownloader = FakeDownloader(b"good")

    with pytest.raises(ValueError, match="name"):
        build.fetch(name, "https://example.test/tool", sha256(b"good"), stage, download=downloader)

    assert outside.read_bytes() == b"outside"
    assert downloader.calls == []

def test_fetch_rejects_absolute_name(tmp_path: Path) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    stage: Path = tmp_path / "stage"
    outside: Path = tmp_path / "outside.bin"
    outside.write_bytes(b"outside")
    downloader: FakeDownloader = FakeDownloader(b"good")

    with pytest.raises(ValueError, match="name"):
        build.fetch(str(outside), "https://example.test/tool", sha256(b"good"), stage, download=downloader)

    assert outside.read_bytes() == b"outside"
    assert downloader.calls == []

def test_read_pins_accepts_comments_and_blank_lines(tmp_path: Path) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    path: Path = tmp_path / "pins.env"
    path.write_text("# tools\n\n" + valid_pins_text(), encoding="utf-8")

    pins: dict[str, str] = build.read_pins(path)

    assert set(pins) == set(REQUIRED_KEYS)
    assert pins["GO_VERSION"] == "value-7"

def test_read_pins_rejects_missing_key(tmp_path: Path) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    path: Path = tmp_path / "pins.env"
    lines: list[str] = valid_pins_text().splitlines()
    path.write_text("\n".join(line for line in lines if not line.startswith("GO_VERSION=")), encoding="utf-8")

    with pytest.raises(ValueError, match="GO_VERSION"):
        build.read_pins(path)

def test_read_pins_rejects_empty_value(tmp_path: Path) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    path: Path = tmp_path / "pins.env"
    path.write_text(valid_pins_text().replace("GO_VERSION=value-7", "GO_VERSION="), encoding="utf-8")

    with pytest.raises(ValueError, match="GO_VERSION"):
        build.read_pins(path)

def test_read_pins_rejects_duplicate_key(tmp_path: Path) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    path: Path = tmp_path / "pins.env"
    path.write_text(valid_pins_text() + "GO_VERSION=other\n", encoding="utf-8")

    with pytest.raises(ValueError, match="GO_VERSION"):
        build.read_pins(path)

def test_read_pins_rejects_invalid_line(tmp_path: Path) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    path: Path = tmp_path / "pins.env"
    path.write_text(valid_pins_text() + "not an assignment\n", encoding="utf-8")

    with pytest.raises(ValueError, match="not an assignment"):
        build.read_pins(path)

def test_read_pins_rejects_missing_file(tmp_path: Path) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    path: Path = tmp_path / "missing.env"

    with pytest.raises(ValueError, match="missing.env"):
        build.read_pins(path)

CHISEL_FAKE_BYTES: bytes = b"fake-chisel-binary"

RSRC_FAKE_BYTES: bytes = b"fake-rsrc-binary"

VERSION_UNDER_TEST: str = "9.9.9"

FAKE_SYSO_MACHINES: dict[str, int] = {"amd64": 0x8664, "arm64": 0xAA64}

class FakeRunner:

    def __init__(self, syso_machine_override: int | None = None) -> None:
        self.calls: list[tuple[list[str], Path, dict[str, str]]] = []
        self.syso_machine_override: int | None = syso_machine_override

    def __call__(self, argv: Sequence[str], cwd: Path, env: Mapping[str, str]) -> None:

        argv_list: list[str] = [str(item) for item in argv]
        self.calls.append((argv_list, cwd, dict(env)))
        if "-arch" in argv_list and "-ico" in argv_list:
            self._fake_rsrc(argv_list)
        elif len(argv_list) > 1 and argv_list[1] == "build":
            self._check_syso_during_build(argv_list, cwd, env)

    def _fake_rsrc(self, argv: list[str]) -> None:

        if "-o" not in argv:
            return
        goarch: str = argv[argv.index("-arch") + 1]
        machine: int = (
            self.syso_machine_override
            if self.syso_machine_override is not None
            else FAKE_SYSO_MACHINES[goarch]
        )
        output: Path = Path(argv[argv.index("-o") + 1])
        output.parent.mkdir(parents=True, exist_ok=True)
        output.write_bytes(struct.pack("<H", machine) + b"\x00\x00")

    def _check_syso_during_build(self, argv: list[str], cwd: Path, env: Mapping[str, str]) -> None:

        package: str = argv[-1]
        package_dir: Path = cwd / package.removeprefix("./")
        syso_files: list[Path] = sorted(package_dir.glob("*.syso"))
        if env["GOOS"] == "windows":
            assert syso_files, f"Windows 目标编译时包目录里没有 .syso：{package_dir}"
        else:
            assert syso_files == [], f"非 Windows 目标编译时包目录里混进了 .syso：{package_dir}"

    def go_builds(self) -> list[tuple[list[str], Path, dict[str, str]]]:

        return [call for call in self.calls if len(call[0]) > 1 and call[0][1] == "build"]

    def rsrc_calls(self) -> list[tuple[list[str], Path, dict[str, str]]]:

        return [call for call in self.calls if "-arch" in call[0] and "-ico" in call[0]]

class UrlFakeDownloader:

    def __init__(self, routes: Sequence[tuple[str, bytes]]) -> None:
        self.routes: list[tuple[str, bytes]] = list(routes)
        self.calls: list[str] = []

    def __call__(self, url: str, destination: Path) -> None:

        self.calls.append(url)
        for prefix, content in self.routes:
            if url.startswith(prefix):
                destination.write_bytes(content)
                return
        raise AssertionError(f"测试没有为 {url} 准备内容")

def build_fake_pins(chisel_sha: str, go_sha: str, rsrc_sha: str) -> dict[str, str]:

    pins: dict[str, str] = {}
    for key in REQUIRED_KEYS:
        if key.startswith("CHISEL_FORK_") and key.endswith("_SHA256"):
            pins[key] = chisel_sha
        elif key.startswith("RSRC_") and key.endswith("_SHA256"):
            pins[key] = rsrc_sha
        elif key.endswith("_SHA256"):
            pins[key] = go_sha
        else:
            pins[key] = f"value-{key}"
    return pins

def make_go_tarball(*members: str) -> bytes:

    buffer = io.BytesIO()
    with tarfile.open(fileobj=buffer, mode="w:gz") as tar:
        for name in members:
            info = tarfile.TarInfo(name)
            info.size = 8
            info.mode = 0o755
            tar.addfile(info, io.BytesIO(b"payload\n"))
    return buffer.getvalue()

GO_TARBALL_FAKE_BYTES: bytes = make_go_tarball("go/VERSION", "go/bin/go")

def full_compile_setup(
    tmp_path: Path,
) -> tuple[BuildPackages, Path, Path, Path, UrlFakeDownloader, FakeRunner]:

    build: BuildPackages = cast(BuildPackages, load_module())
    stage: Path = tmp_path / "stage"
    dist: Path = tmp_path / "dist"
    go_src: Path = tmp_path / "go-src"
    downloader = UrlFakeDownloader(
        [
            ("https://go.dev/dl/", GO_TARBALL_FAKE_BYTES),
            ("https://github.com/qiangyt/chisel/", CHISEL_FAKE_BYTES),
            ("https://github.com/akavel/rsrc/", RSRC_FAKE_BYTES),
        ]
    )

    (dist / "icons").mkdir(parents=True, exist_ok=True)
    (dist / "icons" / "kailash-tunnel-client.ico").write_bytes(b"fake-ico")
    return build, stage, dist, go_src, downloader, FakeRunner()

def test_compile_all_builds_cli_and_tray_for_six_targets(tmp_path: Path) -> None:

    build, stage, dist, go_src, downloader, runner = full_compile_setup(tmp_path)

    build.compile_all(
        build_fake_pins(sha256(CHISEL_FAKE_BYTES), sha256(GO_TARBALL_FAKE_BYTES), sha256(RSRC_FAKE_BYTES)),
        VERSION_UNDER_TEST,
        stage_dir=stage,
        dist_dir=dist,
        go_src_dir=go_src,
        runner=runner,
        download=downloader,
    )

    expected_suffix = {"windows": ".exe"}
    for call in runner.go_builds():
        argv, _cwd, env = call
        package: str = argv[-1]
        assert package in {"./cmd/kailash-tunnel-client", "./cmd/kailash-tunnel-client-ui"}
        goos: str = env["GOOS"]
        goarch: str = env["GOARCH"]
        suffix: str = expected_suffix.get(goos, "")
        assert (goos, goarch) in {
            ("linux", "amd64"),
            ("linux", "arm64"),
            ("darwin", "amd64"),
            ("darwin", "arm64"),
            ("windows", "amd64"),
            ("windows", "arm64"),
        }
        output: str = argv[argv.index("-o") + 1]
        if package.endswith("-ui"):
            expected_name: str = f"kailash-tunnel-client-ui{suffix}"
        elif output.endswith("clientw.exe"):

            expected_name = "kailash-tunnel-clientw.exe"
        else:
            expected_name = f"kailash-tunnel-client{suffix}"
        assert output == str(dist / f"{goos}-{goarch}" / expected_name)

def test_compile_all_builds_clientw_only_for_windows(tmp_path: Path) -> None:

    build, stage, dist, go_src, downloader, runner = full_compile_setup(tmp_path)

    build.compile_all(
        build_fake_pins(sha256(CHISEL_FAKE_BYTES), sha256(GO_TARBALL_FAKE_BYTES), sha256(RSRC_FAKE_BYTES)),
        VERSION_UNDER_TEST,
        stage_dir=stage,
        dist_dir=dist,
        go_src_dir=go_src,
        runner=runner,
        download=downloader,
    )

    clientw_outputs: set[str] = {
        argv[argv.index("-o") + 1] for argv, _cwd, _env in runner.go_builds()
        if argv[-1] == "./cmd/kailash-tunnel-client"
        and argv[argv.index("-o") + 1].endswith("kailash-tunnel-clientw.exe")
    }
    assert clientw_outputs == {
        str(dist / "windows-amd64" / "kailash-tunnel-clientw.exe"),
        str(dist / "windows-arm64" / "kailash-tunnel-clientw.exe"),
    }

def test_windowsgui_flag_only_on_clientw_and_windows_tray(tmp_path: Path) -> None:

    build, stage, dist, go_src, downloader, runner = full_compile_setup(tmp_path)

    build.compile_all(
        build_fake_pins(sha256(CHISEL_FAKE_BYTES), sha256(GO_TARBALL_FAKE_BYTES), sha256(RSRC_FAKE_BYTES)),
        VERSION_UNDER_TEST,
        stage_dir=stage,
        dist_dir=dist,
        go_src_dir=go_src,
        runner=runner,
        download=downloader,
    )

    for argv, _cwd, env in runner.go_builds():
        ldflags: str = argv[argv.index("-ldflags") + 1]
        output2: str = argv[argv.index("-o") + 1]
        is_windows: bool = env["GOOS"] == "windows"
        if output2.endswith("clientw.exe") or (is_windows and output2.endswith("-ui.exe")):
            assert "-H windowsgui" in ldflags
        else:
            assert "-H windowsgui" not in ldflags
        if ldflags.startswith("-H windowsgui"):
            assert output2.endswith(".exe")

def test_cgo_disabled_and_ldflags_version_for_every_go_build(tmp_path: Path) -> None:

    build, stage, dist, go_src, downloader, runner = full_compile_setup(tmp_path)

    build.compile_all(
        build_fake_pins(sha256(CHISEL_FAKE_BYTES), sha256(GO_TARBALL_FAKE_BYTES), sha256(RSRC_FAKE_BYTES)),
        VERSION_UNDER_TEST,
        stage_dir=stage,
        dist_dir=dist,
        go_src_dir=go_src,
        runner=runner,
        download=downloader,
    )

    go_builds: list[tuple[list[str], Path, dict[str, str]]] = runner.go_builds()
    assert len(go_builds) == 14
    for argv, _cwd, env in go_builds:
        assert env["CGO_ENABLED"] == "0"
        ldflags: str = argv[argv.index("-ldflags") + 1]
        assert f"-X main.version={VERSION_UNDER_TEST}" in ldflags

def test_icons_generated_once_before_first_go_build(tmp_path: Path) -> None:

    build, stage, dist, go_src, downloader, runner = full_compile_setup(tmp_path)
    icons_script: Path = Path(__file__).resolve().parents[1] / "packaging" / "icons" / "gen-icons.py"

    build.compile_all(
        build_fake_pins(sha256(CHISEL_FAKE_BYTES), sha256(GO_TARBALL_FAKE_BYTES), sha256(RSRC_FAKE_BYTES)),
        VERSION_UNDER_TEST,
        stage_dir=stage,
        dist_dir=dist,
        go_src_dir=go_src,
        runner=runner,
        download=downloader,
    )

    icon_calls: list[int] = [
        index for index, (argv, _cwd, _env) in enumerate(runner.calls) if argv[1].endswith("gen-icons.py")
    ]
    assert icon_calls == [0]
    argv: list[str] = runner.calls[0][0]
    assert argv[0] == sys.executable
    assert argv[1] == str(icons_script)
    first_go_build: int = next(
        index for index, call in enumerate(runner.calls) if call[0][1:2] == ["build"]
    )
    assert first_go_build > 0

def test_chisel_spec_urls_and_sha_keys_for_six_targets() -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    pins: dict[str, str] = build_fake_pins("0" * 64, "0" * 64, "0" * 64)
    pins["CHISEL_FORK_VERSION"] = "1.12.0-wx.2"

    expected: dict[tuple[str, str], str] = {
        ("linux", "amd64"): "CHISEL_FORK_LINUX_AMD64_SHA256",
        ("linux", "arm64"): "CHISEL_FORK_LINUX_ARM64_SHA256",
        ("darwin", "amd64"): "CHISEL_FORK_DARWIN_AMD64_SHA256",
        ("darwin", "arm64"): "CHISEL_FORK_DARWIN_ARM64_SHA256",
        ("windows", "amd64"): "CHISEL_FORK_WINDOWS_AMD64_SHA256",
        ("windows", "arm64"): "CHISEL_FORK_WINDOWS_ARM64_SHA256",
    }
    for target in build.TARGETS:
        cache_name, url, sha_key = build.chisel_spec(target, pins)
        assert (target.goos, target.goarch) in expected
        assert sha_key == expected[(target.goos, target.goarch)]
        suffix: str = ".exe" if target.goos == "windows" else ""
        assert url == (
            "https://github.com/qiangyt/chisel/releases/download/v1.12.0-wx.2/"
            f"chisel_{target.goos}_{target.goarch}{suffix}"
        )
        assert cache_name == f"chisel-1.12.0-wx.2-{target.goos}-{target.goarch}"
        assert pins[sha_key]

def test_chisel_downloaded_verified_and_placed_with_exec_bit(tmp_path: Path) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    stage: Path = tmp_path / "stage"
    out_dir: Path = tmp_path / "out"
    target = next(t for t in build.TARGETS if (t.goos, t.goarch) == ("linux", "amd64"))
    pins: dict[str, str] = build_fake_pins(sha256(CHISEL_FAKE_BYTES), "0" * 64, "0" * 64)
    pins["CHISEL_FORK_LINUX_AMD64_SHA256"] = sha256(CHISEL_FAKE_BYTES)
    downloader = UrlFakeDownloader(
        [("https://github.com/qiangyt/chisel/", CHISEL_FAKE_BYTES)]
    )

    result: Path = build.install_chisel(
        target, pins, stage, out_dir, download=downloader
    )

    assert result == out_dir / "chisel"
    assert result.read_bytes() == CHISEL_FAKE_BYTES
    assert result.stat().st_mode & 0o111
    assert len(downloader.calls) == 1
    assert downloader.calls[0].endswith("/chisel_linux_amd64")

@pytest.mark.parametrize(
    ("goos", "goarch"),
    [("linux", "amd64"), ("windows", "arm64")],
)
def test_chisel_sha_mismatch_raises(goos: str, goarch: str, tmp_path: Path) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    stage: Path = tmp_path / "stage"
    out_dir: Path = tmp_path / "out"
    target = next(t for t in build.TARGETS if (t.goos, t.goarch) == (goos, goarch))
    pins: dict[str, str] = build_fake_pins(sha256(CHISEL_FAKE_BYTES), "0" * 64, "0" * 64)
    downloader = UrlFakeDownloader(
        [("https://github.com/qiangyt/chisel/", b"tampered")]
    )

    with pytest.raises(RuntimeError, match="chisel-"):
        build.install_chisel(target, pins, stage, out_dir, download=downloader)

    assert not out_dir.exists()

def test_go_toolchain_downloaded_extracted_and_reused(tmp_path: Path) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    stage: Path = tmp_path / "stage"
    tarball: bytes = make_go_tarball("go/VERSION", "go/bin/go")
    pins: dict[str, str] = build_fake_pins("0" * 64, sha256(tarball), "0" * 64)
    pins["GO_VERSION"] = "1.27.3"
    downloader = UrlFakeDownloader([("https://go.dev/dl/", tarball)])

    go_bin: Path = build.ensure_go_toolchain(pins, stage, download=downloader)

    assert go_bin == stage / "go-toolchain-go1.27.3" / "go" / "bin" / "go"
    assert go_bin.read_bytes() == b"payload\n"
    assert downloader.calls == [f"https://go.dev/dl/go1.27.3.linux-{build.host_arch()}.tar.gz"]

    go_bin_again: Path = build.ensure_go_toolchain(pins, stage, download=downloader)
    assert go_bin_again == go_bin
    assert len(downloader.calls) == 1

def test_go_toolchain_reuses_cached_tarball_after_extraction_dir_removed(tmp_path: Path) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    stage: Path = tmp_path / "stage"
    tarball: bytes = make_go_tarball("go/VERSION", "go/bin/go")
    pins: dict[str, str] = build_fake_pins("0" * 64, sha256(tarball), "0" * 64)
    pins["GO_VERSION"] = "1.27.3"
    downloader = UrlFakeDownloader([("https://go.dev/dl/", tarball)])
    build.ensure_go_toolchain(pins, stage, download=downloader)

    shutil.rmtree(stage / "go-toolchain-go1.27.3")
    go_bin: Path = build.ensure_go_toolchain(pins, stage, download=downloader)

    assert go_bin.is_file()
    assert len(downloader.calls) == 1

def test_go_toolchain_rejects_symlink_member(tmp_path: Path) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    stage: Path = tmp_path / "stage"
    buffer = io.BytesIO()
    with tarfile.open(fileobj=buffer, mode="w:gz") as tar:
        info = tarfile.TarInfo("go/bin/go")
        info.type = tarfile.SYMTYPE
        info.linkname = "/etc/passwd"
        tar.addfile(info)
    pins: dict[str, str] = build_fake_pins("0" * 64, sha256(buffer.getvalue()), "0" * 64)
    pins["GO_VERSION"] = "1.27.3"
    downloader = UrlFakeDownloader([("https://go.dev/dl/", buffer.getvalue())])

    with pytest.raises(RuntimeError, match="符号链接"):
        build.ensure_go_toolchain(pins, stage, download=downloader)

    assert not (stage / "go-toolchain-go1.27.3").exists()

def test_go_toolchain_missing_go_binary_raises(tmp_path: Path) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    stage: Path = tmp_path / "stage"
    tarball: bytes = make_go_tarball("go/VERSION")
    pins: dict[str, str] = build_fake_pins("0" * 64, sha256(tarball), "0" * 64)
    pins["GO_VERSION"] = "1.27.3"
    downloader = UrlFakeDownloader([("https://go.dev/dl/", tarball)])

    with pytest.raises(RuntimeError, match="go 二进制"):
        build.ensure_go_toolchain(pins, stage, download=downloader)

    assert not (stage / "go-toolchain-go1.27.3").exists()

def test_syso_machine_reads_coff_machine_field() -> None:

    build: BuildPackages = cast(BuildPackages, load_module())

    assert build.syso_machine(struct.pack("<H", 0x8664) + b"\x00\x00") == 0x8664
    assert build.syso_machine(struct.pack("<H", 0xAA64) + b"\x00\x00") == 0xAA64

    with pytest.raises(ValueError, match="COFF"):
        build.syso_machine(b"\x64")

def test_windows_targets_run_rsrc_before_their_builds(tmp_path: Path) -> None:

    build, stage, dist, go_src, downloader, runner = full_compile_setup(tmp_path)

    build.compile_all(
        build_fake_pins(
            sha256(CHISEL_FAKE_BYTES), sha256(GO_TARBALL_FAKE_BYTES), sha256(RSRC_FAKE_BYTES)
        ),
        VERSION_UNDER_TEST,
        stage_dir=stage,
        dist_dir=dist,
        go_src_dir=go_src,
        runner=runner,
        download=downloader,
    )

    rsrc_invocations: list[tuple[list[str], Path, dict[str, str]]] = runner.rsrc_calls()
    assert len(rsrc_invocations) == 2
    arches: list[str] = [call[0][call[0].index("-arch") + 1] for call in rsrc_invocations]
    assert arches == ["amd64", "arm64"]
    for call in rsrc_invocations:
        argv: list[str] = call[0]
        goarch: str = argv[argv.index("-arch") + 1]
        assert argv[argv.index("-ico") + 1] == str(dist / "icons" / "kailash-tunnel-client.ico")
        assert argv[argv.index("-o") + 1] == str(dist / f"resources_windows_{goarch}.syso")

        first_build_index: int = next(
            index
            for index, candidate in enumerate(runner.calls)
            if len(candidate[0]) > 1 and candidate[0][1] == "build" and f"windows-{goarch}" in candidate[0][candidate[0].index("-o") + 1]
        )
        assert runner.calls.index(call) < first_build_index

def test_no_syso_residue_after_build(tmp_path: Path) -> None:

    build, stage, dist, go_src, downloader, runner = full_compile_setup(tmp_path)

    build.compile_all(
        build_fake_pins(
            sha256(CHISEL_FAKE_BYTES), sha256(GO_TARBALL_FAKE_BYTES), sha256(RSRC_FAKE_BYTES)
        ),
        VERSION_UNDER_TEST,
        stage_dir=stage,
        dist_dir=dist,
        go_src_dir=go_src,
        runner=runner,
        download=downloader,
    )

    assert list(go_src.glob("**/*.syso")) == []

def test_syso_machine_mismatch_errors_and_leaves_no_residue(tmp_path: Path) -> None:

    build, stage, dist, go_src, downloader, _ = full_compile_setup(tmp_path)
    runner = FakeRunner(syso_machine_override=0x014C)

    with pytest.raises(RuntimeError, match="machine"):
        build.compile_all(
            build_fake_pins(
                sha256(CHISEL_FAKE_BYTES), sha256(GO_TARBALL_FAKE_BYTES), sha256(RSRC_FAKE_BYTES)
            ),
            VERSION_UNDER_TEST,
            stage_dir=stage,
            dist_dir=dist,
            go_src_dir=go_src,
            runner=runner,
            download=downloader,
        )

    assert list(go_src.glob("**/*.syso")) == []

def test_missing_ico_fails_before_rsrc(tmp_path: Path) -> None:

    build, stage, dist, go_src, downloader, runner = full_compile_setup(tmp_path)
    (dist / "icons" / "kailash-tunnel-client.ico").unlink()

    with pytest.raises(RuntimeError, match="gen-icons"):
        build.compile_all(
            build_fake_pins(
                sha256(CHISEL_FAKE_BYTES), sha256(GO_TARBALL_FAKE_BYTES), sha256(RSRC_FAKE_BYTES)
            ),
            VERSION_UNDER_TEST,
            stage_dir=stage,
            dist_dir=dist,
            go_src_dir=go_src,
            runner=runner,
            download=downloader,
        )

    assert runner.rsrc_calls() == []

def test_ensure_rsrc_downloads_and_sets_exec_bit(tmp_path: Path) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    stage: Path = tmp_path / "stage"
    pins: dict[str, str] = build_fake_pins("0" * 64, "0" * 64, sha256(RSRC_FAKE_BYTES))
    pins["RSRC_VERSION"] = "0.10.2"
    downloader = UrlFakeDownloader([("https://github.com/akavel/rsrc/", RSRC_FAKE_BYTES)])

    binary: Path = build.ensure_rsrc(pins, stage, download=downloader)

    assert binary == stage / f"rsrc-0.10.2-linux-{build.host_arch()}"
    assert binary.read_bytes() == RSRC_FAKE_BYTES
    assert binary.stat().st_mode & 0o111
    assert downloader.calls == [
        f"https://github.com/akavel/rsrc/releases/download/v0.10.2/rsrc_linux_{build.host_arch()}"
    ]

NFPM_FAKE_BYTES: bytes = b"fake-npm-tarball"

VERSION_DEB: str = "0.10.4"

NFPM_ARCHIVE_MEMBERS: tuple[str, ...] = (
    "nfpm",
    "LICENSE.md",
    "README.md",
    "completions/nfpm.bash",
    "manpages/nfpm.1.gz",
)

class FakeNFPMRunner:

    def __init__(self, produce: bool = True) -> None:
        self.calls: list[tuple[list[str], Path, dict[str, str]]] = []
        self.produce: bool = produce

    def __call__(self, argv: Sequence[str], cwd: Path, env: Mapping[str, str]) -> None:

        argv_list: list[str] = [str(item) for item in argv]
        self.calls.append((argv_list, Path(cwd), dict(env)))
        if not self.produce or "package" not in argv_list or "-t" not in argv_list:
            return
        target_dir: Path = Path(argv_list[argv_list.index("-t") + 1])
        config_name: str = argv_list[argv_list.index("-f") + 1]
        deb_names: dict[str, str] = {
            "base.yaml": "kailash-tunnel-client",
            "ui.yaml": "kailash-tunnel-client-ui",
        }
        target_dir.mkdir(parents=True, exist_ok=True)
        output: Path = target_dir / f"{deb_names[config_name]}_{env['VERSION']}_{env['ARCH']}.deb"
        output.write_bytes(b"fake-deb")

class FakeDebOutput:

    def __init__(self, listing: str, fields: Mapping[str, str]) -> None:
        self.listing: str = listing
        self.fields: dict[str, str] = dict(fields)
        self.calls: list[list[str]] = []

    def __call__(self, argv: Sequence[str], cwd: Path, env: Mapping[str, str]) -> str:

        argv_list: list[str] = [str(item) for item in argv]
        self.calls.append(argv_list)
        if argv_list[1] == "-c":
            return self.listing
        if argv_list[1] == "-f":
            return self.fields.get(argv_list[-1], "") + "\n"
        raise AssertionError(f"FakeDebOutput 没有为 {argv_list} 准备输出")

def canned_dpkg_c_listing(modes: Mapping[str, str]) -> str:

    lines: list[str] = ["drwxr-xr-x root/root 0 2026-12-14 09:40 ./"]
    for path, mode in modes.items():
        suffix: str = (
            " -> /usr/lib/kailash-tunnel-client/kailash-tunnel-client" if mode.startswith("l") else ""
        )
        lines.append(f"{mode} root/root 8 2026-12-14 09:40 ./{path}{suffix}")
    return "\n".join(lines) + "\n"

def make_nfpm_tarball() -> bytes:

    return make_go_tarball(*NFPM_ARCHIVE_MEMBERS)

def test_nfpm_spec_urls_and_sha_keys() -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    arch: str = build.host_arch()
    pins: dict[str, str] = build_fake_pins("0" * 64, "0" * 64, "0" * 64)
    pins["NFPM_VERSION"] = "2.49.2"
    pins[f"NFPM_LINUX_{arch.upper()}_SHA256"] = "f" * 64

    cache_name, url, sha_key = build.nfpm_spec(pins)

    release_arch: str = {"amd64": "x86_64", "arm64": "arm64"}[arch]
    assert cache_name == f"nfpm-2.49.2-linux-{arch}.tar.gz"
    assert url == (
        "https://github.com/goreleaser/nfpm/releases/download/v2.49.2/"
        f"nfpm_2.49.2_Linux_{release_arch}.tar.gz"
    )
    assert sha_key == f"NFPM_LINUX_{arch.upper()}_SHA256"

def test_nfpm_spec_matches_host_arch_mapping() -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    pins: dict[str, str] = build_fake_pins("0" * 64, "0" * 64, "0" * 64)
    pins["NFPM_VERSION"] = "2.49.2"

    url: str = build.nfpm_spec(pins)[1]
    expected_release_arch: str = {"amd64": "x86_64", "arm64": "arm64"}[build.host_arch()]
    assert url.endswith(f"nfpm_2.49.2_Linux_{expected_release_arch}.tar.gz")

def test_ensure_nfpm_downloads_extracts_and_reuses(tmp_path: Path) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    stage: Path = tmp_path / "stage"
    tarball: bytes = make_nfpm_tarball()
    pins: dict[str, str] = build_fake_pins("0" * 64, "0" * 64, sha256(tarball))
    pins["NFPM_VERSION"] = "2.49.2"
    pins[f"NFPM_LINUX_{build.host_arch().upper()}_SHA256"] = sha256(tarball)
    downloader = UrlFakeDownloader([("https://github.com/goreleaser/nfpm/", tarball)])

    nfpm_bin: Path = build.ensure_nfpm(pins, stage, download=downloader)

    assert nfpm_bin == stage / f"nfpm-2.49.2-linux-{build.host_arch()}" / "nfpm"
    assert nfpm_bin.read_bytes() == b"payload\n"
    assert nfpm_bin.stat().st_mode & 0o111
    assert len(downloader.calls) == 1

    nfpm_bin_again: Path = build.ensure_nfpm(pins, stage, download=downloader)
    assert nfpm_bin_again == nfpm_bin
    assert len(downloader.calls) == 1

def test_ensure_nfpm_missing_binary_raises_and_cleans_up(tmp_path: Path) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    stage: Path = tmp_path / "stage"
    tarball: bytes = make_go_tarball("LICENSE.md")
    pins: dict[str, str] = build_fake_pins("0" * 64, "0" * 64, sha256(tarball))
    pins["NFPM_VERSION"] = "2.49.2"
    pins[f"NFPM_LINUX_{build.host_arch().upper()}_SHA256"] = sha256(tarball)
    downloader = UrlFakeDownloader([("https://github.com/goreleaser/nfpm/", tarball)])

    with pytest.raises(RuntimeError, match="找不到 nfpm"):
        build.ensure_nfpm(pins, stage, download=downloader)

    assert [path for path in stage.glob("nfpm-2.49.2-linux-*") if path.is_dir()] == []

def test_deb_output_names_match_design() -> None:

    build: BuildPackages = cast(BuildPackages, load_module())

    assert build.deb_output_name("kailash-tunnel-client", "0.10.4", "amd64") == (
        "kailash-tunnel-client_0.10.4_amd64.deb"
    )
    assert build.deb_output_name("kailash-tunnel-client", "0.10.4", "arm64") == (
        "kailash-tunnel-client_0.10.4_arm64.deb"
    )
    assert build.deb_output_name("kailash-tunnel-client-ui", "0.10.4", "amd64") == (
        "kailash-tunnel-client-ui_0.10.4_amd64.deb"
    )
    assert build.deb_output_name("kailash-tunnel-client-ui", "0.10.4", "arm64") == (
        "kailash-tunnel-client-ui_0.10.4_arm64.deb"
    )

def test_package_deb_invokes_nfpm_with_injected_env(tmp_path: Path) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    nfpm_bin: Path = tmp_path / "nfpm"
    nfpm_bin.write_bytes(b"nfpm")
    dist: Path = tmp_path / "dist"
    runner = FakeNFPMRunner()

    output: Path = build.package_deb(
        "base.yaml", "kailash-tunnel-client", VERSION_DEB, "amd64", nfpm_bin, dist, runner=runner
    )

    assert output == dist / f"kailash-tunnel-client_{VERSION_DEB}_amd64.deb"
    assert output.is_file()
    assert len(runner.calls) == 1
    argv, cwd, env = runner.calls[0]
    assert argv[:2] == [str(nfpm_bin), "package"]
    assert argv[argv.index("-f") + 1] == "base.yaml"
    assert argv[argv.index("-p") + 1] == "deb"
    assert argv[argv.index("-t") + 1] == str(dist)

    assert str(cwd) == str(Path(__file__).resolve().parents[1] / "packaging" / "linux")
    assert env["VERSION"] == VERSION_DEB
    assert env["ARCH"] == "amd64"

def test_package_deb_rejects_version_with_v_prefix(tmp_path: Path) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    dist: Path = tmp_path / "dist"
    runner = FakeNFPMRunner()

    with pytest.raises(ValueError, match="v 前缀"):
        build.package_deb(
            "base.yaml", "kailash-tunnel-client", f"v{VERSION_DEB}", "amd64",
            tmp_path / "nfpm", dist, runner=runner,
        )

    assert runner.calls == []

def test_package_deb_output_name_mismatch_raises(tmp_path: Path) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    dist: Path = tmp_path / "dist"
    runner = FakeNFPMRunner(produce=False)

    with pytest.raises(RuntimeError, match="§9.2"):
        build.package_deb(
            "base.yaml", "kailash-tunnel-client", VERSION_DEB, "amd64",
            tmp_path / "nfpm", dist, runner=runner,
        )

def test_deb_data_members_parses_files_links_and_skips_dirs() -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    listing: str = canned_dpkg_c_listing(build.DEB_BASE_EXPECTED_FILES)
    capture = FakeDebOutput(listing, {})

    members: dict[str, str] = build.deb_data_members(Path("pkg.deb"), capture=capture)

    assert members == dict(build.DEB_BASE_EXPECTED_FILES)

    assert len(capture.calls) == 1

def test_deb_verify_contents_accepts_matching_base_package() -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    capture = FakeDebOutput(
        canned_dpkg_c_listing(build.DEB_BASE_EXPECTED_FILES),
        {"Version": VERSION_DEB, "Architecture": "amd64", "Depends": ""},
    )

    build.deb_verify_contents(
        Path("kailash-tunnel-client_0.10.4_amd64.deb"),
        "kailash-tunnel-client", VERSION_DEB, "amd64", capture=capture,
    )

def test_deb_verify_contents_accepts_matching_ui_package() -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    capture = FakeDebOutput(
        canned_dpkg_c_listing(build.DEB_UI_EXPECTED_FILES),
        {
            "Version": VERSION_DEB,
            "Architecture": "arm64",
            "Depends": f"kailash-tunnel-client (= {VERSION_DEB}), libgtk-4-1 (>= 4.14)",
        },
    )

    build.deb_verify_contents(
        Path("kailash-tunnel-client-ui_0.10.4_arm64.deb"),
        "kailash-tunnel-client-ui", VERSION_DEB, "arm64", capture=capture,
    )

def test_deb_verify_contents_rejects_missing_and_extra_members() -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    base_modes: dict[str, str] = dict(build.DEB_BASE_EXPECTED_FILES)

    missing_one: dict[str, str] = dict(base_modes)
    del missing_one["etc/logrotate.d/kailash-tunnel-client"]
    with pytest.raises(RuntimeError, match="缺失"):
        build.deb_verify_contents(
            Path("p.deb"), "kailash-tunnel-client", VERSION_DEB, "amd64",
            capture=FakeDebOutput(canned_dpkg_c_listing(missing_one),
                                  {"Version": VERSION_DEB, "Architecture": "amd64", "Depends": ""}),
        )

    extra_one: dict[str, str] = {**base_modes, "usr/share/extra.txt": "-rw-r--r--"}
    with pytest.raises(RuntimeError, match="多余"):
        build.deb_verify_contents(
            Path("p.deb"), "kailash-tunnel-client", VERSION_DEB, "amd64",
            capture=FakeDebOutput(canned_dpkg_c_listing(extra_one),
                                  {"Version": VERSION_DEB, "Architecture": "amd64", "Depends": ""}),
        )

def test_deb_verify_contents_rejects_wrong_mode_version_arch_depends() -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    base_modes: dict[str, str] = dict(build.DEB_BASE_EXPECTED_FILES)

    wrong_mode: dict[str, str] = {**base_modes, "usr/lib/kailash-tunnel-client/chisel": "-rw-r--r--"}
    with pytest.raises(RuntimeError, match="权限位"):
        build.deb_verify_contents(
            Path("p.deb"), "kailash-tunnel-client", VERSION_DEB, "amd64",
            capture=FakeDebOutput(canned_dpkg_c_listing(wrong_mode),
                                  {"Version": VERSION_DEB, "Architecture": "amd64", "Depends": ""}),
        )

    with pytest.raises(RuntimeError, match="Version"):
        build.deb_verify_contents(
            Path("p.deb"), "kailash-tunnel-client", VERSION_DEB, "amd64",
            capture=FakeDebOutput(canned_dpkg_c_listing(base_modes),
                                  {"Version": "0.10.3", "Architecture": "amd64", "Depends": ""}),
        )

    with pytest.raises(RuntimeError, match="Architecture"):
        build.deb_verify_contents(
            Path("p.deb"), "kailash-tunnel-client", VERSION_DEB, "amd64",
            capture=FakeDebOutput(canned_dpkg_c_listing(base_modes),
                                  {"Version": VERSION_DEB, "Architecture": "arm64", "Depends": ""}),
        )

    with pytest.raises(RuntimeError, match="Depends"):
        build.deb_verify_contents(
            Path("p.deb"), "kailash-tunnel-client", VERSION_DEB, "amd64",
            capture=FakeDebOutput(canned_dpkg_c_listing(base_modes),
                                  {"Version": VERSION_DEB, "Architecture": "amd64",
                                   "Depends": "libc6 (>= 2.36)"}),
        )

    ui_modes: dict[str, str] = dict(build.DEB_UI_EXPECTED_FILES)
    with pytest.raises(RuntimeError, match="Depends"):
        build.deb_verify_contents(
            Path("p.deb"), "kailash-tunnel-client-ui", VERSION_DEB, "amd64",
            capture=FakeDebOutput(canned_dpkg_c_listing(ui_modes),
                                  {"Version": VERSION_DEB, "Architecture": "amd64",
                                   "Depends": f"kailash-tunnel-client (= {VERSION_DEB})"}),
        )

def test_deb_verify_systemd_unit_extracts_and_verifies(tmp_path: Path) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    runner = FakeNFPMRunner()
    deb: Path = tmp_path / "kailash-tunnel-client_0.10.4_amd64.deb"
    deb.write_bytes(b"fake-deb")

    build.deb_verify_systemd_unit(deb, runner=runner)

    kinds: list[str] = [argv[1] for argv, _cwd, _env in runner.calls]
    assert kinds == ["-x", "verify"]
    extract_argv, _extract_cwd, _extract_env = runner.calls[0]
    assert extract_argv[:2] == ["dpkg-deb", "-x"]
    verify_argv, _verify_cwd, _verify_env = runner.calls[1]
    assert verify_argv[0] == "systemd-analyze"
    assert verify_argv[2].startswith("--root=")
    assert verify_argv[3] == "/usr/lib/systemd/system/kailash-tunnel-client.service"

def test_package_all_debs_builds_and_verifies_four_packages(tmp_path: Path) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    stage: Path = tmp_path / "stage"
    dist: Path = tmp_path / "dist"
    tarball: bytes = make_nfpm_tarball()
    pins: dict[str, str] = build_fake_pins("0" * 64, "0" * 64, sha256(tarball))
    pins["NFPM_VERSION"] = "2.49.2"
    pins[f"NFPM_LINUX_{build.host_arch().upper()}_SHA256"] = sha256(tarball)
    downloader = UrlFakeDownloader([("https://github.com/goreleaser/nfpm/", tarball)])
    runner = FakeNFPMRunner()

    ui_depends: str = f"kailash-tunnel-client (= {VERSION_DEB}), libgtk-4-1 (>= 4.14)"

    def capture(argv: Sequence[str], cwd: Path, env: Mapping[str, str]) -> str:

        argv_list: list[str] = [str(item) for item in argv]
        deb_name: str = Path(argv_list[2]).name
        if argv_list[1] == "-c":
            modes: Mapping[str, str] = (
                build.DEB_UI_EXPECTED_FILES if "ui" in deb_name else build.DEB_BASE_EXPECTED_FILES
            )
            return canned_dpkg_c_listing(modes)
        field: str = argv_list[-1]
        if field == "Version":
            return VERSION_DEB + "\n"
        if field == "Architecture":
            return ("arm64\n" if "arm64" in deb_name else "amd64\n")
        if field == "Depends":
            return (ui_depends + "\n") if "ui" in deb_name else "\n"
        raise AssertionError(f"测试没有为查询 {argv_list} 准备输出")

    outputs: list[Path] = build.package_all_debs(
        pins, VERSION_DEB,
        stage_dir=stage, dist_dir=dist, runner=runner, capture=capture, download=downloader,
    )

    expected_names: list[str] = [
        f"kailash-tunnel-client_{VERSION_DEB}_amd64.deb",
        f"kailash-tunnel-client-ui_{VERSION_DEB}_amd64.deb",
        f"kailash-tunnel-client_{VERSION_DEB}_arm64.deb",
        f"kailash-tunnel-client-ui_{VERSION_DEB}_arm64.deb",
    ]
    assert [path.name for path in outputs] == expected_names
    for name in expected_names:
        assert (dist / name).is_file()

    nfpm_calls: list[tuple[list[str], Path, dict[str, str]]] = [
        call for call in runner.calls if call[0][1] == "package"
    ]
    assert len(nfpm_calls) == 4
    injected: set[tuple[str, str]] = {
        (call[2]["VERSION"], call[2]["ARCH"]) for call in nfpm_calls
    }
    assert injected == {(VERSION_DEB, "amd64"), (VERSION_DEB, "arm64")}

    verify_invocations: list[list[str]] = [
        argv for argv, _cwd, _env in runner.calls if argv[:1] == ["systemd-analyze"]
    ]
    assert len(verify_invocations) == 2

TARBALL_VERSION_UNDER_TEST: str = "0.10.4"

def prepare_tarball_sources(tmp_path: Path, build: BuildPackages) -> Path:

    dist: Path = tmp_path / "dist"
    build_dir: Path = dist / "linux-amd64"
    build_dir.mkdir(parents=True)
    for name in build.TARBALL_EXECUTABLE_NAMES:
        executable: Path = build_dir / name
        executable.write_bytes(f"fake-{name}".encode())
        executable.chmod(0o755)
    return dist

def test_targz_output_name_matches_design() -> None:

    build: BuildPackages = cast(BuildPackages, load_module())

    assert build.targz_output_name("0.10.4", "amd64") == "kailash-tunnel-client-0.10.4-linux-amd64.tar.gz"
    assert build.targz_output_name("0.10.4", "arm64") == "kailash-tunnel-client-0.10.4-linux-arm64.tar.gz"

def test_package_linux_targz_members_modes_and_top_dir(tmp_path: Path) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    dist: Path = prepare_tarball_sources(tmp_path, build)
    output_dir: Path = tmp_path / "out"

    output: Path = build.package_linux_targz(TARBALL_VERSION_UNDER_TEST, "amd64", dist, output_dir)

    assert output == output_dir / f"kailash-tunnel-client-{TARBALL_VERSION_UNDER_TEST}-linux-amd64.tar.gz"
    with tarfile.open(output, "r:gz") as tar:
        members: list[tarfile.TarInfo] = tar.getmembers()
    names: list[str] = [member.name for member in members]
    top: str = build.TARBALL_TOP_DIR
    assert names == [
        top,
        f"{top}/kailash-tunnel-client",
        f"{top}/kailash-tunnel-client-ui",
        f"{top}/chisel",
        f"{top}/README.md",
    ]
    assert members[0].isdir() and members[0].mode == 0o755
    for member in members[1:4]:
        assert member.isfile() and member.mode == 0o755
    assert members[4].isfile() and members[4].mode == 0o644

    assert all(member.uid == 0 and member.gid == 0 for member in members)

def test_package_linux_targz_readme_comes_from_packaging_dir(tmp_path: Path) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    dist: Path = prepare_tarball_sources(tmp_path, build)
    output_dir: Path = tmp_path / "out"

    output: Path = build.package_linux_targz(TARBALL_VERSION_UNDER_TEST, "amd64", dist, output_dir)

    with tarfile.open(output, "r:gz") as tar:
        payload: bytes = tar.extractfile(f"{build.TARBALL_TOP_DIR}/README.md").read()  # type: ignore[union-attr]
    assert payload == build.TARBALL_README_SOURCE.read_bytes()

def test_package_linux_targz_missing_executable_fails(tmp_path: Path) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    dist: Path = prepare_tarball_sources(tmp_path, build)
    (dist / "linux-amd64" / "chisel").unlink()
    output_dir: Path = tmp_path / "out"

    with pytest.raises(RuntimeError, match="chisel"):
        build.package_linux_targz(TARBALL_VERSION_UNDER_TEST, "amd64", dist, output_dir)

    assert not output_dir.exists()

def test_package_linux_targz_missing_readme_fails(tmp_path: Path, monkeypatch: pytest.MonkeyPatch) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    dist: Path = prepare_tarball_sources(tmp_path, build)

    monkeypatch.setattr(build, "TARBALL_README_SOURCE", tmp_path / "missing-readme.md")
    output_dir: Path = tmp_path / "out"

    with pytest.raises(RuntimeError, match="README"):
        build.package_linux_targz(TARBALL_VERSION_UNDER_TEST, "amd64", dist, output_dir)

    assert not output_dir.exists()

def test_package_all_targzs_builds_both_architectures(tmp_path: Path) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    dist: Path = tmp_path / "dist"
    for arch in ("amd64", "arm64"):
        build_dir: Path = dist / f"linux-{arch}"
        build_dir.mkdir(parents=True)
        for name in build.TARBALL_EXECUTABLE_NAMES:
            executable: Path = build_dir / name
            executable.write_bytes(f"fake-{name}".encode())
            executable.chmod(0o755)
    output_dir: Path = tmp_path / "out"

    outputs: list[Path] = build.package_all_targzs(
        TARBALL_VERSION_UNDER_TEST, dist_dir=dist, output_dir=output_dir
    )

    assert [path.name for path in outputs] == [
        f"kailash-tunnel-client-{TARBALL_VERSION_UNDER_TEST}-linux-amd64.tar.gz",
        f"kailash-tunnel-client-{TARBALL_VERSION_UNDER_TEST}-linux-arm64.tar.gz",
    ]

NFPM_TARBALL_FAKE_BYTES: bytes = make_go_tarball("nfpm")

class MsiSetup:

    def __init__(self, tmp_path: Path) -> None:
        self.build: BuildPackages = cast(BuildPackages, load_module())
        self.stage: Path = tmp_path / "stage"
        self.dist: Path = tmp_path / "dist"
        self.output: Path = tmp_path / "packages"
        self.render: Path = tmp_path / "render"
        self.downloader: UrlFakeDownloader = UrlFakeDownloader(
            [("https://github.com/goreleaser/nfpm/", NFPM_TARBALL_FAKE_BYTES)]
        )
        self.runner: FakeRunner = FakeRunner()

        for goarch in ("amd64", "arm64"):
            build_dir: Path = self.dist / f"windows-{goarch}"
            build_dir.mkdir(parents=True, exist_ok=True)
            for exe in self.build.MSI_PACKAGE_EXES:
                (build_dir / exe).write_bytes(b"MZ")

    def pins(self) -> dict[str, str]:

        return build_fake_pins(sha256(CHISEL_FAKE_BYTES), sha256(NFPM_TARBALL_FAKE_BYTES), "0" * 64)

def test_msi_upgrade_codes_are_fixed_per_arch(tmp_path: Path) -> None:

    setup = MsiSetup(tmp_path)
    codes: Mapping[str, str] = setup.build.MSI_UPGRADE_CODES
    assert set(codes) == {"amd64", "arm64"}
    for value in codes.values():

        assert value.startswith("{") and value.endswith("}") and len(value) == 38

    template: Path = Path(__file__).resolve().parents[1] / "packaging" / "windows" / "base.yaml"
    text: str = template.read_text(encoding="utf-8")
    assert 'upgrade_code: "${MSI_UPGRADE_CODE}"' in text
    for value in codes.values():
        assert value not in text

def test_msi_template_pins_file_versions_and_no_registry(tmp_path: Path) -> None:

    setup = MsiSetup(tmp_path)
    template: Path = Path(__file__).resolve().parents[1] / "packaging" / "windows" / "base.yaml"
    text: str = template.read_text(encoding="utf-8")

    for exe in setup.build.MSI_PACKAGE_EXES:
        assert f'/{exe}: ""' in text, f"file_versions 缺 /{exe} 的空串条目"
    for i, line in enumerate(text.split("\n")):
        trimmed: str = line.strip()
        if trimmed.startswith("registry:") and not trimmed.startswith("#"):
            raise AssertionError(f"base.yaml 第 {i + 1} 行出现 registry 键——登录自启只由 install --user 写")
    assert '  upgrade_code: "${MSI_UPGRADE_CODE}"' in text

def test_msi_render_config_substitutes_upgrade_code_per_arch(tmp_path: Path) -> None:

    setup = MsiSetup(tmp_path)
    rendered_amd64: Path = setup.build.msi_render_config("amd64", render_dir=setup.render)
    rendered_arm64: Path = setup.build.msi_render_config("arm64", render_dir=setup.render)

    amd64_text: str = rendered_amd64.read_text(encoding="utf-8")
    arm64_text: str = rendered_arm64.read_text(encoding="utf-8")

    def upgrade_code_line(text: str) -> str:

        for line in text.split("\n"):
            stripped = line.strip()
            if stripped.startswith("upgrade_code:") and "${" not in stripped:
                return stripped
        raise AssertionError("渲染文本里没有替换过的 upgrade_code 行")

    assert upgrade_code_line(amd64_text) == f'upgrade_code: "{setup.build.MSI_UPGRADE_CODES["amd64"]}"'
    assert upgrade_code_line(arm64_text) == f'upgrade_code: "{setup.build.MSI_UPGRADE_CODES["arm64"]}"'

    for text in (amd64_text, arm64_text):
        assert "${MSI_UPGRADE_CODE}" not in text

        assert "${VERSION}" in text and "${ARCH}" in text

def test_msi_render_config_rejects_unknown_arch(tmp_path: Path) -> None:

    setup = MsiSetup(tmp_path)
    with pytest.raises(RuntimeError, match="升级码"):
        setup.build.msi_render_config("x86", render_dir=setup.render)

def test_msi_render_config_rejects_broken_template(tmp_path: Path) -> None:

    setup = MsiSetup(tmp_path)
    template: Path = tmp_path / "broken.yaml"
    original: str = (
        Path(__file__).resolve().parents[1] / "packaging" / "windows" / "base.yaml"
    ).read_text(encoding="utf-8")
    template.write_text(original + '  upgrade_code: "${MSI_UPGRADE_CODE}"\n', encoding="utf-8")

    with pytest.raises(RuntimeError, match="恰好 1 次"):
        setup.build.msi_render_config("amd64", template=template, render_dir=setup.render)

def test_msi_package_rejects_non_windows_target(tmp_path: Path) -> None:

    setup = MsiSetup(tmp_path)
    target = next(t for t in setup.build.TARGETS if (t.goos, t.goarch) == ("linux", "amd64"))
    with pytest.raises(ValueError, match="Windows"):
        setup.build.msi_package(
            target, setup.pins(), VERSION_UNDER_TEST,
            stage_dir=setup.stage, dist_dir=setup.dist, output_dir=setup.output,
            render_dir=setup.render, runner=setup.runner, download=setup.downloader,
        )
    assert setup.runner.calls == []

def test_msi_package_requires_built_exes(tmp_path: Path) -> None:

    setup = MsiSetup(tmp_path)
    (setup.dist / "windows-amd64" / "chisel.exe").unlink()
    target = next(t for t in setup.build.TARGETS if (t.goos, t.goarch) == ("windows", "amd64"))

    with pytest.raises(RuntimeError, match="chisel.exe"):
        setup.build.msi_package(
            target, setup.pins(), VERSION_UNDER_TEST,
            stage_dir=setup.stage, dist_dir=setup.dist, output_dir=setup.output,
            render_dir=setup.render, runner=setup.runner, download=setup.downloader,
        )
    assert setup.runner.calls == []

def test_msi_package_invokes_nfpm_per_arch_with_injected_env(tmp_path: Path) -> None:

    setup = MsiSetup(tmp_path)

    for goarch in ("amd64", "arm64"):
        target = next(t for t in setup.build.TARGETS if (t.goos, t.goarch) == ("windows", goarch))
        out: Path = setup.build.msi_package(
            target, setup.pins(), VERSION_UNDER_TEST,
            stage_dir=setup.stage, dist_dir=setup.dist, output_dir=setup.output,
            render_dir=setup.render, runner=setup.runner, download=setup.downloader,
        )
        expected_name: str = f"kailash-tunnel-client-{VERSION_UNDER_TEST}-win-{goarch}.msi"
        assert out == setup.output / expected_name

    nfpm_calls: list[tuple[list[str], Path, dict[str, str]]] = [
        call for call in setup.runner.calls if "package" in call[0]
    ]
    assert len(nfpm_calls) == 2
    for goarch, (argv, cwd, env) in zip(("amd64", "arm64"), nfpm_calls):

        assert argv[1] == "package" and argv[2] == "-p" and argv[3] == "msi"
        rendered: str = argv[argv.index("-f") + 1]
        assert rendered.endswith(f"windows-{goarch}.nfpm.yaml")
        assert Path(rendered).read_text(encoding="utf-8").find(setup.build.MSI_UPGRADE_CODES[goarch]) != -1
        assert argv[argv.index("-t") + 1] == str(
            setup.output / f"kailash-tunnel-client-{VERSION_UNDER_TEST}-win-{goarch}.msi"
        )

        assert cwd == setup.build.MSI_CONFIG_DIR
        assert env["VERSION"] == VERSION_UNDER_TEST
        assert env["ARCH"] == goarch

class MacosPackaging(Protocol):

    MACOS_APP_DIR_NAME: str
    MACOS_MIN_SYSTEM_VERSION: str
    MACOS_INFO_PLIST_TEMPLATE: Path
    GO_SRC_DIR: Path
    TARGETS: Sequence[Any]

    def render_info_plist(self, template_path: Path, version: str, min_macos: str) -> str: ...

    def _assert_no_bundle_signature(self, app_path: Path) -> None: ...

    def assemble_macos_app(
        self,
        target: Any,
        version: str,
        build_dir: Path,
        icons_dir: Path,
        template_path: Path,
        out_dir: Path,
    ) -> Path: ...

    def ensure_zapp(
        self,
        pins: Mapping[str, str],
        stage_dir: Path,
        *,
        download: Downloader = ...,
    ) -> Path: ...

    def build_macos_dmg(
        self,
        target: Any,
        pins: Mapping[str, str],
        version: str,
        app_path: Path,
        output_dir: Path,
        stage_dir: Path,
        *,
        runner: CommandRunner = ...,
        download: Downloader = ...,
    ) -> Path: ...

    def build_macos_dmgs(
        self,
        pins: Mapping[str, str],
        version: str,
        *,
        dist_dir: Path = ...,
        output_dir: Path = ...,
        stage_dir: Path = ...,
        runner: CommandRunner = ...,
        download: Downloader = ...,
    ) -> list[Path]: ...

    def host_arch(self) -> str: ...

def load_macos_module() -> MacosPackaging:

    return cast(MacosPackaging, load_module())

MACOS_USER_BODY_RE: re.Pattern[str] = re.compile(r"func MacOSUser\(.*?\n\}", re.DOTALL)

APP_DIR_LITERAL_RE: re.Pattern[str] = re.compile(r'"([^"]*\.app)"')

def make_fake_macos_inputs(tmp_path: Path) -> tuple[Path, Path]:

    build_dir: Path = tmp_path / "build-darwin"
    build_dir.mkdir(parents=True)
    for name in ("kailash-tunnel-client", "kailash-tunnel-client-ui", "chisel"):
        (build_dir / name).write_bytes(b"fake-macho")
    icons_dir: Path = tmp_path / "icons"
    icons_dir.mkdir()
    (icons_dir / "kailash-tunnel-client.icns").write_bytes(b"icns")
    return build_dir, icons_dir

def darwin_target(module: MacosPackaging, goarch: str) -> Any:

    for target in module.TARGETS:
        if target.goos == "darwin" and target.goarch == goarch:
            return target
    raise AssertionError(f"TARGETS 里没有 darwin/{goarch}")

def test_app_dir_name_matches_config_paths_go(tmp_path: Path) -> None:

    build: MacosPackaging = load_macos_module()
    paths_go: Path = build.GO_SRC_DIR / "internal" / "config" / "paths.go"
    text: str = paths_go.read_text(encoding="utf-8")

    body: re.Match[str] | None = MACOS_USER_BODY_RE.search(text)
    assert body is not None, "paths.go 里找不到 MacOSUser 函数，提取方式失效"
    literal: re.Match[str] | None = APP_DIR_LITERAL_RE.search(body.group(0))
    assert literal is not None, "MacOSUser 里找不到 .app 目录名字面量"

    assert literal.group(1) == build.MACOS_APP_DIR_NAME == "Kailash Tunnel Client.app"

def test_assemble_macos_app_builds_bundle_tree(tmp_path: Path) -> None:

    build: MacosPackaging = load_macos_module()
    build_dir, icons_dir = make_fake_macos_inputs(tmp_path)
    out_dir: Path = tmp_path / "out"
    target: Any = darwin_target(build, "arm64")

    app: Path = build.assemble_macos_app(
        target, "9.9.9", build_dir, icons_dir, build.MACOS_INFO_PLIST_TEMPLATE, out_dir
    )

    assert app == out_dir / "Kailash Tunnel Client.app"
    macos_dir: Path = app / "Contents" / "MacOS"
    resources_dir: Path = app / "Contents" / "Resources"
    assert sorted(path.name for path in macos_dir.iterdir()) == [
        "chisel",
        "kailash-tunnel-client",
        "kailash-tunnel-client-ui",
    ]
    assert [path.name for path in resources_dir.iterdir()] == ["kailash-tunnel-client.icns"]

    for name in ("kailash-tunnel-client", "kailash-tunnel-client-ui", "chisel"):
        assert (macos_dir / name).stat().st_mode & 0o111 == 0o111, f"{name} 缺执行位"
    assert (app / "Contents" / "Info.plist").stat().st_mode & 0o111 == 0, "Info.plist 不该有执行位"

    plist: dict[str, Any] = plistlib.loads((app / "Contents" / "Info.plist").read_bytes())
    assert plist["CFBundleExecutable"] == "kailash-tunnel-client-ui"
    assert plist["CFBundleIdentifier"] == "com.wxcount.kailash-tunnel-client"
    assert plist["CFBundleName"] == "Kailash Tunnel Client"
    assert plist["CFBundleShortVersionString"] == "9.9.9"
    assert plist["CFBundleVersion"] == "9.9.9"
    assert plist["CFBundleIconFile"] == "kailash-tunnel-client"
    assert plist["CFBundlePackageType"] == "APPL"
    assert plist["CFBundleInfoDictionaryVersion"] == "6.0"
    assert plist["LSMinimumSystemVersion"] == build.MACOS_MIN_SYSTEM_VERSION

    build.assemble_macos_app(
        target, "9.9.9", build_dir, icons_dir, build.MACOS_INFO_PLIST_TEMPLATE, out_dir
    )

def test_assemble_macos_app_missing_executable_raises(tmp_path: Path) -> None:

    build: MacosPackaging = load_macos_module()
    build_dir, icons_dir = make_fake_macos_inputs(tmp_path)
    (build_dir / "chisel").unlink()
    target: Any = darwin_target(build, "amd64")

    with pytest.raises(RuntimeError, match="chisel"):
        build.assemble_macos_app(
            target, "9.9.9", build_dir, icons_dir, build.MACOS_INFO_PLIST_TEMPLATE, tmp_path
        )

def test_assemble_macos_app_missing_icon_raises(tmp_path: Path) -> None:

    build: MacosPackaging = load_macos_module()
    build_dir, icons_dir = make_fake_macos_inputs(tmp_path)
    (icons_dir / "kailash-tunnel-client.icns").unlink()
    target: Any = darwin_target(build, "arm64")

    with pytest.raises(RuntimeError, match="gen-icons"):
        build.assemble_macos_app(
            target, "9.9.9", build_dir, icons_dir, build.MACOS_INFO_PLIST_TEMPLATE, tmp_path
        )

def test_assemble_macos_app_rejects_non_darwin_target(tmp_path: Path) -> None:

    build: MacosPackaging = load_macos_module()
    build_dir, icons_dir = make_fake_macos_inputs(tmp_path)
    linux_target: Any = next(t for t in build.TARGETS if t.goos == "linux")

    with pytest.raises(RuntimeError, match="darwin"):
        build.assemble_macos_app(
            linux_target, "9.9.9", build_dir, icons_dir, build.MACOS_INFO_PLIST_TEMPLATE, tmp_path
        )

def test_render_info_plist_replaces_and_rejects_leftovers(tmp_path: Path) -> None:

    build: MacosPackaging = load_macos_module()
    template: Path = tmp_path / "Info.plist"

    template.write_text("v={{VERSION}} m={{MIN_MACOS}}", encoding="utf-8")
    assert build.render_info_plist(template, "1.2.3", "13.0") == "v=1.2.3 m=13.0"

    template.write_text("v={{VERSION}}", encoding="utf-8")
    with pytest.raises(RuntimeError, match="MIN_MACOS"):
        build.render_info_plist(template, "1.2.3", "13.0")

    template.write_text("x={{OTHER}} v={{VERSION}} m={{MIN_MACOS}}", encoding="utf-8")
    with pytest.raises(RuntimeError, match="占位符"):
        build.render_info_plist(template, "1.2.3", "13.0")

def test_real_template_parses_and_carries_expected_placeholders(tmp_path: Path) -> None:

    build: MacosPackaging = load_macos_module()
    rendered: str = build.render_info_plist(build.MACOS_INFO_PLIST_TEMPLATE, "0.10.4", "13.0")
    plist: dict[str, Any] = plistlib.loads(rendered.encode("utf-8"))
    assert plist["CFBundleShortVersionString"] == "0.10.4"
    assert plist["LSMinimumSystemVersion"] == "13.0"
    assert plist["CFBundleExecutable"] == "kailash-tunnel-client-ui"

def test_assembled_app_has_no_bundle_signature(tmp_path: Path) -> None:

    build: MacosPackaging = load_macos_module()
    build_dir, icons_dir = make_fake_macos_inputs(tmp_path)
    target: Any = darwin_target(build, "arm64")
    app: Path = build.assemble_macos_app(
        target, "9.9.9", build_dir, icons_dir, build.MACOS_INFO_PLIST_TEMPLATE, tmp_path
    )
    assert not (app / "Contents" / "_CodeSignature").exists()

    seal: Path = app / "Contents" / "_CodeSignature"
    seal.mkdir()
    with pytest.raises(RuntimeError, match="签名"):
        build._assert_no_bundle_signature(app)

ZAPP_TARBALL_FAKE_BYTES: bytes = make_go_tarball("zapp", "LICENSE")

ZAPP_URL_PREFIX: str = "https://github.com/ironpark/zapp/releases/download/"

class FakeZappRunner:

    def __init__(self) -> None:
        self.calls: list[list[str]] = []

    def __call__(self, argv: Sequence[str], cwd: Path, env: Mapping[str, str]) -> None:
        argv_list: list[str] = [str(item) for item in argv]
        self.calls.append(argv_list)
        output: Path = Path(argv_list[argv_list.index("--out") + 1])
        output.parent.mkdir(parents=True, exist_ok=True)
        output.write_bytes(b"fake-dmg-payload")

def macos_pins(module: MacosPackaging, tmp_path: Path, stage: Path, version: str) -> dict[str, str]:

    pins: dict[str, str] = dict(
        build_fake_pins(sha256(CHISEL_FAKE_BYTES), sha256(GO_TARBALL_FAKE_BYTES), sha256(RSRC_FAKE_BYTES))
    )
    pins["ZAPP_VERSION"] = version
    pins["ZAPP_LINUX_AMD64_SHA256"] = sha256(ZAPP_TARBALL_FAKE_BYTES)
    pins["ZAPP_LINUX_ARM64_SHA256"] = sha256(ZAPP_TARBALL_FAKE_BYTES)
    return pins

def test_ensure_zapp_downloads_verifies_and_extracts(tmp_path: Path) -> None:

    build: MacosPackaging = load_macos_module()
    stage: Path = tmp_path / "stage"
    pins: dict[str, str] = dict(
        build_fake_pins("0" * 64, "0" * 64, "0" * 64)
    )
    pins["ZAPP_VERSION"] = "1.7.1"
    pins["ZAPP_LINUX_AMD64_SHA256"] = sha256(ZAPP_TARBALL_FAKE_BYTES)
    pins["ZAPP_LINUX_ARM64_SHA256"] = sha256(ZAPP_TARBALL_FAKE_BYTES)
    downloader = UrlFakeDownloader([(ZAPP_URL_PREFIX, ZAPP_TARBALL_FAKE_BYTES)])

    zapp_bin: Path = build.ensure_zapp(pins, stage, download=downloader)

    asset_arch: str = {"amd64": "x86_64", "arm64": "arm64"}[build.host_arch()]
    expected_url: str = f"{ZAPP_URL_PREFIX}v1.7.1/zapp_Linux_{asset_arch}.tar.gz"
    assert downloader.calls == [expected_url]
    assert zapp_bin == stage / "zapp-toolchain-1.7.1" / "zapp"
    assert zapp_bin.is_file()
    assert zapp_bin.stat().st_mode & 0o111

    again: Path = build.ensure_zapp(pins, stage, download=downloader)
    assert again == zapp_bin
    assert downloader.calls == [expected_url]

def test_ensure_zapp_missing_binary_raises(tmp_path: Path) -> None:

    build: MacosPackaging = load_macos_module()
    stage: Path = tmp_path / "stage"
    pins: dict[str, str] = dict(build_fake_pins("0" * 64, "0" * 64, "0" * 64))
    pins["ZAPP_VERSION"] = "1.7.1"
    pins["ZAPP_LINUX_AMD64_SHA256"] = sha256(make_go_tarball("LICENSE"))
    pins["ZAPP_LINUX_ARM64_SHA256"] = sha256(make_go_tarball("LICENSE"))
    downloader = UrlFakeDownloader([(ZAPP_URL_PREFIX, make_go_tarball("LICENSE"))])

    with pytest.raises(RuntimeError, match="zapp"):
        build.ensure_zapp(pins, stage, download=downloader)

def test_build_macos_dmg_invokes_zapp_with_expected_flags(tmp_path: Path) -> None:

    build: MacosPackaging = load_macos_module()
    stage: Path = tmp_path / "stage"
    pins: dict[str, str] = macos_pins(build, tmp_path, stage, "1.7.1")
    app: Path = tmp_path / "bundle" / "Kailash Tunnel Client.app"
    app.mkdir(parents=True)
    output_dir: Path = tmp_path / "dist"
    runner = FakeZappRunner()
    downloader = UrlFakeDownloader([(ZAPP_URL_PREFIX, ZAPP_TARBALL_FAKE_BYTES)])
    target: Any = darwin_target(build, "arm64")

    dmg: Path = build.build_macos_dmg(
        target, pins, "0.10.4", app, output_dir, stage, runner=runner, download=downloader
    )

    assert dmg == output_dir / "kailash-tunnel-client-0.10.4-macos-arm64.dmg"
    assert dmg.read_bytes() == b"fake-dmg-payload"
    zapp_bin: Path = stage / "zapp-toolchain-1.7.1" / "zapp"
    assert runner.calls == [
        [
            str(zapp_bin),
            "dmg",
            "--no-config",
            "--app",
            str(app),
            "--out",
            str(dmg),
            "--no-sign",
            "--no-notarize",
        ]
    ]

def test_build_macos_dmg_missing_output_raises(tmp_path: Path) -> None:

    build: MacosPackaging = load_macos_module()
    stage: Path = tmp_path / "stage"
    pins: dict[str, str] = macos_pins(build, tmp_path, stage, "1.7.1")
    app: Path = tmp_path / "bundle" / "Kailash Tunnel Client.app"
    app.mkdir(parents=True)

    def silent_runner(argv: Sequence[str], cwd: Path, env: Mapping[str, str]) -> None:
                pass

    with pytest.raises(RuntimeError, match="zapp"):
        build.build_macos_dmg(
            darwin_target(build, "amd64"),
            pins,
            "0.10.4",
            app,
            tmp_path / "dist",
            stage,
            runner=silent_runner,
        )

def test_build_macos_dmgs_covers_both_darwin_architectures(tmp_path: Path) -> None:

    build: MacosPackaging = load_macos_module()
    dist_dir: Path = tmp_path / "dist-build"
    output_dir: Path = tmp_path / "dist"
    stage: Path = tmp_path / "stage"
    for target in build.TARGETS:
        if target.goos == "darwin":
            out: Path = dist_dir / target.dir_name
            out.mkdir(parents=True)
            for name in ("kailash-tunnel-client", "kailash-tunnel-client-ui", "chisel"):
                (out / name).write_bytes(b"fake-macho")
    icons_dir: Path = dist_dir / "icons"
    icons_dir.mkdir()
    (icons_dir / "kailash-tunnel-client.icns").write_bytes(b"icns")
    pins: dict[str, str] = macos_pins(build, tmp_path, stage, "1.7.1")
    runner = FakeZappRunner()
    downloader = UrlFakeDownloader([(ZAPP_URL_PREFIX, ZAPP_TARBALL_FAKE_BYTES)])

    dmgs: list[Path] = build.build_macos_dmgs(
        pins,
        "0.10.4",
        dist_dir=dist_dir,
        output_dir=output_dir,
        stage_dir=stage,
        runner=runner,
        download=downloader,
    )

    assert [path.name for path in dmgs] == [
        "kailash-tunnel-client-0.10.4-macos-amd64.dmg",
        "kailash-tunnel-client-0.10.4-macos-arm64.dmg",
    ]
    assert len(runner.calls) == 2
    for goarch in ("amd64", "arm64"):
        app: Path = dist_dir / f"app-darwin-{goarch}" / "Kailash Tunnel Client.app"
        plist: dict[str, Any] = plistlib.loads((app / "Contents" / "Info.plist").read_bytes())
        assert plist["CFBundleShortVersionString"] == "0.10.4"
        assert (app / "Contents" / "MacOS" / "chisel").is_file()

    assert runner.calls[0][runner.calls[0].index("--app") + 1] == str(
        dist_dir / "app-darwin-amd64" / "Kailash Tunnel Client.app"
    )
    assert runner.calls[1][runner.calls[1].index("--app") + 1] == str(
        dist_dir / "app-darwin-arm64" / "Kailash Tunnel Client.app"
    )

MAIN_VERSION_UNDER_TEST: str = "0.10.4"

def test_read_maven_version_reads_revision(tmp_path: Path) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    path: Path = tmp_path / "maven.config"

    path.write_text("-Drevision=0.10.3\n", encoding="utf-8")
    assert build.read_maven_version(path) == "0.10.3"

    path.write_text(
        "# 强制 jar 插件每次重建\n-Drevision=0.10.3\n-Dmaven.jar.forceCreation=true\n",
        encoding="utf-8",
    )
    assert build.read_maven_version(path) == "0.10.3"

def test_read_maven_version_missing_file_reports_source(tmp_path: Path) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())

    with pytest.raises(ValueError, match="--version"):
        build.read_maven_version(tmp_path / "missing" / "maven.config")

def test_read_maven_version_missing_revision_line(tmp_path: Path) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    path: Path = tmp_path / "maven.config"
    path.write_text("-Dmaven.jar.forceCreation=true\n", encoding="utf-8")

    with pytest.raises(ValueError, match="-Drevision"):
        build.read_maven_version(path)

def test_read_maven_version_rejects_duplicate_revision(tmp_path: Path) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    path: Path = tmp_path / "maven.config"
    path.write_text("-Drevision=0.10.3\n-Drevision=0.10.4\n", encoding="utf-8")

    with pytest.raises(ValueError, match="唯一"):
        build.read_maven_version(path)

@pytest.mark.parametrize("bad_revision", ["abc", "1.2", "v0.10.3", "0.10.3-beta"])
def test_read_maven_version_rejects_bad_format(tmp_path: Path, bad_revision: str) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    path: Path = tmp_path / "maven.config"
    path.write_text(f"-Drevision={bad_revision}\n", encoding="utf-8")

    with pytest.raises(ValueError) as error:
        build.read_maven_version(path)
    assert bad_revision in str(error.value)

@pytest.mark.parametrize("bad_version", ["1.2", "x/../y", "1&2"])
def test_main_rejects_bad_version_before_any_build_step(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch, bad_version: str
) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    dist_dir: Path = tmp_path / "dist"
    build_dist_dir: Path = tmp_path / "build-dist"
    dist_dir.mkdir()
    build_dist_dir.mkdir()
    monkeypatch.setattr(build, "DIST_DIR", dist_dir)
    monkeypatch.setattr(build, "BUILD_DIST_DIR", build_dist_dir)
    calls: list[str] = []
    monkeypatch.setattr(build, "read_pins", lambda *a, **k: calls.append("read_pins"))
    monkeypatch.setattr(
        build, "compile_platforms", lambda *a, **k: calls.append("compile")
    )
    monkeypatch.setattr(
        build, "build_selected_platforms", lambda *a, **k: calls.append("build")
    )

    with pytest.raises(ValueError) as error:
        build.main(["--version", bad_version, "--compile-only", "--linux"])

    assert bad_version in str(error.value)
    assert "产物文件名" in str(error.value)
    assert calls == []
    assert list(dist_dir.iterdir()) == []
    assert list(build_dist_dir.iterdir()) == []

def test_main_accepts_valid_version_and_reaches_compile(
    monkeypatch: pytest.MonkeyPatch,
) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    monkeypatch.setattr(build, "read_pins", lambda *a, **k: {})
    seen: dict[str, object] = {}

    def fake_compile(
        platforms: object, pins: object, version: str, **_kw: object
    ) -> None:
        seen["platforms"] = platforms
        seen["version"] = version

    monkeypatch.setattr(build, "compile_platforms", fake_compile)

    build.main(["--version", "0.10.4", "--compile-only", "--linux"])

    assert seen == {"platforms": ["linux"], "version": "0.10.4"}

def make_fingerprint_tree(tmp_path: Path) -> tuple[Path, Path]:

    tunnel: Path = tmp_path / "tunnel"
    repo: Path = tmp_path / "repo"
    for directory in (
        tunnel / "packaging" / "icons",
        tunnel / "packaging" / "linux",
        tunnel / "packaging" / "windows",
        tunnel / "packaging" / "macos",
        tunnel / "go-src" / "cmd",
        repo / "brand",
    ):
        directory.mkdir(parents=True)
    (tunnel / "build-packages.py").write_text("# build script\n", encoding="utf-8")
    (tunnel / "pins.env").write_text("GO_VERSION=1.27.3\n", encoding="utf-8")
    (tunnel / "packaging" / "icons" / "gen-icons.py").write_text("# icons\n", encoding="utf-8")
    (tunnel / "packaging" / "icons" / "tray-template.svg").write_text("<svg/>", encoding="utf-8")
    (tunnel / "packaging" / "linux" / "base.yaml").write_text("linux: base\n", encoding="utf-8")
    (tunnel / "packaging" / "windows" / "base.yaml").write_text("win: base\n", encoding="utf-8")
    (tunnel / "packaging" / "macos" / "Info.plist").write_text("<plist/>", encoding="utf-8")
    (tunnel / "go-src" / "go.mod").write_text("module x\n", encoding="utf-8")
    (tunnel / "go-src" / "go.sum").write_text("sum\n", encoding="utf-8")
    (tunnel / "go-src" / "cmd" / "main.go").write_text("package main\n", encoding="utf-8")
    (tunnel / "go-src" / "cmd" / "main_test.go").write_text("package main\n", encoding="utf-8")
    (repo / "brand" / "kailash-logo-color.svg").write_text("<svg logo/>", encoding="utf-8")
    (repo / "LICENSE").write_text("license text\n", encoding="utf-8")
    return tunnel, repo

def test_platform_fingerprint_is_deterministic(tmp_path: Path) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    tunnel, repo = make_fingerprint_tree(tmp_path)

    first: str = build.compute_platform_fingerprint(
        "linux", MAIN_VERSION_UNDER_TEST, tunnel_root=tunnel, repo_root=repo
    )
    second: str = build.compute_platform_fingerprint(
        "linux", MAIN_VERSION_UNDER_TEST, tunnel_root=tunnel, repo_root=repo
    )
    assert first == second
    assert f"version={MAIN_VERSION_UNDER_TEST}" in first
    assert first.splitlines()[-1].startswith("TOTAL  ")

def test_platform_fingerprint_changes_when_pins_value_changes(tmp_path: Path) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    tunnel, repo = make_fingerprint_tree(tmp_path)
    before: str = build.compute_platform_fingerprint(
        "linux", MAIN_VERSION_UNDER_TEST, tunnel_root=tunnel, repo_root=repo
    )

    pins_path: Path = tunnel / "pins.env"
    pins_path.write_text("GO_VERSION=1.28.0\n", encoding="utf-8")
    after: str = build.compute_platform_fingerprint(
        "linux", MAIN_VERSION_UNDER_TEST, tunnel_root=tunnel, repo_root=repo
    )

    assert before != after

def test_platform_fingerprint_changes_when_version_changes(tmp_path: Path) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    tunnel, repo = make_fingerprint_tree(tmp_path)

    old: str = build.compute_platform_fingerprint(
        "linux", "0.10.3", tunnel_root=tunnel, repo_root=repo
    )
    new: str = build.compute_platform_fingerprint(
        "linux", "0.10.4", tunnel_root=tunnel, repo_root=repo
    )
    assert old != new

def test_platform_fingerprint_license_scoped_to_linux_and_windows(tmp_path: Path) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    tunnel, repo = make_fingerprint_tree(tmp_path)
    linux_before: str = build.compute_platform_fingerprint(
        "linux", MAIN_VERSION_UNDER_TEST, tunnel_root=tunnel, repo_root=repo
    )
    macos_before: str = build.compute_platform_fingerprint(
        "macos", MAIN_VERSION_UNDER_TEST, tunnel_root=tunnel, repo_root=repo
    )
    windows_before: str = build.compute_platform_fingerprint(
        "windows", MAIN_VERSION_UNDER_TEST, tunnel_root=tunnel, repo_root=repo
    )

    license_path: Path = repo / "LICENSE"
    license_path.write_text("license text v2\n", encoding="utf-8")

    linux_after: str = build.compute_platform_fingerprint(
        "linux", MAIN_VERSION_UNDER_TEST, tunnel_root=tunnel, repo_root=repo
    )
    macos_after: str = build.compute_platform_fingerprint(
        "macos", MAIN_VERSION_UNDER_TEST, tunnel_root=tunnel, repo_root=repo
    )
    windows_after: str = build.compute_platform_fingerprint(
        "windows", MAIN_VERSION_UNDER_TEST, tunnel_root=tunnel, repo_root=repo
    )
    assert linux_before != linux_after
    assert windows_before != windows_after
    assert macos_before == macos_after

def test_platform_fingerprint_scoped_to_platform_packaging(tmp_path: Path) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    tunnel, repo = make_fingerprint_tree(tmp_path)
    linux_before: str = build.compute_platform_fingerprint(
        "linux", MAIN_VERSION_UNDER_TEST, tunnel_root=tunnel, repo_root=repo
    )
    macos_before: str = build.compute_platform_fingerprint(
        "macos", MAIN_VERSION_UNDER_TEST, tunnel_root=tunnel, repo_root=repo
    )

    (tunnel / "packaging" / "linux" / "base.yaml").write_text(
        "linux: base v2\n", encoding="utf-8"
    )
    linux_after: str = build.compute_platform_fingerprint(
        "linux", MAIN_VERSION_UNDER_TEST, tunnel_root=tunnel, repo_root=repo
    )
    macos_after: str = build.compute_platform_fingerprint(
        "macos", MAIN_VERSION_UNDER_TEST, tunnel_root=tunnel, repo_root=repo
    )
    assert linux_before != linux_after
    assert macos_before == macos_after

def test_platform_fingerprint_excludes_tests_and_caches(tmp_path: Path) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    tunnel, repo = make_fingerprint_tree(tmp_path)
    before: str = build.compute_platform_fingerprint(
        "linux", MAIN_VERSION_UNDER_TEST, tunnel_root=tunnel, repo_root=repo
    )

    (tunnel / "go-src" / "cmd" / "main_test.go").write_text(
        "package main\n// changed\n", encoding="utf-8"
    )
    pycache: Path = tunnel / "packaging" / "icons" / "__pycache__"
    pycache.mkdir()
    (pycache / "gen-icons.cpython-311.pyc").write_bytes(b"cache")

    after: str = build.compute_platform_fingerprint(
        "linux", MAIN_VERSION_UNDER_TEST, tunnel_root=tunnel, repo_root=repo
    )
    assert before == after

def test_platform_artifact_names_match_design() -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    version: str = MAIN_VERSION_UNDER_TEST

    assert build.platform_artifact_names("linux", version) == [
        f"kailash-tunnel-client-{version}-linux-amd64.tar.gz",
        f"kailash-tunnel-client-{version}-linux-arm64.tar.gz",
        f"kailash-tunnel-client_{version}_amd64.deb",
        f"kailash-tunnel-client-ui_{version}_amd64.deb",
        f"kailash-tunnel-client_{version}_arm64.deb",
        f"kailash-tunnel-client-ui_{version}_arm64.deb",
    ]
    assert build.platform_artifact_names("windows", version) == [
        f"kailash-tunnel-client-{version}-win-amd64.msi",
        f"kailash-tunnel-client-{version}-win-arm64.msi",
    ]
    assert build.platform_artifact_names("macos", version) == [
        f"kailash-tunnel-client-{version}-macos-amd64.dmg",
        f"kailash-tunnel-client-{version}-macos-arm64.dmg",
    ]
    assert len(build.all_artifact_names(version)) == 10
    with pytest.raises(RuntimeError, match="未知平台"):
        build.platform_artifact_names("freebsd", version)

def make_artifacts(build: BuildPackages, platforms: Sequence[str], version: str, dist: Path) -> None:

    dist.mkdir(parents=True, exist_ok=True)
    for platform in platforms:
        for name in build.platform_artifact_names(platform, version):
            (dist / name).write_bytes(b"fake-artifact")

def test_skip_when_fingerprint_matches_and_all_artifacts_present(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    dist: Path = tmp_path / "dist"
    make_artifacts(build, ["linux"], MAIN_VERSION_UNDER_TEST, dist)
    fingerprint: str = build.compute_platform_fingerprint("linux", MAIN_VERSION_UNDER_TEST)
    build.fingerprint_file_path("linux", dist).write_text(fingerprint, encoding="utf-8")
    calls: list[str] = []
    monkeypatch.setattr(build, "compile_platforms", lambda *a, **k: calls.append("compile"))
    monkeypatch.setattr(build, "package_platform", lambda *a, **k: calls.append("package"))

    built: list[str] = build.build_selected_platforms(
        ["linux"], {}, MAIN_VERSION_UNDER_TEST, dist_dir=dist
    )

    assert built == []
    assert calls == []

def test_rebuilds_when_one_artifact_missing(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    dist: Path = tmp_path / "dist"
    make_artifacts(build, ["linux"], MAIN_VERSION_UNDER_TEST, dist)
    fingerprint: str = build.compute_platform_fingerprint("linux", MAIN_VERSION_UNDER_TEST)
    build.fingerprint_file_path("linux", dist).write_text(fingerprint, encoding="utf-8")

    (dist / f"kailash-tunnel-client-ui_{MAIN_VERSION_UNDER_TEST}_arm64.deb").unlink()
    calls: list[str] = []
    monkeypatch.setattr(build, "compile_platforms", lambda *a, **k: calls.append("compile"))
    monkeypatch.setattr(build, "package_platform", lambda *a, **k: calls.append("package"))

    built: list[str] = build.build_selected_platforms(
        ["linux"], {}, MAIN_VERSION_UNDER_TEST, dist_dir=dist
    )

    assert built == ["linux"]
    assert calls == ["compile", "package"]

    assert build.fingerprint_file_path("linux", dist).is_file()

def test_rebuilds_when_fingerprint_file_missing(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    dist: Path = tmp_path / "dist"
    make_artifacts(build, ["macos"], MAIN_VERSION_UNDER_TEST, dist)
    calls: list[str] = []
    monkeypatch.setattr(build, "compile_platforms", lambda *a, **k: calls.append("compile"))
    monkeypatch.setattr(build, "package_platform", lambda *a, **k: calls.append("package"))

    built: list[str] = build.build_selected_platforms(
        ["macos"], {}, MAIN_VERSION_UNDER_TEST, dist_dir=dist
    )

    assert built == ["macos"]
    assert calls == ["compile", "package"]

def test_finalize_outputs_partial_platform_writes_no_checksums(tmp_path: Path) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    dist: Path = tmp_path / "dist"
    make_artifacts(build, ["linux"], MAIN_VERSION_UNDER_TEST, dist)

    build.finalize_outputs(["linux"], MAIN_VERSION_UNDER_TEST, output_dir=dist)

    assert not (dist / build.CHECKSUMS_FILE_NAME).exists()

def test_finalize_outputs_complete_writes_ten_line_checksums(tmp_path: Path) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    dist: Path = tmp_path / "dist"
    make_artifacts(build, list(build.PLATFORMS), MAIN_VERSION_UNDER_TEST, dist)

    build.finalize_outputs(list(build.PLATFORMS), MAIN_VERSION_UNDER_TEST, output_dir=dist)

    checksums: Path = dist / build.CHECKSUMS_FILE_NAME
    lines: list[str] = checksums.read_text(encoding="utf-8").splitlines()
    names: list[str] = build.all_artifact_names(MAIN_VERSION_UNDER_TEST)
    assert len(lines) == 10
    for line, name in zip(lines, names):
        digest: str
        filename: str
        digest, separator, filename = line.partition("  ")
        assert separator == "  " and filename == name
        assert re.fullmatch(r"[0-9a-f]{64}", digest) is not None
        assert (
            hashlib.sha256((dist / name).read_bytes()).hexdigest() == digest
        ), f"{name} 的 hash 与文件内容不符"

def test_finalize_outputs_missing_artifact_raises(tmp_path: Path) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    dist: Path = tmp_path / "dist"
    make_artifacts(build, ["windows"], MAIN_VERSION_UNDER_TEST, dist)
    (dist / f"kailash-tunnel-client-{MAIN_VERSION_UNDER_TEST}-win-arm64.msi").unlink()

    with pytest.raises(RuntimeError, match="win-arm64.msi"):
        build.finalize_outputs(["windows"], MAIN_VERSION_UNDER_TEST, output_dir=dist)

def test_write_checksums_file_hashes_match_content(tmp_path: Path) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    dist: Path = tmp_path / "dist"
    dist.mkdir()
    payloads: dict[str, bytes] = {"a.tar.gz": b"alpha", "b.deb": b"beta"}
    for name, payload in payloads.items():
        (dist / name).write_bytes(payload)

    checksums: Path = build.write_checksums(list(payloads), dist)

    assert checksums == dist / build.CHECKSUMS_FILE_NAME
    for line in checksums.read_text(encoding="utf-8").splitlines():
        digest, _, name = line.partition("  ")
        assert digest == hashlib.sha256(payloads[name]).hexdigest()

def test_selected_platforms_defaults_to_all() -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    parser: argparse.ArgumentParser = build.make_arg_parser()

    assert build.selected_platforms(parser.parse_args([])) == ["linux", "macos", "windows"]
    assert build.selected_platforms(parser.parse_args(["--linux"])) == ["linux"]
    assert build.selected_platforms(parser.parse_args(["--macos"])) == ["macos"]
    assert build.selected_platforms(parser.parse_args(["--windows"])) == ["windows"]
    assert build.selected_platforms(parser.parse_args(["--windows", "--macos"])) == [
        "macos",
        "windows",
    ]
    assert build.selected_platforms(parser.parse_args(["--linux", "--macos", "--windows"])) == [
        "linux",
        "macos",
        "windows",
    ]

def test_compile_platforms_builds_only_selected_platform(tmp_path: Path) -> None:

    build, stage, dist, go_src, downloader, runner = full_compile_setup(tmp_path)

    build.compile_platforms(
        ["linux"],
        build_fake_pins(
            sha256(CHISEL_FAKE_BYTES), sha256(GO_TARBALL_FAKE_BYTES), sha256(RSRC_FAKE_BYTES)
        ),
        VERSION_UNDER_TEST,
        stage_dir=stage,
        dist_dir=dist,
        go_src_dir=go_src,
        runner=runner,
        download=downloader,
    )

    gooses: set[str] = {env["GOOS"] for _argv, _cwd, env in runner.go_builds()}
    assert gooses == {"linux"}
    assert len(runner.go_builds()) == 4
    icon_calls: list[int] = [
        index for index, (argv, _cwd, _env) in enumerate(runner.calls) if argv[1].endswith("gen-icons.py")
    ]
    assert icon_calls == [0]

def test_resolve_msiinfo_prefers_env_override(tmp_path: Path, monkeypatch: pytest.MonkeyPatch) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    override: Path = tmp_path / "msiinfo"
    override.write_bytes(b"msiinfo")
    default: Path = tmp_path / "system-msiinfo"
    default.write_bytes(b"msiinfo")
    monkeypatch.setattr(build, "DEFAULT_MSIINFO_PATH", default)
    monkeypatch.setenv("TUNNEL_MSIINFO", str(override))

    assert build.resolve_msiinfo() == override

def test_resolve_msiinfo_falls_back_to_system_path(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    default: Path = tmp_path / "system-msiinfo"
    default.write_bytes(b"msiinfo")
    monkeypatch.setattr(build, "DEFAULT_MSIINFO_PATH", default)
    monkeypatch.delenv("TUNNEL_MSIINFO", raising=False)

    assert build.resolve_msiinfo() == default

def test_resolve_msiinfo_missing_everywhere_gives_guidance(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    monkeypatch.setattr(build, "DEFAULT_MSIINFO_PATH", tmp_path / "no-such-msiinfo")
    monkeypatch.delenv("TUNNEL_MSIINFO", raising=False)

    with pytest.raises(RuntimeError) as error:
        build.resolve_msiinfo()
    message: str = str(error.value)
    assert "apt-get install msitools" in message
    assert "TUNNEL_MSIINFO" in message

def test_resolve_msiinfo_env_override_missing_file_raises(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    monkeypatch.setenv("TUNNEL_MSIINFO", str(tmp_path / "ghost-msiinfo"))

    with pytest.raises(RuntimeError, match="TUNNEL_MSIINFO"):
        build.resolve_msiinfo()

def test_assert_built_cli_version_compares_version_output(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    cli_dir: Path = tmp_path / "linux-amd64"
    cli_dir.mkdir()
    (cli_dir / "kailash-tunnel-client").write_bytes(b"fake-elf")
    monkeypatch.setattr(build, "BUILD_DIST_DIR", tmp_path)
    monkeypatch.setattr(build, "host_arch", lambda: "amd64")

    seen_commands: list[list[str]] = []

    def good_capture(argv: Sequence[str], cwd: Path, env: Mapping[str, str]) -> str:
        seen_commands.append([str(item) for item in argv])
        return "0.10.4\n"

    build.assert_built_cli_version(MAIN_VERSION_UNDER_TEST, capture=good_capture)
    assert seen_commands == [[str(cli_dir / "kailash-tunnel-client"), "version"]]

    def stale_capture(argv: Sequence[str], cwd: Path, env: Mapping[str, str]) -> str:
        return "0.0.0-dev\n"

    with pytest.raises(RuntimeError, match="0.10.4"):
        build.assert_built_cli_version(MAIN_VERSION_UNDER_TEST, capture=stale_capture)

    (cli_dir / "kailash-tunnel-client").unlink()
    with pytest.raises(RuntimeError, match="编译产物"):
        build.assert_built_cli_version(MAIN_VERSION_UNDER_TEST, capture=good_capture)

def test_assert_app_plist_versions_reads_bundles_back(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    for goarch in ("amd64", "arm64"):
        contents: Path = (
            tmp_path / f"app-darwin-{goarch}" / "Kailash Tunnel Client.app" / "Contents"
        )
        contents.mkdir(parents=True)
        (contents / "Info.plist").write_bytes(
            plistlib.dumps({"CFBundleShortVersionString": MAIN_VERSION_UNDER_TEST})
        )
    monkeypatch.setattr(build, "BUILD_DIST_DIR", tmp_path)

    build.assert_app_plist_versions(MAIN_VERSION_UNDER_TEST)

    stale: Path = (
        tmp_path / "app-darwin-arm64" / "Kailash Tunnel Client.app" / "Contents" / "Info.plist"
    )
    stale.write_bytes(plistlib.dumps({"CFBundleShortVersionString": "0.0.9"}))
    with pytest.raises(RuntimeError, match="CFBundleShortVersionString"):
        build.assert_app_plist_versions(MAIN_VERSION_UNDER_TEST)

    stale.unlink()
    with pytest.raises(RuntimeError, match="找不到"):
        build.assert_app_plist_versions(MAIN_VERSION_UNDER_TEST)

def test_package_platform_linux_asserts_cli_version(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    dist: Path = tmp_path / "dist"
    tracked: list[str] = []

    def fake_targzs(version: str, *_args: Any, **_kwargs: Any) -> list[Path]:
        tracked.append("targz")
        return []

    def fake_debs(*args: Any, **kwargs: Any) -> list[Path]:
        tracked.append("debs")
        return []

    def failing_cli_assertion(version: str, *args: Any, **kwargs: Any) -> None:
        tracked.append("cli-assert")
        raise RuntimeError(f"version 输出不符：{version}")

    monkeypatch.setattr(build, "package_all_targzs", fake_targzs)
    monkeypatch.setattr(build, "package_all_debs", fake_debs)
    monkeypatch.setattr(build, "assert_built_cli_version", failing_cli_assertion)

    with pytest.raises(RuntimeError, match="version"):
        build.package_platform("linux", {}, MAIN_VERSION_UNDER_TEST, output_dir=dist)

    assert tracked == ["targz", "debs", "cli-assert"]

def test_package_platform_windows_verifies_with_resolved_msiinfo(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    dist: Path = tmp_path / "dist"
    msiinfo: Path = tmp_path / "msiinfo"
    msiinfo.write_bytes(b"x")
    monkeypatch.setattr(build, "resolve_msiinfo", lambda: msiinfo)
    packaged: list[str] = []
    verified: list[str] = []

    def fake_msi_package(
        target: Any,
        pins: Mapping[str, str],
        version: str,
        *,
        output_dir: Path,
        **kwargs: Any,
    ) -> Path:
        packaged.append(target.goarch)
        out: Path = output_dir / build.msi_output_name(version, target.goarch)
        return out

    def fake_verify(msi_path: Path, **kwargs: Any) -> None:
        verified.append(f"{msi_path.name}:{kwargs['msiinfo']}")

    monkeypatch.setattr(build, "msi_package", fake_msi_package)
    monkeypatch.setattr(build, "msi_verify_package", fake_verify)

    build.package_platform("windows", {}, MAIN_VERSION_UNDER_TEST, output_dir=dist)

    assert packaged == ["amd64", "arm64"]
    assert len(verified) == 2
    assert all(item.endswith(str(msiinfo)) for item in verified)

def test_package_platform_unknown_platform_raises() -> None:

    build: BuildPackages = cast(BuildPackages, load_module())
    with pytest.raises(RuntimeError, match="未知平台"):
        build.package_platform("freebsd", {}, MAIN_VERSION_UNDER_TEST)
