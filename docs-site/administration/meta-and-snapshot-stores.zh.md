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
  （`KAILASH_META_DB_PATH` 可覆盖路径）。参考栈把 `./data` bind mount 到
  `/data`，文件随数据树其余部分一起落在宿主机。零配置——开箱即用的选择。
- **`mysql`**——编辑 compose 服务 environment 把 kailash 指向外部 MySQL 服务器：
  `KAILASH_META_STORE: mysql` 加 `SPRING_DATASOURCE_URL` /
  `SPRING_DATASOURCE_USERNAME` / `SPRING_DATASOURCE_PASSWORD` 三键（参考 compose 里以
  注释行随附）。kailash 的状态库要跑在它自己的实例上——meta 流量永远不会和 slot
  负载互相抢资源。多台机器并发 acquire 时就该切这个：
  SQLite 的单写者调优只为一次一个写者设计。

## 快照 payload：文件存储 { #snapshot-payloads-the-file-store }

快照 payload **不在** meta 数据库里。它们是文件——每个快照一个 `<snapshot-ref>.snap`，落在
`kailash.snapshot.dir`（缺省 `/data/snapshots`，同一个 `./data` bind mount 覆盖）下，单文件
上限 `kailash.snapshot.max-bytes`（缺省 **512 MB**）。数据面 category 的 payload 都按此存，
所以快照活过重启；两个例外：`demo` 的快照在 driver 内存里、活不过重启，`chrome` 根本没有
快照语义。

快照是用户拥有的长期对象：无 TTL，超时回收永不触碰——唯一回收路径是显式
`DELETE /api/snapshots/{id}`。生命周期、配额和 seed→快照工作流见
[Seed 与快照](../guides/seeds-and-snapshots.zh.md)。

## 备份与恢复：全停式 { #backup-and-restore-full-stop }

kailash 自身的状态与受管资源的数据全都落在栈的 `./data` 目录下（meta 数据库文件、快照
payload、每个 infra 服务的数据树）。所以完整备份就是：停栈、把 `./data` 拷到安全处、起回。
恢复是反过程——停栈、用备份替换 `./data`、起栈。要为此计划停机；没有在线备份这条路。

```bash
docker compose --env-file .env --env-file .env.secrets down
cp -a data /path/to/backup-$(date +%Y%m%d-%H%M%S)
docker compose --env-file .env --env-file .env.secrets up -d
```

恢复后验证：`curl -fsS http://<your-host>:18080/actuator/health`，然后真走一遍 slot 的
acquire、使用、release。

## 升级注意：永远不要手改 meta schema { #upgrade-caution-never-hand-edit-the-meta-schema }

Flyway 每次启动都校验 schema。如果你曾为熬过事故手 `ALTER` 过 meta 表（比如情急下放宽
某列），`flyway_schema_history` 里记录的 checksum 就和下一个镜像的迁移对不上——kailash 会
以 checksum mismatch **拒绝启动**。meta 数据可丢弃时（通常都可丢——slot 本就短命）干净的
恢复路径：

```bash
docker compose --env-file .env --env-file .env.secrets down
rm -f data/kailash.db          # meta store；快照 payload 不受影响
docker compose --env-file .env --env-file .env.secrets up -d
# Flyway 重建 schema；kailash-init 重新注册实例
```

引擎内部数据库不受影响——hatchet 的 meta PostgreSQL 有自己的数据目录和自己的生命周期。
经验法则：meta schema 只能随版本向前修，绝不动手改；已经卡住了，就重建。

## 接下来 { #whats-next }

切换「谁能登录」本身——内建账号体系 vs 外部 IAM：[外部认证（IAM）](external-auth.zh.md)。
