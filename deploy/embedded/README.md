# kailash embedded 演示栈

用最少服务演示**内嵌 agent 模式**：kailash 引擎与 agent 内核跑在同一个 JVM 里（指令是方法
直调，零 WebSocket），只挂一个 PostgreSQL 实例。Compose 项目名 `kailash-embedded`，宿主端口
**14xxx** 段。

## 服务清单

- `kailash`：引擎 + 内嵌 agent（`KAILASH_AGENT_EMBEDDED=true`，
  `KAILASH_AGENT_EMBEDDED_CONFIG=/agent/agent.yml`），元数据库用默认 SQLite
  （`/data/kailash.db` → `./data/kailash/kailash.db`）
- `pg-1`：唯一资源实例
- `kailash-init-accounts` / `kailash-init`：建号与就绪校验，两者都带 `--no-relay`
  （本栈没有独立 cdp-relay，不伪造 relay 健康门）

**没有**独立 `kailash-agent`、CDP relay、隧道 server/client，也没有公共 agent 账号。内嵌
agent 归属系统 PROVIDER 池（`agent_id=agent-embedded`），`tenant-default` 租户经 PROVIDER
兜底使用它的实例；`configs/agent.yml` **不得申报 `site`**（申报即启动 400）。

## 组合镜像（app + PG driver）

引擎镜像 agent-only 拓扑起零 driver；内嵌宿主要执行 agent.yml 申报的实例，需要 PG driver
bean。`Dockerfile` 从 `${KAILASH_AGENT_IMAGE}` 提取
`BOOT-INF/lib/kailash-plugin-pg-driver-*.jar` 与 `postgresql-*.jar`，复制进
`${KAILASH_APP_IMAGE}` 的 `/plugins/`（app 已带 PG sdk，不重复复制）。两个基础镜像必须同
revision；`up.py` 会先 `docker compose build kailash`。

## init 镜像必须本地构建

`--no-relay` 是本栈新增的 init 模式，发布版 init 镜像尚不含。首次部署前在仓库根执行：

```bash
mkdir -p kailash-init/target/docker
cp LICENSE kailash-init/target/docker/LICENSE
docker build -t kailash-init-local:dev kailash-init
```

`.env.example` 的 `KAILASH_INIT_IMAGE` 已指向 `kailash-init-local:dev`。

## 端口与持久化（14xxx）

| 键 | 端口 | 服务 |
| --- | --- | --- |
| `KAILASH_API_PORT` | 14080 | kailash API |
| `PG_PORT` | 14432 | pg-1 |

- SQLite：`./data/kailash`（`/data` bind mount）
- agent 快照：`agent.snapshot.dir=/data/agent-snapshots` → `./data/agent-snapshots`
- 两者都进备份清单（`backup.py state` 覆盖 SQLite；`backup.py infra` 覆盖 PG 数据与快照）

## 快速开始

```bash
cd deploy/embedded
cp .env.example .env
python3 init.py
python3 up.py              # 先构建组合镜像并拉基础镜像
python3 check.py --smoke-slot   # 默认 acquire PostgreSQL；实例归属应为 agent-embedded
```

## 运维与限制

```bash
python3 user.py create alice '<password>'   # 只建 kailash API 用户（无隧道同步）
python3 backup.py state                     # 配置/状态文件（全停式；含 SQLite 元库）
python3 backup.py infra                     # 资源数据 + agent 快照（全停式）
python3 restore.py infra <archive>
python3 update-deps.py
python3 down.py
```

限制：只有 PostgreSQL 一类；单机/演示用途，不建议作为多租户生产栈。需要更多类别或独立
agent 请用 `deploy/full/` 或 `deploy/standard/`。
