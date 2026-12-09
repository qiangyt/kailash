# E2E 测试栈

本页只讲如何把仓里的 `e2e/stack/` Compose 项目作为隔离的**自动化测试栈**运行，不是真实服务器部署指南；真实部署见[部署自己的实例](../getting-started/deploy-your-own.zh.md)。下面命令会刻意加载本机 `.env.local`——它从 `.env.local.example` 复制而来；示例里是团队共享弱口令，起栈前必须替换。严禁把这些命令用于共享或生产环境。

**`e2e/stack/` 只存在于内部开发仓——公开开源导出不包含该目录**（导出引擎整体排除 `e2e/` 目录；见 `export-github.py` 的守卫注释）。本页全部内容——命令、env 文件、端口——只面向在源码仓内工作的开发者。如果你 clone 的是公开仓，本页对你不适用；请改用[部署自己的实例](../getting-started/deploy-your-own.zh.md)。

真实部署不要加载 `e2e/stack/.env.local`，也不要复用测试栈里的任何凭证。请在 `e2e/stack/` 之外单独准备部署用 Compose 与 agent 配置，通过部署环境独立管理强口令和 token，例如环境注入或密钥管理服务。至少需要独立提供 `KAILASH_ROOT_PASSWORD`、`KAILASH_CLIENT_PASSWORD`、各基础设施管理员口令、`KAILASH_CDP_RELAY_AGENT_PASSWORD`、`KAILASH_PUBLIC_AGENT_PASSWORD`，以及实际使用的外部认证或隧道凭证。本页不提供真实部署流程。

测试栈位于仓的 `e2e/stack/` 目录，以单个 Docker Compose 项目运行。两个 env 文件驱动测试命令：`.env`（你从 `.env.example` 拷出来——镜像 tag、端口、非敏感默认值）和 `.env.local`（不存在时才从 `.env.local.example` 拷出——隔离测试栈的凭证，示例弱值必须替换）。

## 真实部署

请在 `e2e/stack/` 之外使用独立部署配置，强凭证独立管理、独立轮换，不通过改仓内文件完成，也不要把下面的测试栈命令指向真实服务器。下面各节只供本机或 CI 隔离测试使用。

## 测试栈形态 { #topologies }

隔离测试栈使用分离式：

- **分离式（本页）**——kailash 控制面容器 + 一个或多个独立 `kailash-agent` 数据面容器。agent 持有全部 driver 与实例凭证，经反向 WebSocket RPC 连控制面。公共、局域网、BYOC 场景的 agent 都是这个形态。
- **一体式（单 JVM）**——设 `kailash.agent.embedded=true` 并把 `kailash.agent.embedded-config` 指向一份 `agent.yml`：agent 内核直接装配进引擎所在 JVM，指令为方法直调（不走 WebSocket）。适合单机部署与本地开发；仓库自身的集成测试全跑这个形态。内嵌 agent 是系统提供的，按 PROVIDER 池注册：它的 `agent.yml` 不得申报 `site`（申报了启动即失败，报 `400 site must not be declared …`）；租户经 PROVIDER 兜底使用它的实例——内建 `default` 租户自带开启。

两种形态共用同一份 `agent.yml` schema——同结构同键，一份清单文件两种宿主。

## 启动隔离测试栈

以下命令都在 `e2e/stack/` 目录下执行，只用于隔离测试栈：

1. **建 env 文件**——先执行下面的命令，再按需调整 `.env`：镜像 tag、下面的端口表、非密标识符。端口只在撞车时才需要改。

   ```bash
   cp .env.example .env
   if [ ! -f .env.local ]; then cp .env.local.example .env.local; fi
   ```

   **起栈前必须替换 `.env.local` 里的所有弱密码与 token。** 示例值只是共享测试凭证，不是安全默认值。
2. **检查 `.env.local`**——必填键为 `KAILASH_ROOT_PASSWORD`、`KAILASH_CLIENT_PASSWORD`、`MINIO_ROOT_PASSWORD`、`MYSQL_ROOT_PASSWORD`、`RABBITMQ_DEFAULT_PASSWORD`、`REDIS_ADMIN_PASSWORD`、`HATCHET_ADMIN_PASSWORD`、`HATCHET_META_PG_PASSWORD`、`KAILASH_CDP_RELAY_AGENT_PASSWORD`、`KAILASH_PUBLIC_AGENT_PASSWORD`、`CAMELLIA_ADMIN_API_KEY`、`CAMELLIA_HELPER_PASSWORD`（两枚 Camellia 键喂给 redis-pinned/redis-ns 两个 proxy 服务——compose 用 `:?missing` 插值，缺了直接拒起）。`KAILASH_PUBLIC_AGENT_USERNAME` 在 `.env` 里自带可用缺省值（`kailash-public-agent`）；要给隔离测试栈换 agent 账号名就改 `.env` 里的这一键。缺键时 compose 直接以 `missing <KEY>` fail-fast。这些弱口令不得用于隔离测试栈之外的任何部署；真实部署独立管理自己的凭证。local 模式下 `kailash-init-accounts` 建 client 用户与两个 AGENT 账号，relay 和 agent 分别用各自凭证 login，不需要手工准备 token；本阶段 external 模式还要把 `KAILASH_CDP_RELAY_CONTROL_PLANE_TOKEN` 配成能映射为 AGENT 的专用 IAM 用户 token（它的 `sub` 列在 `KAILASH_AUTH_EXTERNAL_AGENT_USERS` 里，或 roles 含 `agent-roles` 配的码）——不要用管理员 token，也不要用机器流 token。
3. **export 拨号地址**——消费方访问栈所用的宿主地址。它必须同时被你的机器和栈内容器拨通（下一步会把它渲染进 agent 注册的 endpoint）：

   ```bash
   export INFRA_HOST_ADDR=<两边都可达的地址，如本机 LAN IP>
   ```

4. **渲染 agent 清单并起栈**——栈内数据面 agent 读的是实例清单的渲染件（`agent.yml` 是带 `${INFRA_HOST_ADDR}` 占位符的模板；`runtime/` 不进 git，先建目录再重定向——启动脚本会代建，手工路径跳过这步下面的重定向会失败）：

   ```bash
   mkdir -p runtime
   sed "s/\${INFRA_HOST_ADDR}/$INFRA_HOST_ADDR/g" agent/agent.yml \
     > runtime/agent-runtime.yml
   docker compose --env-file .env --env-file .env.local --profile mysql up -d
   ```

   （`--profile mysql` 带上两个 MySQL 实例。去掉这个旗标**并不**得到一个无 MySQL 的栈：`kailash-init` 与 `kailash-init-accounts` 对 `mysql-8`/`mysql-9` 声明了 `depends_on`，MySQL 服务仍在依赖链里；就绪门也硬性预期 `mysql=2` 个实例（`KAILASH_EXPECTED_INSTANCES`），清单条目在 `agent/agent.yml` 里。要无 MySQL 跑这个栈，需要三处联动改——compose 的 profile / `depends_on` 链、`agent.yml` 实例清单、`KAILASH_EXPECTED_INSTANCES` 计数——不是去掉一个旗标就行。建了仓 venv 的仓库开发者可以在仓根改跑 `venv/bin/python e2e/stack/up.py`——探测、渲染、起栈一步完成。）

5. **等就绪**——

   ```bash
   docker wait kailash-init
   ```

   `kailash-init-accounts` 是一次性容器，负责建本地账号（client 用户、relay AGENT、公共 agent AGENT）。`kailash-init` 是另一个一次性容器：执行条件触发的 ops 建号，并校验就绪（各 category 实例计数达到 agent 申报数、relay 健康）后退出。`docker wait` 退出码 0 = 全栈就绪；非零说明某一步失败——用 `docker logs kailash-init` 查看原因；建号失败看 `docker logs kailash-init-accounts`。

## 测试栈端口 { #ports }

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
| 16400 / 16401 | redis-pinned / redis-ns proxy 数据面（这两类 slot 的拨号口） |

Chrome 不发布任何宿主端口——kailash 经栈内网络直连它。

## 测试栈日常启停

以下命令只用于隔离测试栈：

```bash
docker compose --env-file .env --env-file .env.local up -d
docker compose --env-file .env --env-file .env.local down
docker compose --env-file .env --env-file .env.local ps
docker compose --env-file .env --env-file .env.local logs -f <service>
```

两个值得知道的行为：

- 配置没变时重复 `up` **会**重跑已退出的 `kailash-init` 一次性容器——compose 会重建它；init 每一步都幂等，重跑秒级完成、安全，随时可以再 `up`。
- 实例清单的变更走 agent：改 `agent.yml`、重新渲染 `agent-runtime.yml`（同一条 sed）、重启 agent——它的注册是全量替换 upsert。实例换地址或轮换凭证后，走一轮 `down` / `up` 效果相同，与运维约定一致。

## 接入测试消费方

- API 地址是 `http://<your-host>:18080`。用 `.env.local` 里设的 `KAILASH_ROOT_PASSWORD` 以 `root` 登录；按人建号走 Web UI 的用户管理（或用户管理端点）——不用共享账号；slot 归属按账号判定。
- slot endpoint 按实例申报时所用的地址下发（`INFRA_HOST_ADDR`，渲染进 agent 清单）——把它配成消费方确实能拨通的地址。
- Chrome slot endpoint 默认指向栈内 agent 的内嵌 relay：`KAILASH_AGENT_PUBLIC_BASE_URL`（缺省 `http://127.0.0.1:18082`——默认端口表中的宿主端口 `18082`；逐实例的 `public_base_url` 属性可覆盖）。把它指到消费方实际能拨的 relay 地址。
- slot TTL 上限默认 1h；参考 compose 里用 `KAILASH_SLOT_MAX_TIMEOUT`（`docker-compose.yml`）显式钉成同样的 1h——要不同的上限就改这个值。

## 备份测试栈

kailash 自身的全部状态——slot 记录、用户、实例注册表——存于一个 meta 数据库（缺省 SQLite，落在栈的 `./data` 目录下）。快照 payload 是归属 agent 自己的文件：本栈 `kailash-agent` 服务的 payload 落在 `./data/agent-snapshots`（agent 容器内快照目录的 bind mount 挂载点）。所以 `./data` **只覆盖 kailash 的 meta 数据库与快照 payload**——它**不是**基础设施资源本身的备份：

- 各 infra 容器（PostgreSQL、Elasticsearch、Redis、MySQL、MinIO、Hatchet 及其 meta PostgreSQL）在这个 compose 项目里都没有声明持久卷——数据在容器可写层，容器一重建（`compose down` / `up`）就没了，本来也无从备份；重建后重新灌测试数据即可。
- 两个 Camellia proxy（redis-pinned / redis-ns）的路由存储持久在 compose named volumes `camellia-pinned-data` / `camellia-ns-data` 里——`./data` 不含它们；需要保 proxy 路由就要单独备份这两个卷。

停栈后整体拷贝 `./data`（内含 `./data/agent-snapshots`）即 kailash meta 状态与快照 payload 的一次完整备份——漏掉快照子目录会留下「meta 数据库里有快照元数据、payload 已不在」的状态，恢复不出来。存储布局、切外部 MySQL meta 库的引擎开关与升级注意见 [Meta 与快照存储](meta-and-snapshot-stores.zh.md)，其余运维面在运维管理章。

## 测试栈镜像升级（手工——compose 不会替你自动拉）

镜像 tag 在 `.env` 里。升级是刻意的四步：

1. **改 `.env`**——在对应的 `*_IMAGE` 键上设新 tag（要可复现的拉取就顺手钉 digest）。
2. **拉镜像**——`docker pull <新镜像>`。
3. **重建**——`docker compose --env-file .env --env-file .env.local up -d`。
4. **验证**——`curl -fsS http://<your-host>:18080/actuator/health`，然后真走一遍 slot 的 acquire、使用、release。

`KAILASH_INIT_IMAGE` 和 `KAILASH_AGENT_IMAGE` 与 `KAILASH_APP_IMAGE` 要一起升——建号与就绪校验逻辑在 init 镜像里，agent 的注册/指令通道随控制面同批发版。`KAILASH_CDP_RELAY_IMAGE` 同批升级；relay 与控制面的 SDK 主版本不一致时会拒绝启动。

升级若涉及 meta 数据库 schema 变化，先读 [Meta 与快照存储](meta-and-snapshot-stores.zh.md) 里的 Flyway 注意再切镜像。

## 接下来

实例怎么申报（以及怎么把栈外的资源加进来）、category 冷热开关：
[实例与开关](instances-and-enablement.zh.md)。
