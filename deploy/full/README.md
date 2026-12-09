# kailash full 参考栈

完整 11 类资源 + kailash 控制面 + 公共数据面 agent。生产 4xxxx 端口段，Compose 项目名
`kailash-full`（不复用 `kailash-prod`，避免本地验收接管生产栈）。

## 服务清单

- 控制面：`kailash`、`kailash-cdp-relay`、`kailash-agent`、`kailash-init-accounts`、`kailash-init`
- 资源：`pg-1`、`es-1`、`redis-1`（category=redis）、`redis-b`+`proxy-a`（redis-pinned）、
  `redis-c`+`proxy-b`（redis-ns）、`minio-1`、`hatchet-meta-pg`、`hatchet-1`、
  `mysql-meta`（控制面元库）、`mysql-8`、`mysql-9`、`rabbitmq-1`、`chrome-1`
- 运维：`kailash-tunnel`（chisel server）、`hatchet-log-rotate`

不带团队伴生服务（litellm / gotenberg / otel-lgtm）与 Jenkins——它们不属于 kailash 产品。

## agent 实例（configs/agent.yml，12 个）

pg-1、es-1、redis-1、redis-b、redis-c、minio-1、hatchet-1、mysql-8、mysql-9、rabbitmq-1、
demo-1（demo 实例模式，agent 容器内 driver 内存态）、chrome-1（栈内直连 `chrome-1:9222`）。

`redis-b`/`redis-c` 保留 `acl_persist: "true"`（driver 每次 ACL 写后 `ACL SAVE`），路由数据
落 `./data/camellia-pinned` / `./data/camellia-ns`，down/up 后仍在；两个目录已纳入备份清单。

## 端口（宿主发布，4xxxx）

| 键 | 端口 | 服务 |
| --- | --- | --- |
| `KAILASH_API_PORT` | 48080 | kailash API |
| `KAILASH_CDP_RELAY_PORT` | 48081 | 独立 cdp-relay |
| `KAILASH_AGENT_RELAY_PORT` | 48082 | agent 内嵌 cdp-relay |
| `PG_PORT` | 45432 | pg-1 |
| `ES_PORT` | 49200 | es-1 |
| `REDIS_1_PORT` | 46379 | redis-1 |
| `REDIS_PINNED_PROXY_PORT` | 46400 | proxy-a（redis-pinned 数据面） |
| `REDIS_NS_PROXY_PORT` | 46401 | proxy-b（redis-ns 数据面） |
| `MINIO_API_PORT` / `MINIO_CONSOLE_PORT` | 49000 / 49001 | minio-1 |
| `HATCHET_META_PG_PORT` | 45433 | hatchet meta PG |
| `HATCHET_GRPC_PORT` / `HATCHET_REST_PORT` | 47077 / 48888 | hatchet-1 |
| `MYSQL_8_PORT` / `MYSQL_9_PORT` | 43306 / 43307 | mysql-8 / mysql-9 |
| `RABBITMQ_AMQP_PORT` / `RABBITMQ_MANAGEMENT_PORT` | 45672 / 49672 | rabbitmq-1 |
| `KAILASH_TUNNEL_PORT` | 49100 | chisel server 控制口 |

`redis-b`/`redis-c` 后端与 `mysql-meta` 不发布宿主端口（仅栈内访问）。

## 快速开始

```bash
cd deploy/full
cp .env.example .env
python3 init.py
docker compose --env-file .env --env-file .env.local pull
python3 check.py
python3 up.py
python3 check.py --smoke-slot
```

`init.py` 会生成 `.env.local`（随机凭证、`KAILASH_PUBLIC_HOST`、`KAILASH_META_ENCRYPTION_KEY`
Base64 32B），预建 `data/`、`logs/` 和 `configs/users.json`；密钥等已有键不覆盖，
`KAILASH_TUNNEL_UID` / `KAILASH_TUNNEL_GID` 每次按当前宿主自动校正。
`KAILASH_META_ENCRYPTION_KEY` 一次生成永久不变（换/丢 = 已加密数据解不开）。

## 运维

```bash
python3 user.py create alice '<password>'   # 同步 configs/users.json 并重启 kailash-tunnel
python3 backup.py state                     # 配置/状态文件（全停式）
python3 backup.py infra                     # 资源数据 + agent 快照（全停式）
python3 restore.py infra <archive>          # 恢复后重跑 check.py 验证
python3 update-deps.py                      # 巡检 .env 全部镜像钉点
# kailash 业务镜像七钉点必须整组同 tag 升级（lockstep 校验拦单镜像升到新 tag；同 tag 项 = 只刷 digest）：
python3 update-deps.py --apply app=0.10.1 init=0.10.1 agent=0.10.1 cdp-relay=0.10.1 chrome=0.10.1 chisel=0.10.1 camellia=0.10.1 --yes
python3 down.py                             # 数据保留
```

## 替换现有部署仓

将来手动替换 `/data1/kailash`：把本目录内容（`docker-compose.yml`、入口、`configs/`、
`stack.json`）拷到部署仓根，把 `deploy/ops/` 拷成部署仓根 `ops/`，再放部署机自己的
`.env`/`.env.local`。入口优先使用同目录 `ops/`，无需改任何路径。替换前不要在本机用
本项目名以外的身份起栈；本栈默认项目名就是 `kailash-full`，不会接管生产的 `kailash-prod`。
