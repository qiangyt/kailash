#
# Copyright (c) 2026 Yiting Qiang
# SPDX-License-Identifier: BUSL-1.1
#

from __future__ import annotations

import hashlib
import importlib.util
import io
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

class BuildPackages(Protocol):

    TARGETS: Sequence[Any]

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
