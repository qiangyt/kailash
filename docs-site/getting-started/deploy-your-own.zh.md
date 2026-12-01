# 部署自己的实例

本页面向要在自己机器或服务器上部署 kailash 的读者：完整的首次部署流程、端口表、以及 Compose 栈的日常启停。（只想要五分钟极速版的请看[快速开始](quickstart.zh.md)。）

整套栈在仓的 `e2e/stack/` 目录里，以单个 Docker Compose 项目运行。两个 env 文件驱动它：`.env`（你从 `.env.example` 拷出来——镜像 tag、端口、非敏感默认值）和 `.env.secrets`（你自建——必填口令）。下面每条 compose 命令都用 `--env-file` 同时传这两个文件。

## 部署形态 { #topologies }

kailash 有两种部署形态；本页走的是 Compose 栈（分离式）：

- **分离式（本页）**——kailash 控制面容器 + 一个或多个独立 `kailash-agent` 数据面容器。agent 持有全部 driver 与实例凭证，经反向 WebSocket RPC 连控制面。公共、局域网、BYOC 场景的 agent 都是这个形态。
- **一体式（单 JVM）**——设 `kailash.agent.embedded=true` 并把 `kailash.agent.embedded-config` 指向一份 `agent.yml`：agent 内核直接装配进引擎所在 JVM，指令为方法直调（不走 WebSocket）。适合单机部署与本地开发；仓库自身的集成测试全跑这个形态。内嵌 agent 是系统提供的，按 PROVIDER 池注册：它的 `agent.yml` 不得申报 `site`（申报了启动即失败，报 `400 site must not be declared …`）；租户经 PROVIDER 兜底使用它的实例——内建 `default` 租户自带开启。

两种形态共用同一份 `agent.yml` schema——同结构同键，一份清单文件两种宿主。

## 首次部署

以下命令都在 `e2e/stack/` 目录下执行：

1. **建 `.env`**——`cp .env.example .env` 后按需调整：镜像 tag、下面的端口表、非密标识符。端口只在撞车时才需要改。
2. **建 `.env.secrets`**——必填口令，每键一行（`KAILASH_ROOT_PASSWORD`、`KAILASH_CLIENT_PASSWORD`、`MINIO_ROOT_PASSWORD`、`MYSQL_ROOT_PASSWORD`、`RABBITMQ_DEFAULT_PASSWORD`、`REDIS_ADMIN_PASSWORD`、`HATCHET_ADMIN_PASSWORD`、`HATCHET_META_PG_PASSWORD`、`KAILASH_CDP_RELAY_AGENT_PASSWORD`、`KAILASH_PUBLIC_AGENT_PASSWORD`）。`KAILASH_PUBLIC_AGENT_USERNAME` 特意不在这份清单里：它在 `.env`（从 `.env.example` 拷来）里自带可用缺省值（`kailash-public-agent`）——要改 agent 账号名就改 `.env` 里的这一键（不是 `.env.secrets`），`kailash-init` 建号与 agent 容器 login 消费同一个键。缺键时 compose 直接以 `missing <KEY>` fail-fast；凡是要暴露到 localhost 以外的部署，请填真实值。local 模式下 init 自动建 relay 与 agent 的 AGENT 账号，两者用各自账号密码 login，不需要手工准备 token；本阶段 external 模式还要把 `KAILASH_CDP_RELAY_CONTROL_PLANE_TOKEN` 配成 IAM 签发的 ROOT 服务 token。
3. **export 拨号地址**——消费方访问栈所用的宿主地址。它必须同时被你的机器和栈内容器拨通（下一步会把它渲染进 agent 注册的 endpoint）：

   ```bash
   export INFRA_HOST_ADDR=<两边都可达的地址，如本机 LAN IP>
   ```

4. **渲染 agent 清单并起栈**——栈内数据面 agent 读的是实例清单的渲染件（`agent.yml` 是带 `${INFRA_HOST_ADDR}` 占位符的模板；`runtime/` 不进 git，先建目录再重定向——启动脚本会代建，手工路径跳过这步下面的重定向会失败）：

   ```bash
   mkdir -p runtime
   sed "s/\${INFRA_HOST_ADDR}/$INFRA_HOST_ADDR/g" agent/agent.yml \
     > runtime/agent-runtime.yml
   docker compose --env-file .env --env-file .env.secrets --profile mysql up -d
   ```

   （`--profile mysql` 带上两个 MySQL 实例；不跑 MySQL 就去掉它。建了仓 venv 的仓库开发者可以在仓根改跑 `venv/bin/python e2e/stack/up.py`——探测、渲染、起栈一步完成。）

5. **等就绪**——

   ```bash
   docker wait kailash-init
   ```

   `kailash-init` 是一次性容器：建号（client 用户、relay AGENT、公共 agent AGENT）、完成就绪校验（各 category 实例计数达到 agent 申报数、relay 健康）后退出。退出码 0 = 全栈就绪；非零说明某一步失败——用 `docker logs kailash-init` 查看原因。

## 端口 { #ports }

以下为 `.env.example` 自带的默认值——撞端口就改 `.env`：

| 端口 | 用途 |
| --- | --- |
| 18080 | kailash REST API + 内嵌管理 UI |
| 18081 | 独立 CDP relay（Chrome WebSocket 流量） |
| 18082 | 栈内 agent 的内嵌 CDP relay（chrome slot endpoint 缺省基址） |
| 19100 | 反向隧道（chisel）控制口——只绑回环 |
| 15432 | PostgreSQL |
| 15433 | Hatchet 自己的 meta PostgreSQL |
| 16379 | Redis |
| 19200 | Elasticsearch |
| 19000 / 19001 | MinIO API / 控制台 |
| 17077 / 18888 | Hatchet gRPC / REST |
| 13306 / 13307 | MySQL 8.4 / 9.x |
| 15672 / 19672 | RabbitMQ AMQP / 管理 UI |

Chrome 不发布任何宿主端口——kailash 经栈内网络直连它。

## 日常启停

原生 compose 命令即可：

```bash
docker compose --env-file .env --env-file .env.secrets up -d
docker compose --env-file .env --env-file .env.secrets down
docker compose --env-file .env --env-file .env.secrets ps
docker compose --env-file .env --env-file .env.secrets logs -f <service>
```

两个值得知道的行为：

- 配置没变时重复 `up` **会**重跑已退出的 `kailash-init` 一次性容器——compose 会重建它；init 每一步都幂等，重跑秒级完成、安全，随时可以再 `up`。
- 实例清单的变更走 agent：改 `agent.yml`、重新渲染 `agent-runtime.yml`（同一条 sed）、重启 agent——它的注册是全量替换 upsert。实例换地址或轮换凭证后，走一轮 `down` / `up` 效果相同，与运维约定一致。

## 消费方接入

- API 地址是 `http://<your-host>:18080`。用 `.env.secrets` 里设的 `KAILASH_ROOT_PASSWORD` 以 `root` 登录；按人建号走 Web UI 的用户管理（或用户管理端点）——不用共享账号；slot 归属按账号判定。
- slot endpoint 按实例申报时所用的地址下发（`INFRA_HOST_ADDR`，渲染进 agent 清单）——把它配成消费方确实能拨通的地址。
- Chrome slot endpoint 默认指向栈内 agent 的内嵌 relay：`KAILASH_AGENT_PUBLIC_BASE_URL`（缺省 `http://127.0.0.1:18082`——默认端口表中的宿主端口 `18082`；逐实例的 `public_base_url` 属性可覆盖）。把它指到消费方实际能拨的 relay 地址。
- slot TTL 上限默认 1h；参考 compose 里用 `KAILASH_SLOT_MAX_TIMEOUT`（`docker-compose.yml`）显式钉成同样的 1h——要不同的上限就改这个值。

## 备份

kailash 自身的全部状态——slot 记录、用户、实例注册表——存于一个 meta 数据库（缺省 SQLite，落在栈的 `./data` 目录下）。快照 payload 是归属 agent 自己的文件：本栈 `kailash-agent` 服务的 payload 落在 `./data/agent-snapshots`（agent 容器内快照目录的 bind mount 挂载点）。停栈后整体拷贝 `./data`（内含 `./data/agent-snapshots`）即一次完整备份——漏掉快照子目录会留下「meta 数据库里有快照元数据、payload 已不在」的状态，恢复不出来。存储布局、切外部 MySQL meta 库的引擎开关与升级注意见 [Meta 与快照存储](../administration/meta-and-snapshot-stores.zh.md)，其余运维面在运维管理章。

## 镜像升级（手工——compose 不会替你自动拉）

镜像 tag 在 `.env` 里。升级是刻意的四步：

1. **改 `.env`**——在对应的 `*_IMAGE` 键上设新 tag（要可复现的拉取就顺手钉 digest）。
2. **拉镜像**——`docker pull <新镜像>`。
3. **重建**——`docker compose --env-file .env --env-file .env.secrets up -d`。
4. **验证**——`curl -fsS http://<your-host>:18080/actuator/health`，然后真走一遍 slot 的 acquire、使用、release。

`KAILASH_INIT_IMAGE` 和 `KAILASH_AGENT_IMAGE` 与 `KAILASH_APP_IMAGE` 要一起升——建号与就绪校验逻辑在 init 镜像里，agent 的注册/指令通道随控制面同批发版。`KAILASH_CDP_RELAY_IMAGE` 同批升级；relay 与控制面的 SDK 主版本不一致时会拒绝启动。

升级若涉及 meta 数据库 schema 变化，先读 [Meta 与快照存储](../administration/meta-and-snapshot-stores.zh.md) 里的 Flyway 注意再切镜像。

## 接下来

实例怎么申报（以及怎么把栈外的资源加进来）、category 冷热开关：
[实例与开关](../administration/instances-and-enablement.zh.md)。
