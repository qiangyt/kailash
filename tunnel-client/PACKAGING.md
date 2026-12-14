# kailash-tunnel-client 打包与构建

> 本文 2026-12-14 按当前实施状态重写。原稿写的是上一套方案（上游 chisel 1.12.0、
> NSSM 服务、WiX/pkgbuild、`build-packages.sh` 出全平台安装包），与现状不符，已废弃。
>
> **当前状态一句话**：Go 命令行程序和托盘的源码已完整实施（计划 A、B、C），构建
> 工具的单项能力（版本钉点、校验下载、图标生成）也已实施（计划 D 的 Task 1、2、
> 3a、4）；但「一键把源码变成 11 个发布产物」的编排还没有——交叉编译、tar.gz、
> .deb、.msi、.dmg、指纹跳过、发布工作流、导出都归计划 D 未完成的任务，下文逐条
> 注明任务号。README「形态 B」说的安装包目前生成不出来，直到那些任务完成。

## 一、已经实现的

### 1. Go 源码（计划 A / B / C 已实施）

源码在 `go-src/`，模块名 `github.com/qiangyt/kailash/tunnel-client`，Go 1.27.3。

- **CLI**：`cmd/kailash-tunnel-client`，十一个子命令：`version`、`status`、`run`、
  `check`、`configure`、`start`、`stop`、`restart`、`logs`、`install`、`uninstall`。
  配置、拨号策略、运行编号、状态协议在 `internal/` 下；安装和服务管理器适配在
  `internal/install/`（含 systemd user unit、macOS plist、Windows 计划任务 XML 等
  模板资产）与 `internal/svc/`。CLI 的 `install` 子命令做纯用户级安装（不需要
  root）；Windows 不注册系统服务、不用 NSSM，后台常驻走每用户的计划任务。
- **托盘**：`cmd/kailash-tunnel-client-ui`（计划 C，已实施），MyGo 原生 UI 薄层，
  调 CLI 子进程拿状态；图标经 `internal/tray/assets/` 的 `go:embed` 编进程序。
- 本地构建与测试（可执行）：

  ```bash
  cd tunnel-client/go-src && GOTOOLCHAIN=go1.27.3 go build ./cmd/kailash-tunnel-client
  cd tunnel-client/go-src && GOTOOLCHAIN=go1.27.3 go test -race ./...
  ```

- **仓级门禁**（可执行，kailash 仓根）：`venv/bin/python check.py`。其中第 3 步
  go-tests 先跑图标生成（见下），再依次 gofmt、go vet、go test、六目标交叉编译与
  逐目标 vet、外来平台测试编译；第 6 步 mypy --strict 纳管 `build-packages.py`、
  `gen-icons.py` 与 `tests/`；第 7 步 pytest 收集 `tunnel-client/tests/`。
- **Linux 系统级 .deb 的打包资产已就位**：`packaging/linux/` 下有 nfpm 配置
  `base.yaml`、`ui.yaml`（版本和架构经 `${VERSION}`/`${ARCH}` 环境变量注入）和维护
  脚本 `postinst`/`prerm`/`postrm`，另有 `kailash-tunnel-client.service`、
  `.desktop`、`-ui.autostart`、`logrotate`。注意：配置文件写好了不等于能出包——
  真正调 nfpm 打包是计划 D Task 5，尚未实施。

### 2. 版本钉点 pins.env（计划 D Task 1 已完成）

`pins.env` 是构建用到的全部外部工具的唯一版本来源，共 19 键：

| 工具 | 键 |
|---|---|
| chisel fork `qiangyt/chisel` 1.12.0-wx.2 | `CHISEL_FORK_VERSION` + 六个平台的 `CHISEL_FORK_<OS>_<ARCH>_SHA256` |
| Go 1.27.3 | `GO_VERSION` + Linux amd64/arm64 两个 sha256 |
| nfpm 2.49.2（.deb 和 .msi 打包工具） | `NFPM_VERSION` + 两个 sha256 |
| zapp 1.7.1（.dmg 生成工具） | `ZAPP_VERSION` + 两个 sha256 |
| resvg 0.51.0（SVG 渲染，图标生成用） | `RESVG_VERSION` + 两个 sha256 |

配套测试 `tests/test_pins.py` 校验键齐全、哈希格式、版本号不带 `v` 前缀。

### 3. 下载与校验（计划 D Task 2 已完成）

`build-packages.py` 目前提供两个函数：`read_pins()`（读 pins.env，缺键、空值、
重复键、格式错都报错）和 `fetch()`（下载到 `tunnel-client/stage/`、校验 sha256、
缓存复用；缓存命中也重新校验，不符就删掉重下）。它们还是库函数，供图标生成和
后续任务消费；「把整个构建串起来」的主入口是 Task 10，尚未实施。

### 4. 图标生成（计划 D Task 4 已完成，可执行）

`packaging/icons/gen-icons.py` 从 `brand/kailash-logo-color.svg` 生成全部图标：

```bash
python3 tunnel-client/packaging/icons/gen-icons.py          # 产物已最新时自动跳过
python3 tunnel-client/packaging/icons/gen-icons.py --force  # 强制重生成
```

- 六张托盘 PNG（绿/黄/红三态 × 16px 和 32px @2x）生成到
  `go-src/internal/tray/assets/`（不入库），托盘程序 `go:embed` 编入；合成用的
  模板是 `packaging/icons/tray-template.svg`，logo 路径数据原样从 brand 读取，
  只替换状态圆点颜色。
- 应用图标生成到 `dist/build/icons/`（不入库）：hicolor 七个尺寸的 PNG
  （16/24/32/48/64/128/256）、Windows 用 `.ico`、macOS 用 `.icns`。
- 渲染器 resvg 按 pins.env 钉版，经 Task 2 的 `fetch` 下载校验后缓存在 `stage/`。
- 产物齐全且不旧于输入时自动跳过。渲染出的每张 PNG 落盘前先校验结构（签名、
  块 CRC、尺寸、RGBA）；`.ico`/`.icns` 由这些已校验的 PNG 封装，写盘一律走临时
  文件原子替换；增量判断时还会把现存产物整体逐个验一遍，坏了就重新生成。
- `check.py` 第 3 步在编译 Go 之前先调它，保证干净检出也能编译过。

### 5. 单元测试（已就位）

`tunnel-client/tests/` 下有 `test_pins.py`、`test_build_packages.py`、
`test_gen_icons.py` 三个文件，随 `check.py` 第 7 步跑，也可单独执行
`venv/bin/python -m pytest tunnel-client/tests -q`。

## 二、还没实现的（归计划 D，注明任务号）

以下能力设计里定了做法、代码还没有。**任何安装包今天都生成不出来**；引用到下面
任何一条时，请以「随计划 D Task N 落地」的口径表述。

| 任务 | 内容 | 现状 |
|---|---|---|
| Task 3 | 交叉编译编排：按 pins.env 的 Go 版本、CGO_ENABLED=0 编六个目标（linux/darwin/windows × amd64/arm64），版本号经 `-ldflags -X main.version` 注入；Windows 目标多编一个图形界面版 `kailash-tunnel-clientw.exe`（给计划任务用）；六个目标各自下载校验 chisel | 未实施 |
| Task 4a | 把 Task 4 生成的 `.ico` 嵌进 Windows 三个可执行文件（`.syso` 资源） | 未实施 |
| Task 5 | 两个 Linux `.deb`（基础包 + UI 包）：调 nfpm 打包、内容核对 | 资产已就位（见上），打包动作未实施 |
| Task 6 | Linux 用户级 `tar.gz`（CLI + 托盘 + chisel + 安装说明，解压后 `install --user`） | 未实施 |
| Task 7a | CLI 加 `prepare-upgrade` 命令、改升级判法（Windows MSI 升级先停进程） | 未实施 |
| Task 7 | 两个 Windows `.msi`：nfpm 按用户安装（不弹 UAC），带 `preinstall`/`postinstall`/`preremove` 三个 bat 和许可正文 | 未实施 |
| Task 8 | macOS `.app` 组装（`Info.plist`，`CFBundleExecutable` 指向托盘） | 未实施 |
| Task 9 | macOS `.dmg`（zapp 生成；Apple Silicon 的可执行文件由 Go 链接器自带 ad hoc 签名，不做整包签名和公证） | 未实施 |
| Task 10 | `build-packages.py` 主入口：`--linux/--macos/--windows/--version/--compile-only` 参数、11 个产物核对、版本号五位置一致性断言、每平台输入指纹与跳过、`SHA256SUMS.txt` | 未实施 |
| Task 11 | 公开仓发布工作流 `.github/workflows/release-tunnel-client.yml`（workflow_dispatch + dry_run，上传 GitHub Releases）和 `ci.yml` 的 Go job | 未实施 |
| Task 12 | `tunnel-client/` 进公开仓：改 `export-github.py` 排除规则、compose 镜像行改写公开地址 | 未实施 |
| Task 13 | `update-deps.py --apply chisel-fork=<版本>`：fork 升级一次改齐四处（`build-image.py`、`scripts/oss-release.py`、`pins.env`、`go.mod` 的 replace 行） | 未实施 |
| Task 14 | 文档定稿：README 重写公开/内网两版、本文按最终构建形态更新、文档站安装指南 | 未实施（本文是过渡版） |
| Task 15 | 端到端探针 `tests/probe_loopback.py`（六个平台组合真装真跑） | 未实施 |

计划 D 已完成的四个任务是：Task 1（pins.env）、Task 2（read_pins/fetch）、
Task 3a（CLI 的 Windows 补充：认 `kailash-tunnel-clientw.exe`、子进程不弹窗、
诊断写日志）、Task 4（图标生成）。

## 三、旧脚本 build-packages.sh 的现状

`build-packages.sh` 还在目录里，但它是上一套方案的骨架：只把上游
`jpillora/chisel` 的五个二进制下载到 `stage/`，安装包步骤是 TODO（脚本尾部注释
自己写明）。它读的版本钉点是 wxinfra env tools.py 的 `CHISEL_VERSION`（上游
chisel 1.12.0，env 工具安装用），不是原生包的钉点——原生包一律以 `pins.env`
为准。按设计 §9.1，这个脚本将由 `build-packages.py`
主入口取代（Task 10）。不要用它来装任何东西；跑它会往 `stage/` 塞进上游 chisel
的二进制——`stage/` 是 Task 2 定下的统一缓存目录（所有工具下载都落这里），两套
文件会混在一起。

## 四、目标产物与发布方式（照设计抄录，均未实施）

设计文档 §9.2 定的一次完整发布是 11 个文件，全部在 Linux 上构建（不需要 Mac 或
Windows 构建机，§9.3）：

| # | 文件 | 产出任务 |
|---|---|---|
| 1–2 | `kailash-tunnel-client-<version>-linux-<arch>.tar.gz`（amd64、arm64） | Task 6 |
| 3–6 | `kailash-tunnel-client_<version>_<arch>.deb` + `kailash-tunnel-client-ui_<version>_<arch>.deb`（amd64、arm64） | Task 5 |
| 7–8 | `kailash-tunnel-client-<version>-win-<arch>.msi`（amd64、arm64） | Task 7 |
| 9–10 | `kailash-tunnel-client-<version>-macos-<arch>.dmg`（amd64、arm64） | Task 8、9 |
| 11 | `SHA256SUMS.txt`（覆盖上面 10 个） | Task 10 |

版本号写进 Go 程序的 `version` 输出、deb 的 `Version`、MSI 的 `ProductVersion`、
`Info.plist` 和文件名五个位置，构建后逐项断言一致；每个平台一份输入指纹，指纹
相同且该平台全部产物都在才跳过重建（§9.5，Task 10）。

发布走公开仓的 GitHub Actions（D21，§9.7，Task 11）：`workflow_dispatch` 手动
触发、`dry_run` 默认只构建不上传、原生包上传到与 kailash 主发布同一个
`vX.Y.Z` Release。内网 Jenkins 不负责原生包。

## 五、与旧方案的关键差异（防止旧稿认知回流）

| 旧稿说法 | 现在的事实 |
|---|---|
| chisel 用上游 jpillora/chisel 1.12.0 | 用 fork `qiangyt/chisel` 1.12.0-wx.2（带 `--dial-allow` 拨号白名单），pins.env 六个 sha256 钉验 |
| Windows 注册 NSSM 系统服务 | 不用 NSSM、不注册任何系统服务；后台常驻是每用户的 Windows 计划任务（D6） |
| macOS 出 `.pkg`（pkgbuild） | macOS 出 `.app` + `.dmg`（D14），`.app` 装进 DMG 不单独发布 |
| Windows `.msi` 用 WiX v5 | MSI 用 nfpm 生成（2026-12-12 用户定，WiX 否决），和 `.deb` 同一个工具 |
| 版本单一源 = wxinfra env tools.py | 原生包的版本与校验单一源 = `tunnel-client/pins.env`；wxinfra env tools.py 那个 `CHISEL_VERSION` 是 env 工具安装（上游 chisel）的钉点，docker 镜像面的 fork 钉点在 kailash 仓 `build-image.py` 的常量里，三者互不相干 |
| macOS「内网分发」 | 原生包由公开仓 GitHub Actions 发布到 GitHub Releases（D21） |

设计全文：`docs/superpowers/specs/2026-12-12-tunnel-client-cross-platform-design.md`；
实施计划：`docs/superpowers/plans/2026-12-12-tunnel-client-{a,b,c,d}-*.md`。
