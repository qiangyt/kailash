# kailash-tunnel-client（消费方机器常驻隧道 client）

> **原生 CLI（Go）开发中（2026-12-13）**：命令行核心已实装，源码在 `go-src/`（模块
> `github.com/qiangyt/kailash/tunnel-client`），构建 `cd go-src && GOTOOLCHAIN=go1.27.3 go build ./cmd/kailash-tunnel-client`；
> 仓级门禁 = `venv/bin/python check.py`（第 3 步：gofmt / go vet / go test / 六目标交叉编译），
> 本地测试 `GOTOOLCHAIN=go1.27.3 go test -race ./...`。**各平台安装包目前生成不出来：
> 安装包编排（计划 D Task 3、4a、5–12）尚未实施。PACKAGING.md 已于 2026-12-14 按当前实施
> 状态重写；build-packages.sh 仍是旧脚本，勿用。** 下文「形态 B」描述的是现行设计的
> 安装形态，其中依赖安装包的步骤要等相应任务落地后才能执行。

连团队共享 kailash 的 chisel server，反向注册本机 SOCKS 口——chrome slot 的流量经隧道
回本机、由本机拨目标（用例 URL 恒 127.0.0.1:*）。**两种消费形态**：

## 形态 A：docker compose（开发机推荐，本仓自带）

前提：docker + 仓根两层 env 配好三键（见下）。启停脚本（cwd 任意，自定位仓根两层 env）：

```bash
kailash/tunnel-client/up.py     # compose up -d
kailash/tunnel-client/down.py   # compose down
```

判活：`docker logs kailash-tunnel-client`（日志 Connected (Latency…=通）。

等价手工命令（cwd 必须在 kailash 仓根——compose 只自动读 cwd 的 .env，直接在
本目录 `docker compose up` 会因读不到仓根两层 env 而插值 fail-fast）：

```bash
docker compose -f tunnel-client/docker-compose.yml --env-file .env --env-file .env.local up -d
docker compose -f tunnel-client/docker-compose.yml down
```

镜像 tag+digest 钉死（compose 内；升级 = kailash `build-image.py --push` 全部成功后**自动刷新**该行——`update_tunnel_client_pin`，跨 registry 发布跳过；消费方 git pull 后即拿到新 pin）。`up.py` 起前还会先查 pin 指向的 digest 在 registry 存活，死了报「git pull 刷新」并退出，不让 compose 报一句看不懂的 manifest unknown。
`network_mode: host` 是硬约束（bridge 里 127.0.0.1 是容器自己，回环目标全拨错——
2026-09-18 dev 栈实证 70 个前端用例全红）。

## 形态 B：原生 CLI（无 docker 机器 / Windows/macOS 开发机）

原生形态是一个 Go 命令行程序 `kailash-tunnel-client`（源码在 `go-src/`，命令行核心、
安装与服务管理已实装）加一个可选的托盘程序（MyGo，已实装）。**纯用户级安装，全程
不需要 root / 管理员。** 各平台安装包由构建编排生成——**该编排尚未实施（计划 D），
安装包目前下载不到**；下表的安装动作要等包可获取后再执行。

| 平台 | 包（生成待计划 D 任务） | 安装动作（包就绪后） | 后台常驻 |
|---|---|---|---|
| Linux | `tar.gz`（Task 6）；系统级另有两个 `.deb`（Task 5） | 解压后 `./kailash-tunnel-client install --user`（可选 `--linger`，登录前开机自启） | systemd **user** 单元，登录自启 |
| macOS | `.dmg`（Task 8、9） | 拖 `.app` 进 `~/Applications`，再跑一次 `install --user` | 两个 LaunchAgent（后台 + 托盘），登录自启 |
| Windows | `.msi`（Task 7） | 双击安装，按用户安装、不弹 UAC | 每用户计划任务（后台）+ 注册表 Run（托盘登录自启） |

安装后的程序落点（用户级）：Linux 在 `~/.local/`（`bin/` 下是 CLI，
`share/kailash-tunnel-client/` 下是托盘与 chisel）；macOS 在
`~/Applications/Kailash Tunnel Client.app`；Windows 在
`%LOCALAPPDATA%\Programs\Kailash Tunnel Client\`。卸载用
`kailash-tunnel-client uninstall`（配置和日志保留；`--purge` 连配置和日志一起删）。

配置文件是各平台用户目录下的 `client.env`，仅当前用户可读（Linux/macOS：文件 0600、
目录 0700；Windows：ACL 只保留该用户、SYSTEM 和 Administrators）：

| 平台 | 路径 |
|---|---|
| Linux（用户级） | `~/.config/kailash-tunnel-client/client.env` |
| Linux（系统级 `.deb`） | `/etc/credstore/kailash-tunnel-client.env`（root 0600） |
| macOS | `~/Library/Application Support/Kailash Tunnel Client/client.env` |
| Windows | `%LOCALAPPDATA%\Kailash Tunnel Client\client.env` |

安装不创建配置文件：后台程序发现没有配置就保持运行等待（不会无限重启）。手工填好
`client.env` 后执行 `kailash-tunnel-client restart` 生效；托盘（登录自启，配置窗口
可填）保存时自动重启。命令行可用 `status` / `start` / `stop` / `restart` / `logs`；
配置键见下节。

## 配置（两形态同一套语义）

| 键 | 形态 A 落点 | 形态 B 落点 |
|---|---|---|
| `KAILASH_TUNNEL_SERVER` | 仓根 `.env` | client.env |
| `KAILASH_CLIENT_USER`（按主机名） | 仓根 `.env.local` | client.env |
| `KAILASH_CLIENT_PASSWORD` | 仓根 `.env.local` | client.env |
| `KAILASH_SOCKS_PORT`（一人一机一口） | 仓根 `.env.local` | client.env |
| `KAILASH_EXTRA_DIAL_TARGETS`（可选） | 暂未接入（随计划 D Task 12 补进 compose） | client.env |

形态 B 的默认拨号策略只放行回环目标（127/8 与 ::1，任意端口）；要连本机网卡地址上
的服务时，用 `KAILASH_EXTRA_DIAL_TARGETS` 把目标加进白名单。

隧道凭证由形态各自的启动方从 `KAILASH_CLIENT_USER/PASSWORD` 组装——compose 和
`kailash-tunnel-client.sh`/`.ps1` 拼 `--auth <user>:<pass>`，原生 CLI 的 `run` 以
`AUTH=<user>:<pass>` 环境变量传给 chisel（拨号策略同理经 `CHISEL_DIAL_ALLOW` 传入）——
无独立 CHISEL_AUTH 配置键（2026-09-29
简化：user.py create 双平面同名同密码，隧道与 API 凭证恒等）。

## 消费方纪律（2026-09-29 定）

四仓（code/qc/wxcount-java/kailash）的管理脚本对本 client **只探测（fail-fast 给
指引）、不做启停**——client 属消费方机器的常驻设施，视同 kailash server（人工启停，
远端部署仓 `server/kailash` 的 up.py 同款口径）。e2e 需要 chrome slot 时假定隧道已在跑。
