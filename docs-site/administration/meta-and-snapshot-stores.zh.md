---
tags: [administration]
---

# Meta 与快照存储

本页讲 kailash 把自己的状态存在哪里——meta 数据库与快照 payload 存储——以及围绕它们的运维
操作：切换 meta store 引擎、备份与恢复、以及跨越 schema 变更升级时的 Flyway 注意事项。

## meta 数据库存什么 { #what-the-meta-database-holds }

所有必须活过重启的东西都存在一个小数据库里：slot 与快照记录、用户、实例注册表、category
启用覆盖、凭证组、审计轨迹。因为全部持久化，重启什么都不丢——重启前 acquire 的 slot 照常
能 release，过期 slot 照常按计划被回收。

## meta store：默认 SQLite，配置切 MySQL { #meta-store-sqlite-by-default-mysql-by-configuration }

`kailash.meta.store` 选引擎；两种方式下 schema 都由 Flyway 在启动时管理（JPA 只跑
validate 模式）。

- **`sqlite`（默认）**——容器内单个嵌入式文件 `/data/kailash.db`
  （`KAILASH_META_DB_PATH` 可覆盖路径）。embedded 演示栈（`deploy/embedded/`）把
  `./data/kailash` bind mount 到 `/data`，文件落在宿主机 `./data/kailash/kailash.db`，
  容器重建不丢。零配置——开箱即用的选择。
- **`mysql`**——在 compose 服务 environment 设 `KAILASH_META_STORE: mysql` 加
  `SPRING_DATASOURCE_URL` / `SPRING_DATASOURCE_USERNAME` /
  `SPRING_DATASOURCE_PASSWORD` 三键，把 kailash 指向专用 MySQL 实例。full 与 standard
  已经这样配好：它们的 `mysql-meta` 服务是 kailash 元数据库，不是 slot 资源。
  kailash 的状态库要跑在它自己的实例上——meta 流量永远不会和 slot 负载互相抢资源。
  多台机器并发 acquire 时就该切这个：SQLite 的单写者调优只为一次一个写者设计。

## 快照 payload：文件存储 { #snapshot-payloads-the-file-store }

快照 payload **不在** meta 数据库里，也不再落控制面。它们是文件——每个快照一个
`<snapshot-ref>.snap`，落在**归属 agent** 的 `agent.snapshot.dir` 下（agent 自己的配置；
控制面只留元数据行，并按 ref 清单对账各 agent 的 payload 目录），单文件上限
`agent.snapshot.max-bytes`（缺省 **512 MB**，在写文件的一侧——agent——强制）。数据面 category 的
payload 都按此存，所以只要 agent 的目录持久，快照就活过重启——需要活过容器重建的部署就
给它 bind mount。三套部署栈都把 `./data/agent-snapshots` 挂到容器内 `/data/agent-snapshots`：
full/standard 挂在 `kailash-agent` 服务，embedded 挂在内嵌 agent 宿主（也就是 app 容器）；
两个例外：`demo` 的快照在 driver 内存里、活不过重启，`chrome` 根本没有快照语义。

模板快照（`autoDeleteOnRelease: false`）是没有 TTL 的长期对象，超时回收永不触碰，只能由属主（或 ROOT）显式 `DELETE /api/snapshots/{id}` 回收。默认基线快照（`autoDeleteOnRelease: true`）则随源 slot 释放级联删除——显式 release 与 TTL sweeper 回收都一样。生命周期、模板配额和 seed→快照工作流见[Seed 与快照](../guides/seeds-and-snapshots.zh.md)。

## 备份与恢复：全停式 { #backup-and-restore-full-stop }

kailash 自身的状态与受管资源的数据落在栈的 `./data` 目录下（meta 数据库文件、每个
infra 服务的数据树），快照 payload 则在 agent 的快照目录（你挂载在哪就在哪）。三套栈都把
快照放在 `./data/agent-snapshots`，本来就在 `./data` 里面，拷一份全带上。embedded 的 SQLite
在 `./data/kailash`；full/standard 的元数据在 `./data/mysql-meta`。栈自带的全停式备份/恢复
命令按各自 `stack.json` 的目录清单读取（不靠目录名猜栈型）：

```bash
python3 backup.py state    # 配置、用户与 kailash 状态文件
python3 backup.py infra    # 资源数据、元数据库与 agent 快照
python3 restore.py state backups/state/...tar.gz
python3 restore.py infra backups/infra/...tar.gz
python3 check.py --smoke-slot
```

手工等价流程仍是：停栈、把数据拷到安全处、起回——但光拷 `./data` **不是**完整状态。一份
完整的手工备份需要三样：

1. `./data`——meta 存储、各资源数据树与 `./data/agent-snapshots`；
2. `.env.local`——部署凭证，**内含 `KAILASH_META_ENCRYPTION_KEY`**：meta 行用它加密，
   换了 key 恢复出来的 meta 库解不开；
3. `configs/` 下 init 渲染出的隧道用户文件——首次部署时由 `init.py` 从 `.example` 模板
   播种（栈自带 `backup.py` 的 state 归档也含它）。

```bash
docker compose --env-file .env --env-file .env.local down
cp -a data /path/to/backup-$(date +%Y%m%d-%H%M%S)
cp -a .env.local /path/to/backup-$(date +%Y%m%d-%H%M%S)/
cp -a configs /path/to/backup-$(date +%Y%m%d-%H%M%S)/configs
docker compose --env-file .env --env-file .env.local up -d
```

`backup.py state` 与 `backup.py infra` 产出两个独立归档。每条命令各自停栈拷贝，但两个归档
取自不同时刻——它们**不是**彼此一致的同时点快照。要拿到一致的成对备份，在同一停机窗口里
连着跑两条（或在停栈时按上面三样自己做单份拷贝）。要为此计划停机；没有在线备份这条路。

恢复后验证：`curl -fsS http://<your-host>:48080/actuator/health`，然后真走一遍 slot 的
acquire、使用、release。

## 升级注意：永远不要手改 meta schema { #upgrade-caution-never-hand-edit-the-meta-schema }

Flyway 守的是**迁移历史**：启动时按镜像内的迁移脚本重算 checksum，与
`flyway_schema_history` 里记录的比对——不一致即拒启动。这个检查看不到的是表上的带外 DDL：
手工 `ALTER`（比如情急下放宽某列）在迁移历史里不留痕，kailash 大概率照样启动——漂移会在
之后才暴露：某个正式迁移假设了你改过的列的原始形态、或 schema 与实体校验的期望不再一致
时炸给你看。手改 meta schema 是今天跛行、明天卡死。meta 数据可丢弃时（通常都可丢——slot
本就短命）干净的恢复路径是把 meta 存储整个重建，按栈：

```bash
docker compose --env-file .env --env-file .env.local down

# embedded（SQLite）：删 meta 文件
rm -f data/kailash/kailash.db

# full / standard（MySQL）：删专用 meta 实例的数据目录
rm -rf data/mysql-meta

docker compose --env-file .env --env-file .env.local up -d
# Flyway 从零重建 schema；agent 重连后重新注册实例
```

两种重建都不影响 agent 的快照 payload。引擎内部数据库不受影响——hatchet 的 meta
PostgreSQL 有自己的数据目录和自己的生命周期。经验法则：meta schema 只能随版本向前修，
绝不动手改；已经卡住了，就重建。

## 接下来 { #whats-next }

切换「谁能登录」本身——内建账号体系 vs 外部 IAM：[外部认证（IAM）](external-auth.zh.md)。
