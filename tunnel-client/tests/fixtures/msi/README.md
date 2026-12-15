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

样本可以用本仓构建脚本在任何一台能跑 nfpm 的 Linux 机器上重新生成
（VERSION=0.0.0、ARCH=amd64、四个 exe 用占位内容）；基准必须在一个
有 msiinfo 的机器上采。可照做的办法（Debian 12 容器，msitools 版本
0.101，和现存基准同一个版本）：

```bash
docker run --rm -v "$PWD:/work" -w /work debian:12 sh -c '
  apt-get update >/dev/null && apt-get install -y --no-install-recommends msitools python3 >/dev/null
  msiinfo --version   # 应打印 msiinfo (msitools) version 0.101
  # 1) msiinfo tables <样本>        列出全部表名
  # 2) 对每张表：msiinfo export <样本> <表名>  >  export-<表名>.msiinfo
  #    （含 _SummaryInformation、_ForceCodepage 两张伪表）
  # 3) msiinfo suminfo <样本> > suminfo.msiinfo
  #    msiinfo tables <样本> > tables.msiinfo
  #    msiinfo streams <样本> > streams.msiinfo
  # 重定向一律用二进制原样写盘，不做任何文本处理（保留 \r\n）。'
```

采完逐条检查：退出码 0、标准错误为空。重新生成只覆盖「样本 + 它的基准」；
三个变体样本不重新生成——它们是调研时用 go-msi v0.6.1 的样例生成器造的，
生成器不在本仓。将来换 go-msi 大版本时，把三个变体连同基准一起重做。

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
`tunnel-client/packaging/windows/scripts/` 下三个 bat 脚本、nfpm 的版本
（`pins.env` 里的 NFPM_VERSION）、占位 exe 的内容。逐个核对哪个变了；
如果是有意的改动，重采样本的全部基准后再更新钉值和基准。

## 内容红线

样本和基准都会随仓库导出到公开仓，里面不能有内网地址和凭证。
现有素材里只有产品信息（Manufacturer/Author 是组织名）、许可正文
（公开仓 LICENSE 的原文）和合成测试内容；重采时同样要过一遍敏感信息检查。
