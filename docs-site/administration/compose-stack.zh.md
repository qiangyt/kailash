---
tags: [administration]
---

# Compose 栈参考

本页是运维视角的参考 Compose 栈解剖：每个服务是什么、为什么存在，完整的默认端口表，两个 env
文件如何分层承载配置，以及纯手工的镜像升级流程。首次部署流程见[部署自己的实例](../getting-started/deploy-your-own.zh.md)——本页往深写，不重复。

## 服务清单 { #service-inventory }

一个 Compose 项目，五组服务：

| 服务 | 组 | 职责 |
| --- | --- | --- |
| `kailash` | 核心 | kailash 控制面——REST API + 内嵌管理 UI；零 driver（一切 driver IO 派发给 agent） |
| `kailash-agent` | 数据面 | 栈内公共数据面 agent——读渲染后的实例清单（`agent-runtime.yml`），一条反向 JSON-RPC WebSocket 连控制面，注册实例、执行一切 driver 操作，并内嵌 CDP relay（宿主口 18082） |
| `kailash-cdp-relay` | 数据面 | 独立 CDP relay，端口 18081；默认启用，并通过健康检查后才算全栈就绪——已建 WebSocket 桥不随控制面重启断开 |
| `kailash-init-accounts` | 核心 | 一次性容器：账号建号（消费方用户、relay AGENT、公共 agent AGENT）后即退出——赶在 relay/agent 首次 login 之前 |
| `kailash-init` | 核心 | 一次性容器：ops 建号（条件触发）、就绪校验，跑完即退出 |
| `pg-1` | slot 资源 | PostgreSQL |
| `es-1` | slot 资源 | Elasticsearch |
| `redis-1` | slot 资源 | Redis |
| `minio-1` | slot 资源 | MinIO |
| `hatchet-1` | slot 资源 | Hatchet 工作流引擎 |
| `mysql-8` / `mysql-9` | slot 资源 | MySQL 8.4 / 9.x（多版本路由；挂在 `mysql` profile 后） |
| `rabbitmq-1` | slot 资源 | RabbitMQ（AMQP + 管理 UI） |
| `chrome-1` | slot 资源 | 无头 Chrome——**零宿主端口**，栈网络内直连 |
| `demo-1` | （申报项） | demo category 的放置锚——在 `agent.yml` 里申报（无容器；demo 资源是内存态） |
| `hatchet-meta-pg` | 内部 infra | Hatchet 自己的 meta 数据库（引擎的，不是 kailash 的） |
| `kailash-tunnel` | 隧道 | chisel server，承载 chrome slot 出口（仅控制口） |
| `kailash-tunnel-client` | 隧道 | chisel client——凭证未配置时自动跳过、不报错 |

几条值得知道的约定：

- **实例名 = 服务名。** agent 的 `agent.yml` 把每个 slot 资源按它的 compose 服务名申报——
  `pg-1` 容器就是 `pg-1` 实例。
- **agent 的实例清单是「模板 + 渲染」两步。** `agent.yml` 是进 git 的静态模板；endpoint 里
  有 `${INFRA_HOST_ADDR}` 占位符，由启动脚本（`up.py`）用探测到的宿主地址替换后写
  `runtime/agent-runtime.yml`——agent 容器挂载的是渲染件。手工等价（`runtime/` 不进 git，
  干净克隆下不存在，先建目录）：
  `mkdir -p runtime && sed "s/\${INFRA_HOST_ADDR}/$INFRA_HOST_ADDR/g" agent/agent.yml > runtime/agent-runtime.yml`。
  chrome 是例外：保持栈内服务名（`http://chrome-1:9222`），不参与渲染。
- **状态库与 slot 资源不共实例。** `hatchet-meta-pg`（hatchet 的状态）是专用实例，meta 流量
  永远不会和 slot 负载互相抢资源。kailash 自己的 meta 数据库缺省是 SQLite，落在栈的 `./data`
  目录下——要切外部 MySQL 服务器见
  [Meta 与快照存储](meta-and-snapshot-stores.zh.md)。agent 的快照 payload 落在
  `./data/agent-snapshots`——`kailash-agent` 服务把它 bind mount 到 agent 容器内的
  `agent.snapshot.dir`（`/data/agent-snapshots`），目录由启动脚本在 `up` 前预创建并对齐
  属主；备份时要和 `./data` 一并带走（丢了它，meta 数据库里只剩快照元数据、没有 payload，
  不可恢复）。
- **健康检查是真检查，不是 TCP 连通。** kailash 服务的健康检查是 HTTP `GET /actuator/health`；
  docker-proxy 的 TCP 监听会在应用就绪前很久就报告「健康」。
- **kailash 只支持单副本，这是设计。** 不要给 `kailash` 服务扩副本。agent 同理（它的
  WebSocket 身份与快照存储都是进程私有）。
- **CDP relay 同样是有状态单副本。** 已建立的 WebSocket 桥保存在它的内存里。chrome slot 的
  endpoint 缺省指 **agent 内嵌 relay**（`KAILASH_AGENT_PUBLIC_BASE_URL`，本栈宿主口
  `18082`）；独立 relay 的 `18081` 是「桥不随控制面重启断」的部署选项。要让 chrome slot 改指
  独立 relay，可设 chrome 实例的 `public_base_url` 属性（逐实例覆盖）或 agent 级基址。

## 默认端口表 { #default-port-map }

以下为 `.env.example` 自带的默认值——撞端口就改 `.env`。除注明外全部发布到宿主：

| 端口 | 用途 |
| --- | --- |
| 18080 | kailash REST API + 内嵌管理 UI |
| 18081 | 独立 CDP relay（Chrome WebSocket 流量） |
| 18082 | 栈内 agent 的内嵌 CDP relay（chrome slot endpoint 的缺省基址） |
| 19100 | 反向隧道（chisel）控制口——只绑回环 |
| 15432 | PostgreSQL |
| 15433 | Hatchet 自己的 meta PostgreSQL |
| 16379 | Redis |
| 19200 | Elasticsearch |
| 19000 / 19001 | MinIO API / 控制台 |
| 17077 / 18888 | Hatchet gRPC / REST |
| 13306 / 13307 | MySQL 8.4 / 9.x |
| 15672 / 19672 | RabbitMQ AMQP / 管理 UI |

`chrome-1` **不发布**任何宿主端口——只在栈网络内可达。隧道 client 同样不发布端口：它往
server 的回环控制口拨出，SOCKS 口由 client 反向注册在栈网络内。

## env 键分层 { #env-key-layering }

两个文件驱动每一条 compose 命令（`--env-file .env --env-file .env.local`）。`.env` 从 `.env.example` 拷出来；`.env.local` 是进 git 的团队共享弱口令文件，仅限隔离测试栈。真实部署独立管理强凭证，不通过 `e2e/stack/` 目录管理机密。

- **`.env`**——你从 `.env.example` 拷出来：全部镜像 tag、上面的端口表、以及非敏感值
  （数据库用户名、hatchet 管理员邮箱）。改端口、改镜像都动这里。
- **`.env.local`**——进 git 的隔离测试栈共享弱口令。缺键时 compose 在 `up` 时以
  `missing <KEY>` 直接报错：

| 键 | 含义 |
| --- | --- |
| `KAILASH_ROOT_PASSWORD` | ROOT 账号 seed 密码（缺了、或短于 12 字符，kailash 都拒绝启动——root 是单账号最高权，下限严于普通用户建号的 8） |
| `KAILASH_META_ENCRYPTION_KEY` | meta 数据库加密必填密钥，Base64 编码后必须恰好 32 字节；无默认值，app 与 Flyway 必须同值。仓内 e2e 固定值仅限测试 |
| `KAILASH_CDP_RELAY_AGENT_PASSWORD` | relay 的 AGENT 账号密码。local 模式由 `kailash-init-accounts` 自动建号，relay 用同一账号密码 login 并缓存 token，401 后自动重 login，不需要手工准备 token；本阶段 external 模式还要把 `KAILASH_CDP_RELAY_CONTROL_PLANE_TOKEN` 配成能映射为 AGENT 的专用 IAM 用户 token（`sub` 列在 `KAILASH_AUTH_EXTERNAL_AGENT_USERS` 里，或 roles 含 `agent-roles` 配的码）——不要用管理员 token，也不要用机器流 token |
| `KAILASH_PUBLIC_AGENT_USERNAME` / `KAILASH_PUBLIC_AGENT_PASSWORD` | 栈内 agent 的 AGENT 账号——`kailash-init-accounts` 幂等建号，agent 用同一凭证 login（`agentId` = username） |
| `KAILASH_CLIENT_PASSWORD` | `kailash-init-accounts` 建的消费方用户的口令（`KAILASH_CLIENT_USER` 可覆盖缺省用户名）——slot 流量用它，`root` 留给管理面 |
| `MINIO_ROOT_USER` / `RABBITMQ_DEFAULT_USER` / `MINIO_ROOT_PASSWORD` / `MYSQL_ROOT_PASSWORD` / `RABBITMQ_DEFAULT_PASSWORD` / `REDIS_ADMIN_PASSWORD` / `HATCHET_ADMIN_PASSWORD` | infra 管理员用户名与凭证——agent 用同一批值解析 `agent-runtime.yml` 里的占位符，所以必须和 `docker-compose.yml` 里的服务配置一致 |
| `HATCHET_META_PG_PASSWORD` | Hatchet 自己的 meta 数据库口令 |

`INFRA_HOST_ADDR` 是消费方拨号用的地址。启动脚本探测（或尊重你 export 的值）后渲染进
`runtime/agent-runtime.yml`，从而原样落在 agent 注册的 endpoint 里——它必须两边（你的机器
和栈内容器）可达。除渲染外它仍直接参与四处 compose 插值：`hatchet-1` 服务段的
`SERVER_URL` / `SERVER_AUTH_COOKIE_DOMAIN` / `SERVER_GRPC_BROADCAST_ADDRESS`，以及
`kailash-agent` 服务段的 `HATCHET_META_PG_JDBC_URL`——该变量必须 export（或透传），
`up` 才能成功。

## meta 加密密钥与 V027

真实部署必须自己生成并注入密钥；`e2e/stack/.env` 里进 git 的值是公开测试值，禁用于生产：

```bash
openssl rand -base64 32
```

解码后必须恰好 32 字节。把密钥存进部署秘密管理渠道，并将同一个
`KAILASH_META_ENCRYPTION_KEY` 注入 kailash app 容器。kailash 使用 AES-256-GCM
加密 slot 凭证、slot spec、operation payload/result 与凭证组密码；用户名不加密。
没有默认值，也没有读取明文的回退：缺键、密钥非法、密文损坏或版本未知都会拒绝启动或让操作失败。

已有部署按以下顺序升级：

1. 停止所有写入方，备份 meta 数据库（以及 agent 快照 payload）。
2. 启动新镜像前，先把密钥注入新 app 容器的环境变量。
3. 启动新镜像；Flyway 在 app 对外服务前执行 **V027**。V027 每 500 行一批加密旧明文；
   缺密钥、密文认证失败或仍有明文残留都会让迁移失败。
4. 确认 app 健康，并实际走一遍 acquire、使用、release 后再恢复写入。

不要只改环境变量做“轮换”：已有 `v1` 数据用旧密钥加密，换键后无法解密。轮换必须停写，
用旧密钥解密、新密钥重新加密，并先验证备份与恢复流程。

## 镜像升级（纯手工——compose 不替你自动 pull） { #image-upgrades-manual-compose-never-auto-pulls-for-you }

镜像 tag 在 `.env` 里。升级是刻意四步：

1. **改 `.env`**——在对应 `*_IMAGE` 键上写新 tag（要可复现的拉取就顺手钉 digest）。
2. **拉**——`docker pull <新镜像>`。
3. **重建**——`docker compose --env-file .env --env-file .env.local up -d`。
4. **验**——`curl -fsS http://<your-host>:18080/actuator/health`，然后真走一遍 slot 的
   acquire、使用、release。

`KAILASH_INIT_IMAGE` 和 `KAILASH_AGENT_IMAGE` 要和 `KAILASH_APP_IMAGE` 一起升——建号与
就绪校验逻辑装在 init 镜像里，agent 的注册/指令通道随控制面同批发版。
`KAILASH_CDP_RELAY_IMAGE` 也随同一发版升级，控制面与 relay
才能通过启动时的 SDK 主版本对账。agent 通道没有运行期版本握手：升级时
先停 agent、升完控制面再起新 agent——版本一致是纯运维纪律。
升级若动 meta 数据库 schema，启动时自动跑 Flyway 迁移；换镜像前先读
[Meta 与快照存储](meta-and-snapshot-stores.zh.md)里的 Flyway 注意事项。

## kailash-agent 服务（公共数据面 agent） { #byoc-agentprofile-byoc }

栈里的 `kailash-agent` 服务是**默认**数据面执行器：控制面受理的一切 slot 操作都由这个进程
（或你跑在别处的 agent）执行。它

- 把基础设施 admin 凭证**留在本地**（从 env 解析进 `agent-runtime.yml`；不发给控制面）；
- 保持**一条主动外连**的反向 JSON-RPC WebSocket 到控制面（控制面在这条连接上派发 slot
  的 driver IO 指令、agent 沿同一条连接回结果——无队列、无轮询）；
- 连接时申报实例清单（全量替换 register），心跳 notify 上报逐实例健康；
- 把快照 payload 存在自己的 `agent.snapshot.dir` 下。

在本栈里 agent 与它管的资源同机——这也正是局域网或 BYOC 部署的同款形态，只不过那种场景下
agent 进程（连同凭证与快照）在**你那一侧**，指向同一个公共控制面。给栈外资源写
`agent.yml` 见[实例与开关](instances-and-enablement.zh.md)；通道的线上契约见
[API 参考](../api-reference.zh.md#data-plane-internal-endpoints)。

## 接下来 { #whats-next }

实例怎么申报进来（以及怎么把栈外的实例加进来），外加 category 热开关：
[实例与开关](instances-and-enablement.zh.md)。
