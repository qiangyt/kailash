# MSI 测试素材（tests/fixtures/msi/）

本目录存放 MSI 读表模块（`tunnel-client/msi_reader.py`）和构建脚本八项核对
的测试素材：一个用本仓构建脚本生成的样本 MSI、用独立工具 msiinfo（msitools
0.101）采的基准输出、三个调研期用 go-msi 现场造的格式变体样本及其基准。
测试断言「新读法渲染出的文本和基准逐字节相同」，所以基准必须来自一个
独立的实现，不能由被测代码自己生成。

## 文件清单

| 路径 | 内容 |
|---|---|
| `sample-win-amd64.msi` | 样本 MSI：`VERSION=0.0.0`、`ARCH=amd64`，用本仓 `tunnel-client/build-packages.py` 的打包函数 + 钉版 nfpm 生成；四个 exe 是占位内容（见下） |
| `msiinfo/sample/export-<表名>.msiinfo`（29 个） | 样本里每张表经 `msiinfo export <样本> <表名>` 导出的原始文本（原样保留 `\r\n` 行尾） |
| `msiinfo/sample/suminfo.msiinfo`、`tables.msiinfo`、`streams.msiinfo` | 样本的 `msiinfo suminfo` / `tables` / `streams` 原始输出 |
| `variants/latin1-x64.msi`、`variants/cjk-arm64.msi`、`variants/bigstring-x64.msi` | 三个格式变体样本（非 ASCII 代码页、摘要信息 GBK 代码页、超过 65535 字节的单条字符串），调研期用 go-msi v0.6.1 的样例生成器造 |
| `msiinfo/variants/<名字>/` | 各变体样本自己的基准（它有的每张表的 `export-<表名>.msiinfo` 加 `suminfo`、`tables`、`streams`） |

后缀用 `.msiinfo` 不用 `.txt`：本仓的导出工具对 `.txt` 会去掉所有回车符，
而 msiinfo 的输出行尾是 `\r\n`，`.msiinfo` 原样放行，基准才能和源文件逐字节一致。

## 占位 exe 的内容

样本里的四个可执行文件不是真程序，内容定死为 ASCII 文本
`MZ-placeholder-` 加它自己的文件名（如 `MZ-placeholder-kailash-tunnel-client.exe`）。
占位内容会进产物（MSI 内嵌的 cab），所以不能改——改了样本的 sha256 就变，
基准也得重采。

## 怎么重新生成样本和基准

分两步：先在仓库的一个可写副本里用本仓构建脚本生成样本，再在容器里用
msiinfo 采基准。动手前先知道两件事：

- 样本靠三样东西生成：`tunnel-client/build-packages.py` 的 `msi_package`
  打包函数、脚本按 `pins.env` 的 `NFPM_VERSION` 钉版下载的 nfpm（第一次
  会下载进副本自己的 `stage/`）、四个占位 exe（内容见上节）。VERSION=
  0.0.0、ARCH=amd64。做法：把四个占位 exe 放进副本的
  `tunnel-client/dist/build/windows-amd64/`（内容 = `MZ-placeholder-` 加
  各自文件名，字节定死），用仓 venv 的 Python 调 `msi_package`（windows
  的 amd64 目标）生成两次、两次逐字节相同才可用（可复现性检查），然后
  覆盖本目录的 `sample-win-amd64.msi`。完整生成器脚本由维护者提供（不在
  仓），上列步骤是它做的全部事情。
- 基准的时间戳依赖采样机的时区：msiinfo 按**采样机的本地时区**渲染
  `suminfo.msiinfo` 里的 `Created`/`Last saved`（现存基准是东八区渲染出的
  `Created: Wed Jan  1 08:00:00 2020`，测试里也写死了东八区）。所以采
  基准的机器必须在东八区——换一个时区重采，这两行基准就和测试对不上。
  不在东八区的机器就在容器里设 `TZ=Asia/Shanghai`（下面的命令已带上）。

采基准可照做的命令（Debian 12 容器，msitools 0.101，和现存基准同一个
版本）：

```bash
docker run --rm -e TZ=Asia/Shanghai -v "$PWD:/work" -w /work debian:12 sh -c '
  apt-get update >/dev/null && apt-get install -y --no-install-recommends msitools tzdata >/dev/null
  msiinfo --version
  msiinfo tables sample-win-amd64.msi  > tables.msiinfo
  msiinfo suminfo sample-win-amd64.msi > suminfo.msiinfo
  msiinfo streams sample-win-amd64.msi > streams.msiinfo
  for t in $(msiinfo tables sample-win-amd64.msi); do
    msiinfo export sample-win-amd64.msi "$t" > "export-$t.msiinfo"
  done'
```

`msiinfo tables` 列出的 29 张表含 `_SummaryInformation`、`_ForceCodepage`
两张伪表，循环会连它们一起导出，正好是本目录现存的 29 个
`export-<表名>.msiinfo`。采完逐条检查：退出码 0、标准错误为空；重定向
一律是二进制原样写盘，不做任何文本处理（保留 `\r\n`）。重新生成只覆盖
「样本 + 它的基准」；三个变体样本不重新生成——它们是调研时用 go-msi
v0.6.1 的样例生成器造的，生成器不在本仓。将来换 go-msi 大版本时，把
三个变体连同基准一起重做。

## sha256 钉点

样本的 sha256 钉在 `tunnel-client/tests/test_msi_reader.py` 里：

```
35,328 字节
sha256 = 536b0b5046e1a3af2c0bacedaac3cfff2c39932a88f6b23397804aeb0e6f1aaa

（2026-12-15 重做一次：三个维护 .bat 去掉了 rem 文档行——导出引擎对 .bat
剥 rem/:: 注释行，带注释会让公开树与源树字节不一致、样本的八项核对在公开树
失败；脚本语义的说明在 packaging/windows/base.yaml 头注释里。这属于上面列的
输入变化（脚本内容），按流程重做样本与基准并更新本文件与测试里的 sha256。）
```

**重新生成后如果 sha256 变了，先查是哪个输入变了，不能直接改测试里钉的值。**
会进样本的输入有：仓根 `LICENSE` 的全文（许可框文字）、
`tunnel-client/packaging/windows/base.yaml`（nfpm 配置）、
`tunnel-client/packaging/windows/` 下的三个 bat 脚本（`preinstall.bat`、
`postinstall.bat`、`preremove.bat`）、nfpm 的版本
（`pins.env` 里的 NFPM_VERSION）、占位 exe 的内容。逐个核对哪个变了；
如果是有意的改动，重采样本的全部基准后再更新钉值和基准。

## 内容红线

样本和基准都会随仓库导出到公开仓，里面不能有内网地址和凭证。
现有素材里只有产品信息（Manufacturer/Author 是组织名）、许可正文
（公开仓 LICENSE 的原文）和合成测试内容；重采时同样要过一遍敏感信息检查。
