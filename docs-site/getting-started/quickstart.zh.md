# 快速开始

本页面向第一次接触 kailash 的读者：用 Docker Compose 把 `deploy/full/` 完整参考栈拉起来，并拿到你的第一个 slot——全程约五分钟。

## 前置条件

- Docker + Docker Compose v2
- `curl`、`redis-cli`（`apt install redis-tools` / `brew install redis`）

## 1. 拿到栈资产

```bash
git clone https://github.com/qiangyt/kailash.git
cd kailash/deploy/full
```

`deploy/full/` 目录自带完整 Compose 栈：kailash 控制面、承担全部资源 category driver 工作的公共数据面 agent（PostgreSQL、Elasticsearch、Redis、Redis Pinned、Redis Namespace、MinIO、Hatchet、MySQL 8.4 + 9.x、RabbitMQ、无头 Chrome、Demo）、独立 CDP（Chrome DevTools Protocol，Chrome 的远程控制协议）relay、chrome slot 用的反向隧道 server、负责建本地账号的一次性容器 `kailash-init-accounts`，以及负责 ops 建号与就绪门的一次性容器 `kailash-init`（实例注册由 agent 完成）。

## 2. 配置

```bash
cp .env.example .env
python3 init.py
docker compose --env-file .env --env-file .env.local pull
```

`init.py` 写入 `.env.local`（生成的凭证、本机地址、必填的 `KAILASH_META_ENCRYPTION_KEY`）。密钥等已有键不覆盖；缺失键交互式询问。`KAILASH_TUNNEL_UID` / `KAILASH_TUNNEL_GID` 每次按当前宿主自动校正。`.env` 里是镜像引用、端口和非密标识——端口撞车时改它。

## 3. 起栈

```bash
python3 check.py          # preflight：必填键、本地镜像、端口空闲
python3 up.py             # 渲染 agent 清单、修属主、compose up、等 init 退出码
python3 check.py --smoke-slot
```

`kailash-init` 退出码非零时 `up.py` 直接失败。`kailash-init-accounts` 建本地账号（relay AGENT 与公共 agent AGENT；ROOT 密码来自 `.env.local`），`kailash-init` 执行条件触发的 ops 建号并校验就绪（每类实例计数达到 agent 申报数、独立 relay 健康）。`check.py --smoke-slot` 额外执行一次真实 slot 的 acquire/use/release。

## 4. 拿到第一个 slot（Redis）

所有 `/api/*` 调用都要认证——匿名请求一律 401。`.env.local` 里设的 `root` 密码畅通无阻：

```bash
curl -sS -u root:<password> -X POST http://<your-host>:48080/api/slots \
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
    "host": "<your-host>", "port": 46379, "db": 3
  },
  "urls": {
    "redis": "redis://<your-host>:46379/3",
    "redisAuth": "redis://slot-slot-V1StGXR8-Z5jdHi6B-myT:<password>@<your-host>:46379/3"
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
redis-cli -u redis://slot-slot-V1StGXR8-Z5jdHi6B-myT:<password>@<your-host>:46379/3 ping
# PONG
```

## 6. 释放 slot

```bash
curl -sS -u root:<password> -X DELETE \
  'http://<your-host>:48080/api/slots/slot-V1StGXR8-Z5jdHi6B-myT'
```

release 会把底层资源连同 slot 一起销毁。TTL 只是兜底——给进程崩溃的调用方留的回收网；用完主动 release 才是本分。

## 接下来

- [部署自己的实例](deploy-your-own.zh.md)——full / standard / embedded 三套栈的部署全流程：首次部署步骤、端口表、日常运维。
- [第一个 slot](first-slot.zh.md)——以 PostgreSQL 为例走完整个生命周期：seed 灌数、快照、从快照拿新 slot。
- [认证与归属](../concepts/auth-ownership.zh.md)——用户、角色与 slot 归属（ownership）的玩法。
