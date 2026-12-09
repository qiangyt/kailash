# kailash standard 精简参考栈

面向只需要常用资源类别的部署：**PostgreSQL、Elasticsearch、redis-pinned、MinIO、MySQL 8、
RabbitMQ、Chrome**。Compose 项目名 `kailash-standard`，宿主端口 **12xxx** 段，与 full
（4xxxx）和 e2e 测试栈（2xxxx）错开。

## 服务清单

- 控制面：`kailash`、`kailash-cdp-relay`、`kailash-agent`、`kailash-init-accounts`、`kailash-init`
- 资源：`pg-1`、`es-1`、`redis-b` + `proxy-a`（redis-pinned）、`minio-1`、`mysql-meta`
  （控制面元数据库，不是 slot 资源）、`mysql-8`、`rabbitmq-1`、`chrome-1`
- 运维：`kailash-tunnel`（chisel server）

**明确排除**：Hatchet、直接 Redis（category=redis）、redis-ns、MySQL 9、Demo，以及团队伴生
服务（litellm / gotenberg / otel-lgtm）。需要这些类别请用 `deploy/full/`。

## agent 实例（configs/agent.yml，7 个）

pg-1、es-1、redis-b、minio-1、mysql-8（version 8.4）、rabbitmq-1、chrome-1。

`redis-b` 保留 `acl_persist: "true"` 与 `./data/camellia-pinned` 路由目录（已纳入备份清单）；
`mysql-meta` 是控制面元库，不注册实例池。

## 端口（宿主发布，12xxx）

| 键 | 端口 | 服务 |
| --- | --- | --- |
| `KAILASH_API_PORT` | 12080 | kailash API |
| `KAILASH_CDP_RELAY_PORT` | 12081 | 独立 cdp-relay |
| `KAILASH_AGENT_RELAY_PORT` | 12082 | agent 内嵌 cdp-relay |
| `KAILASH_TUNNEL_PORT` | 12100 | chisel server 控制口 |
| `PG_PORT` | 12432 | pg-1 |
| `ES_PORT` | 12200 | es-1 |
| `REDIS_PINNED_PROXY_PORT` | 12379 | proxy-a（redis-pinned 数据面） |
| `MINIO_API_PORT` / `MINIO_CONSOLE_PORT` | 12000 / 12001 | minio-1 |
| `MYSQL_8_PORT` | 12306 | mysql-8 |
| `RABBITMQ_AMQP_PORT` / `RABBITMQ_MANAGEMENT_PORT` | 12672 / 12673 | rabbitmq-1 |

`redis-b` 后端与 `mysql-meta` 不发布宿主端口（仅栈内访问）。

## 快速开始

```bash
cd deploy/standard
cp .env.example .env
python3 init.py
docker compose --env-file .env --env-file .env.local pull
python3 check.py
python3 up.py
python3 check.py --smoke-slot
```

## 运维

```bash
python3 user.py create alice '<password>'   # 同步 chisel 用户并重启 kailash-tunnel
python3 backup.py state                     # 配置/状态文件（全停式）
python3 backup.py infra                     # 资源数据 + agent 快照（全停式）
python3 restore.py infra <archive>
python3 update-deps.py
python3 down.py
```

`check.py --smoke-slot` 默认冒烟 `redis-pinned`（`stack.json` 的 `default_smoke_category`）；
也可以手动调用 API 验证 pg / chrome 等类别。init 的 ops 建号脚本只含
`pg.sql` / `es.sh` / `redis.txt` / `minio.sh` / `mysql.sql` 五份（与七类实例一一对应）。
