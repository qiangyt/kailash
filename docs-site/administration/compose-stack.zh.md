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
| `kailash` | 核心 | kailash 控制面——REST API + 内嵌管理 UI |
| `kailash-cdp-relay` | 数据面 | 独立 CDP relay，端口 18081；默认启用，并通过健康检查后才算全栈就绪 |
| `kailash-agent` | 数据面 | BYOC（bring-your-own-compute，数据面跑在你自己的机器上）数据面 agent，宿主端口 18082——挂 `byoc` profile，**默认不起**；只用于本机联调与演示 |
| `kailash-init` | 核心 | 一次性容器：建消费方用户、注册实例、就绪校验，跑完即退出 |
| `pg-1` | slot 资源 | PostgreSQL |
| `es-1` | slot 资源 | Elasticsearch |
| `redis-1` | slot 资源 | Redis |
| `minio-1` | slot 资源 | MinIO |
| `hatchet-1` | slot 资源 | Hatchet 工作流引擎 |
| `mysql-8` / `mysql-9` | slot 资源 | MySQL 8.4 / 9.x（多版本路由；挂在 `mysql` profile 后） |
| `rabbitmq-1` | slot 资源 | RabbitMQ（AMQP + 管理 UI） |
| `chrome-1` | slot 资源 | 无头 Chrome——**零宿主端口**，栈网络内直连 |
| `hatchet-meta-pg` | 内部 infra | Hatchet 自己的 meta 数据库（引擎的，不是 kailash 的） |
| `kailash-tunnel` | 隧道 | chisel server，承载 chrome slot 出口（仅控制口） |
| `kailash-tunnel-client` | 隧道 | chisel client——凭证未配置时自动跳过、不报错 |

几条值得知道的约定：

- **实例名 = 服务名。** `kailash-init` 把每个 slot 资源按它的 compose 服务名注册——`pg-1`
  容器就是 `pg-1` 实例。
- **状态库与 slot 资源不共实例。** `hatchet-meta-pg`（hatchet 的状态）是专用实例，meta 流量
  永远不会和 slot 负载互相抢资源。kailash 自己的 meta 数据库缺省是 SQLite，落在栈的 `./data`
  目录下——要切外部 MySQL 服务器见
  [Meta 与快照存储](meta-and-snapshot-stores.zh.md)。
- **健康检查是真检查，不是 TCP 连通。** kailash 服务的健康检查是 HTTP `GET /actuator/health`；
  docker-proxy 的 TCP 监听会在应用就绪前很久就报告「健康」。
- **kailash 只支持单副本，这是设计。** 不要给 `kailash` 服务扩副本。
- **CDP relay 同样是有状态单副本。** 已建立的 WebSocket 桥保存在它的内存里。
  `KAILASH_CHROME_PUBLIC_BASE_URL` 的栈内缺省是 `http://kailash-cdp-relay:18081`；
  要改成消费方实际能拨的地址（例如宿主上的 `http://127.0.0.1:18081`）。回滚到内嵌
  relay 时，把它指回 `http://kailash:18080`，停掉 `kailash-cdp-relay`，再重建 `kailash`。

## 默认端口表 { #default-port-map }

以下为 `.env.example` 自带的默认值——撞端口就改 `.env`。除注明外全部发布到宿主：

| 端口 | 用途 |
| --- | --- |
| 18080 | kailash REST API + 内嵌管理 UI |
| 18081 | 独立 CDP relay（Chrome WebSocket 流量） |
| 18082 | BYOC agent（内嵌 relay，仅 `byoc` profile） |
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

两个文件驱动每一条 compose 命令（`--env-file .env --env-file .env.secrets`）。两个文件都不随仓
提供：第一个从 `.env.example` 拷，第二个你自建。

- **`.env`**——你从 `.env.example` 拷出来：全部镜像 tag、上面的端口表、以及非敏感值
  （数据库用户名、hatchet 管理员邮箱）。改端口、改镜像都动这里。
- **`.env.secrets`**——你自建；compose 必填的机密键。缺键时 compose 在 `up` 时以
  `missing <KEY>` 直接报错：

| 键 | 含义 |
| --- | --- |
| `KAILASH_ROOT_PASSWORD` | ROOT 账号 seed 密码（缺了、或短于 12 字符，kailash 都拒绝启动——root 是单账号最高权，下限严于普通用户建号的 8） |
| `KAILASH_CDP_RELAY_AGENT_PASSWORD` | relay 的 AGENT 账号密码。local 模式由 init 自动建号，relay 用同一账号密码 login 并缓存 token，401 后自动重 login，不需要手工准备 token；本阶段 external 模式还要把 `KAILASH_CDP_RELAY_CONTROL_PLANE_TOKEN` 配成 IAM 签发的 ROOT 服务 token |
| `KAILASH_CLIENT_PASSWORD` | `kailash-init` 建的消费方用户的口令（`KAILASH_CLIENT_USER` 可覆盖缺省用户名）——slot 流量用它，`root` 留给管理面 |
| `MINIO_ROOT_USER` / `RABBITMQ_DEFAULT_USER` / `MINIO_ROOT_PASSWORD` / `MYSQL_ROOT_PASSWORD` / `RABBITMQ_DEFAULT_PASSWORD` / `REDIS_ADMIN_PASSWORD` / `HATCHET_ADMIN_PASSWORD` | infra 管理员用户名与凭证——`kailash-init` 用同一批值注册各实例的 `adminCredentials`，所以必须和 `docker-compose.yml` 里的服务配置一致 |
| `HATCHET_META_PG_PASSWORD` | Hatchet 自己的 meta 数据库口令 |
| `INFRA_HOST_ADDR` | 消费方拨号用的地址；原样注册进实例 endpoint，引擎健康探测也用同一地址，所以必须两边（你的机器和栈内容器）都可达 |

## 镜像升级（纯手工——compose 不替你自动 pull） { #image-upgrades-manual-compose-never-auto-pulls-for-you }

镜像 tag 在 `.env` 里。升级是刻意四步：

1. **改 `.env`**——在对应 `*_IMAGE` 键上写新 tag（要可复现的拉取就顺手钉 digest）。
2. **拉**——`docker pull <新镜像>`。
3. **重建**——`docker compose --env-file .env --env-file .env.secrets up -d`。
4. **验**——`curl -fsS http://<your-host>:18080/actuator/health`，然后真走一遍 slot 的
   acquire、使用、release。

`KAILASH_INIT_IMAGE` 要和 `KAILASH_APP_IMAGE` 一起升——实例注册与就绪校验逻辑装在 init
镜像里，两者同属一个发版。`KAILASH_CDP_RELAY_IMAGE` 也随同一发版升级，控制面与 relay
才能通过启动时的 SDK 主版本对账。`KAILASH_AGENT_IMAGE` 同属一个发版线——agent 必须与控制面的 SDK major 一致（否则 register 启动对账即拒）。

如果升级会动 meta 数据库 schema，换镜像前先读 [Meta 与快照存储](meta-and-snapshot-stores.zh.md)
里的 Flyway 注意事项。

## BYOC agent（profile `byoc`） { #byoc-agentprofile-byoc }

`kailash-agent` 是 BYOC 数据面执行器：资源凭证只留在本地，启动时向控制面申报实例清单，
经指令队列执行 slot 的 driver IO，并以心跳上报健康。真实 BYOC 部署中 agent 跑在**你自己的
环境**里、紧挨它管的资源——不是本栈的一部分。

本栈为 `kailash-agent` 保留了挂 `byoc` profile 的服务段，只用于本机联调与演示：

```bash
# 1. 按样例备好 agent.yml，把栈内 infra 申报为 agent 实例
cp kailash-agent/src/main/resources/agent-example.yml e2e/stack/agent/agent.yml
#    （endpoint 指向 INFRA_HOST_ADDR；该目录已 gitignore——文件里是实例 admin 凭证）

# 2. 建号：ROOT 建 role=AGENT 服务账号（一 agent 一账号；agentId = username）
curl -u root:<KAILASH_ROOT_PASSWORD> -X POST http://127.0.0.1:18080/api/users \
  -H 'Content-Type: application/json' \
  -d '{"username":"byoc-demo-agent","password":"<至少8位>","role":"AGENT"}'

# 3. 随栈拉起
docker compose --env-file .env --env-file .env.secrets --profile byoc up -d kailash-agent
```

服务段把 `./agent` 只读挂载进容器（即上面的 agent.yml），从 env 文件解析
`KAILASH_AGENT_USERNAME` / `KAILASH_AGENT_PASSWORD` 占位符（缺配 compose 插值期
fail-fast），宿主发布 `18082`（18081 归独立 relay）。agent 申报的实例在实例列表里带
`origin: AGENT` 与归属 `agentId`；对它们 acquire 时 driver IO 走指令队列，不再进控制面
进程内 driver。

## 接下来 { #whats-next }

实例怎么注册进来（以及怎么把栈外的实例加进来），外加 category 热开关：
[实例与开关](instances-and-enablement.zh.md)。
