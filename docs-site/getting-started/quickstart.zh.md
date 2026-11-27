# 快速开始

本页面向第一次接触 kailash 的读者：用 Docker Compose 把整栈拉起来，并拿到你的第一个 slot——全程约五分钟。

## 前置条件

- Docker + Docker Compose v2
- `curl`、`redis-cli`（`apt install redis-tools` / `brew install redis`）

## 1. 拿到栈资产

```bash
git clone https://github.com/qiangyt/kailash.git
cd kailash/e2e/stack
```

`e2e/stack/` 目录自带整套 Compose 栈：kailash 控制面、承担全部资源 category driver 工作的数据面 agent（PostgreSQL、Elasticsearch、Redis、MinIO、Hatchet、MySQL 8.4 + 9.x、RabbitMQ、无头 Chrome）、独立 CDP（Chrome DevTools Protocol，Chrome 的远程控制协议）relay、chrome slot 用的反向隧道 server，以及负责建本地账号与就绪门的一次性容器 `kailash-init`（实例注册由 agent 完成）。

## 2. 配置

```bash
cp .env.example .env
```

`.env` 里是镜像 tag、端口和非密默认值——端口撞车时改它。栈还需要一个 `.env.secrets` 放必填口令（缺键 compose 直接 fail-fast；完整键清单见 `.env.example`）。起栈前先建好：

```bash
cat > .env.secrets <<'EOF'
KAILASH_ROOT_PASSWORD=<自定，12 位以上>
KAILASH_CLIENT_PASSWORD=<自定>
MINIO_ROOT_PASSWORD=<自定>
MYSQL_ROOT_PASSWORD=<自定>
RABBITMQ_DEFAULT_PASSWORD=<自定>
REDIS_ADMIN_PASSWORD=<自定>
HATCHET_ADMIN_PASSWORD=<自定>
HATCHET_META_PG_PASSWORD=<自定>
KAILASH_CDP_RELAY_AGENT_PASSWORD=<自定>
KAILASH_PUBLIC_AGENT_PASSWORD=<自定>
EOF
```

`KAILASH_PUBLIC_AGENT_USERNAME`（缺省 `kailash-public-agent`）标识栈内 agent 的账号——`kailash-init-accounts` 一次性容器建号、agent 拿它 login。

local 模式下 accounts 容器会自动建 relay 的 AGENT 账号，relay 用同一账号密码 login，
不需要你手工准备 token。

最后 export 消费方拨号用的地址——它必须同时被你的机器和栈内容器到达（它会进 agent 注册的 endpoint）：

```bash
export INFRA_HOST_ADDR=<两边都可达的地址，如本机 LAN IP>
```

## 3. 起栈

渲染一步把你 export 的地址烤进 agent 的实例清单（模板保持通用），然后 compose 起全栈。`runtime/` 不进 git、干净克隆下不存在，先建目录再重定向：

```bash
mkdir -p runtime
sed "s/\${INFRA_HOST_ADDR}/$INFRA_HOST_ADDR/g" agent/agent.yml \
  > runtime/agent-runtime.yml
docker compose --env-file .env --env-file .env.secrets --profile mysql up -d
docker wait kailash-init
```

（建了仓 venv 的仓库开发者可以在仓根改跑 `venv/bin/python e2e/stack/up.py`——探测地址、渲染、起栈一步完成。）

`kailash-init` 是一次性容器：建号（client 用户、relay AGENT、公共 agent AGENT）、校验就绪（实例计数达到 agent 申报数、relay 健康），然后退出。**退出码 0 表示全栈就绪。** 若 `docker wait` 打印非零值，用 `docker logs kailash-init` 看是哪一步出了问题。

## 4. 拿到第一个 slot（Redis）

所有 `/api/*` 调用都要认证——匿名请求一律 401。`.env.secrets` 里设的 `root` 密码畅通无阻：

```bash
curl -sS -u root:<password> -X POST http://<your-host>:18080/api/slots \
  -H 'Content-Type: application/json' \
  -d '{"spec":{"category":"redis","callerApp":"quickstart","callerRun":"first-try","timeoutSeconds":300}}'
```

响应 `200`（字段值有省略）：

```json
{
  "slotId": "slot-V1StGXR8-Z5jdHi6B-myT",
  "category": "redis",
  "resourceName": "3",
  "connection": {
    "category": "redis", "scheme": "redis",
    "host": "<your-host>", "port": 16379, "db": 3
  },
  "urls": {
    "redis": "redis://<your-host>:16379/3",
    "redisAuth": "redis://slot-slot-V1StGXR8-Z5jdHi6B-myT:<password>@<your-host>:16379/3"
  },
  "credentials": { "username": "slot-slot-V1StGXR8-Z5jdHi6B-myT", "password": "..." },
  "status": "ALLOCATED",
  "expiresAt": "2027-01-01T12:05:00Z"
}
```

- `connection` 携带 Redis 的 host/port 和本 slot 的库序号；`urls.redis` 是现成的连接串，`credentials` 是 slot 专属的 ACL（访问控制列表）用户。
- `expiresAt` 是死期：acquire 受理时刻 + `timeoutSeconds`。到期后 slot 被自动回收。
- `timeoutSeconds` **必填**——不传直接 400。上限是服务端 `kailash.slot.max-timeout`（默认 1h）。

## 5. 用一下

把 acquire 响应里的 `urls.redisAuth` 连接串（已含凭证）喂给 `redis-cli`：

```bash
redis-cli -u redis://slot-slot-V1StGXR8-Z5jdHi6B-myT:<password>@<your-host>:16379/3 ping
# PONG
```

## 6. 释放 slot

```bash
curl -sS -u root:<password> -X DELETE \
  'http://<your-host>:18080/api/slots/slot-V1StGXR8-Z5jdHi6B-myT'
```

release 会把底层资源连同 slot 一起销毁。TTL 只是兜底——给进程崩溃的调用方留的回收网；用完主动 release 才是本分。

## 接下来

- [部署自己的实例](deploy-your-own.zh.md)——部署全流程：首次部署步骤、端口表、日常启停。
- [第一个 slot](first-slot.zh.md)——以 PostgreSQL 为例走完整个生命周期：seed 灌数、快照、从快照拿新 slot。
- [认证与归属](../concepts/auth-ownership.zh.md)——用户、角色与 slot 归属（ownership）的玩法。
