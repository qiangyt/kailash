# kailash-tunnel-client 打包与构建

> 本文描述当前的真实构建形态：全部构建任务已实施，`python3
> tunnel-client/build-packages.py` 一条命令把源码变成全部 11 个发布产物。
> 构建在 Linux 上完成（不需要 Mac 或 Windows 构建机），外部工具按版本钉点
> 自动下载校验。

## 一、构建入口：build-packages.py

一条命令出全部产物（在仓根或任意目录执行，只用 Python 标准库）：

```bash
python3 tunnel-client/build-packages.py
```

参数：

| 参数 | 作用 |
|---|---|
| `--linux` | 只构建 Linux 产物（2 个 tar.gz + 4 个 deb） |
| `--macos` | 只构建 macOS 产物（2 个 DMG） |
| `--windows` | 只构建 Windows 产物（2 个 MSI；内容核对需要 msitools 的 `msiinfo`，见下） |
| `--version X.Y.Z` | 版本号；不给则从仓根 `.mvn/maven.config` 的 `-Drevision` 读（必须是 X.Y.Z 三段数字） |
| `--compile-only` | 只交叉编译选中平台的目标，不打包（调试用） |

三个平台开关都不传时构建全部平台。

### 主流程

```text
1. 读 pins.env（缺键、空值、重复键、格式错都报错）
2. 取版本号：--version 给了就用它；否则读 .mvn/maven.config
3. 对选中的每个平台算输入指纹；指纹与上次相同且该平台全部产物都在 → 跳过
4. 需要构建的平台：下载校验 chisel → 生成图标 →（Windows 再生成 .syso 资源）
   → 交叉编译 CLI 和托盘 → 打包 → 自动核对内容与版本
5. 收尾：完整构建写 SHA256SUMS.txt（覆盖 10 个产物），然后核对产物齐全
```

### 版本号：一处注入，五处断言一致

同一个版本号写进：Go 程序的 `version` 输出、deb 的 `Version` 字段、MSI 的
`ProductVersion`、`Info.plist` 的 `CFBundleShortVersionString`、产物文件名。
构建后逐项自动断言一致，任何一项不符整个构建失败。

### 输入指纹与跳过

每个平台一份输入指纹，落在 `tunnel-client/dist/.inputs-<platform>.sha`。
指纹包含：版本号、`build-packages.py`、`pins.env`、`packaging/icons/` 与
`packaging/<平台>/` 的全部文件、`go-src/` 下的非测试 `.go` 加 `go.mod`、
`go.sum`、`brand/kailash-logo-color.svg`（Linux 和 Windows 另加仓根
`LICENSE`——许可正文装进 deb 的 copyright 和 MSI 的许可框）。

跳过条件是「指纹相同**且**该平台的全部产物都在」——只检查产物存在不够，
缺一个就重建。指纹在平台打包与核对全部成功之后才写，中途失败的平台下次
运行会重试。只升版本号也会重建（版本号算进指纹）。

只选部分平台时**不写** `SHA256SUMS.txt`——它只覆盖完整构建的 10 个产物，
写半份清单会让发布方误以为发布物齐全。

### Windows 核对工具 msiinfo 的位置

MSI 打包后的八项内容核对用 msitools 的 `msiinfo`。它不是 pins 管的构建
依赖：构建机装了就用系统路径 `/usr/bin/msiinfo`；没装就设环境变量
`TUNNEL_MSIINFO` 指向 `msiinfo` 可执行文件。两处都没有可用工具时构建在
Windows 打包那一步报错（给出上面两条补救路径），不会跳过核对。Debian/Ubuntu
上 `sudo apt-get install msitools` 即可；若从 .deb 解包取用，把 `LD_LIBRARY_PATH`
连同 `TUNNEL_MSIINFO` 一起指过去。

## 二、外部工具钉版：pins.env

`tunnel-client/pins.env` 是构建用到的全部外部工具的唯一版本来源，共 22 键。
构建时逐个下载、按 sha256 校验、缓存在 `tunnel-client/stage/`（缓存命中也
重新校验，不符就删掉重下）：

| 工具 | 键 | 用途 |
|---|---|---|
| chisel fork `qiangyt/chisel` 1.12.0-wx.2 | `CHISEL_FORK_VERSION` + 六个平台的 `CHISEL_FORK_<OS>_<ARCH>_SHA256` | 隧道核心，六个目标各自下载校验 |
| Go 1.27.3 | `GO_VERSION` + `GO_LINUX_<ARCH>_SHA256` | 交叉编译 CLI 和托盘 |
| nfpm 2.49.2 | `NFPM_VERSION` + 两个 sha256 | 打 .deb 和 .msi |
| zapp 1.7.1 | `ZAPP_VERSION` + 两个 sha256 | 生成 .dmg |
| resvg 0.51.0 | `RESVG_VERSION` + 两个 sha256 | SVG 渲染（图标生成） |
| rsrc 0.10.2 | `RSRC_VERSION` + 两个 sha256 | 生成 Windows 图标资源（.syso） |

配套测试 `tunnel-client/tests/test_pins.py` 校验键齐全、哈希格式、版本号不带
`v` 前缀。

## 三、11 个发布产物

一次完整发布有 11 个文件，全部落 `tunnel-client/dist/`，构建结束和上传之前
都按清单核对，少一个就算失败：

| # | 产物 | 产出函数（build-packages.py） | 自动核对 |
|---|---|---|---|
| 1–2 | `kailash-tunnel-client-<version>-linux-<arch>.tar.gz` | `package_linux_targz`（CLI + 托盘 + chisel + 英文安装说明） | `tar` 清单逐项、三个可执行文件执行位 |
| 3–4 | `kailash-tunnel-client_<version>_<arch>.deb`（基础包） | `package_deb`（nfpm，`packaging/linux/base.yaml`） | `dpkg-deb -c/-I` 期望文件表与 `Version` 字段、systemd 单元 `systemd-analyze verify`、LICENSE 落 copyright |
| 5–6 | `kailash-tunnel-client-ui_<version>_<arch>.deb`（UI 包，依赖基础包） | `package_deb`（nfpm，`packaging/linux/ui.yaml`） | 同上（另核 Depends 点名基础包） |
| 7–8 | `kailash-tunnel-client-<version>-win-<arch>.msi` | `msi_package`（nfpm，`packaging/windows/base.yaml` + 三个 bat） | `msi_verify_package` 八项（见下） |
| 9–10 | `kailash-tunnel-client-<version>-macos-<arch>.dmg` | `assemble_macos_app` + `build_macos_dmg`（zapp） | `plistlib` 读回 `CFBundleShortVersionString` 断言版本 |
| 11 | `SHA256SUMS.txt` | `write_checksums`（完整构建时写） | `sha256sum -c SHA256SUMS.txt` 在 `dist/` 里通过 |

`dist/` 里还有两个不是发布产物的子目录，都不入库，发布时只上传表里的 11 个文件：
`build/` 是中间产物（编译出的可执行文件、按 `pins.env` 下载并校验的 chisel、图标，
见第四、五节）；`msi/` 是每次构建 Windows 时把 `packaging/windows/base.yaml`
按版本和架构填好之后的两份 `windows-<arch>.nfpm.yaml`，nfpm 读的是渲染后的
这一份（2026-12-14 补）。

MSI 的八项内容核对（`msi_verify_package`，Linux 上能做的全部检查）：
① 文件表四个 exe + LICENSE 全落安装目录；② 欢迎页许可框文字与 LICENSE
逐字相同；③ 属性表无按机器安装属性、摘要字数统计 10（不提权）；④
`ProductVersion` 等于注入版本；⑤ `UpgradeCode` 等于该架构写死的升级码
（跨版本不变才能原地升级）；⑥ 注册表表只有记安装位置的一行；⑦ 三个维护
bat 原样在包里、路径写死；⑧ 自定义动作的安装执行顺序正确。

Linux 构建机上没有 Windows，MSI 装不装得上归真实机器验收；包内的内容
检查全部在构建时自动完成。同理，DMG 的挂载与 Gatekeeper 行为归 macOS
真机验收（验证指南见 `docs/superpowers/reports/` 下的真机验证指南——仅
内部仓持有）。

## 四、图标生成链

图标的唯一来源是 `brand/kailash-logo-color.svg`（彩色版），三个 SVG 一个
字节都不改；全部图标产物由构建生成、不入库：

```text
brand/kailash-logo-color.svg
  └─ packaging/icons/gen-icons.py（resvg 按 pins.env 钉版渲染）
       ├─ 托盘 PNG ×6：绿/黄/红三态 × 16px/32px
       │    → go-src/internal/tray/assets/（托盘程序 go:embed 编入）
       │    彩色版等比缩到 74% 放左上，右下角加带白边的状态圆点
       │    （合成模板 packaging/icons/tray-template.svg）
       └─ 应用图标 → dist/build/icons/
            ├─ hicolor 七尺寸 PNG（16–256，Linux 应用列表）
            ├─ kailash-tunnel-client.ico（MSI 与 Windows 程序）
            └─ kailash-tunnel-client.icns（.app 与 DMG）
```

单独跑图标生成（产物已最新时自动跳过）：

```bash
python3 tunnel-client/packaging/icons/gen-icons.py          # 产物已最新时自动跳过
python3 tunnel-client/packaging/icons/gen-icons.py --force  # 强制重生成
```

`build-packages.py` 编译任何目标之前先跑它——`go:embed` 找不到托盘 PNG
时整个包编译不过。渲染出的每张 PNG 落盘前校验结构（签名、块 CRC、尺寸、
RGBA）；`.ico`/`.icns` 由已校验的 PNG 封装，写盘走临时文件原子替换。

**Windows 图标嵌入（rsrc）**：编译 Windows 目标之前，rsrc（按 pins.env
钉版）从 `.ico` 生成 `.syso` 资源文件放进 CLI 和托盘两个 Go 包目录，Go
链接器把它编进可执行文件；三个 exe 共用同一份资源（各 7 个 RT_ICON +
1 个 RT_GROUP_ICON）。`.syso` 不入库、编完立刻删（两份架构不能混）。

## 五、六个目标的交叉编译

`CGO_ENABLED=0`，Go 版本按 `pins.env`，版本号经 `-ldflags "-X
main.version=<版本>"` 注入：

| 目标 | 产物 |
|---|---|
| linux/amd64、linux/arm64 | `kailash-tunnel-client`、`kailash-tunnel-client-ui` |
| darwin/amd64、darwin/arm64 | 同上（arm64 的可执行文件由 Go 链接器自动带 ad hoc 签名，满足 Apple Silicon 的内核要求；应用包本身不签名、不做公证） |
| windows/amd64、windows/arm64 | `kailash-tunnel-client.exe`（字符界面）、`kailash-tunnel-clientw.exe`（图形界面，给计划任务用）、`kailash-tunnel-client-ui.exe`（图形界面）、`chisel.exe` |

Windows 的托盘和 `clientw` 带 `-H windowsgui`（避免计划任务/托盘启动时
弹出控制台窗口）；终端里用的 CLI 保持字符界面。每个目标的 chisel 从 fork
release 下载、按 `pins.env` 校验后放进产物目录。

## 六、发布

原生包由公开仓的 GitHub Actions 构建并发布：`release-tunnel-client.yml`
工作流按 tag 检出、装钉版工具、跑 `python3 tunnel-client/build-packages.py`、
核对 11 个文件齐全并重算 sha256 后上传到该 tag 的 GitHub Release；
`ci.yml` 里的 go job 在每次推送和 PR 时跑测试与六目标交叉编译。日常发版
仍是 kailash 仓的 `publish.py` 流水线，原生包的发布是公开仓里的独立手动
触发工作流（`workflow_dispatch`，带 `dry_run`）。

升级 chisel fork 时四处一起改：`build-image.py`、`scripts/oss-release.py`、
`tunnel-client/pins.env`、`tunnel-client/go-src/go.mod` 的 replace 行——
用 kailash 仓的 `venv/bin/python update-deps.py --apply
chisel-fork=<带 v 的版本>` 一次改齐（该脚本仅内部仓持有）。

## 七、与旧方案的关键差异（防止旧稿认知回流）

| 旧稿说法 | 现在的事实 |
|---|---|
| 构建入口 `build-packages.sh` | 已退役删除；唯一入口是 `build-packages.py` |
| chisel 用上游 jpillora/chisel 1.12.0 | 用 fork `qiangyt/chisel` 1.12.0-wx.2（带 `--dial-allow` 拨号白名单），pins.env 六个 sha256 钉验 |
| Windows 注册 NSSM 系统服务 | 不用 NSSM、不注册任何系统服务；后台常驻是每用户的 Windows 计划任务 |
| macOS 出 `.pkg`（pkgbuild） | macOS 出 `.app` + `.dmg`，`.app` 装进 DMG 不单独发布 |
| Windows `.msi` 用 WiX v5 | MSI 用 nfpm 生成，和 `.deb` 同一个工具 |
| 版本单一源 = wxinfra env tools.py | 原生包的版本与校验单一源 = `tunnel-client/pins.env`（Go、nfpm、zapp、resvg、rsrc 同在此钉版）；wxinfra env tools.py 的 `CHISEL_VERSION` 是 env 工具安装（上游 chisel）的钉点，docker 镜像面的 fork 钉点在 kailash 仓 `build-image.py` 的常量里，三者互不相干 |
| macOS「内网分发」 | 原生包由公开仓 GitHub Actions 发布到 GitHub Releases |

设计全文：`docs/superpowers/specs/2026-12-12-tunnel-client-cross-platform-design.md`；
实施计划：`docs/superpowers/plans/2026-12-12-tunnel-client-{a,b,c,d}-*.md`（仅
内部仓持有）。
