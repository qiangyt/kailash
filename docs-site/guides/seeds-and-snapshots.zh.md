---
tags: [guide]
---

# Seed 与快照

本页是「让每次测试运行一次调用就拿到同一份预置数据」的实操流程：**灌一次种子、把灌好的
slot 拍成快照、之后永远从快照复制出新 slot**。背后的概念——可见性规则、DDL 载荷、快照为什么
比源 slot 活得久——在[快照](../concepts/snapshots.zh.md)里；本页只讲怎么做。

## 主线：seed → snapshot → 批量生成 { #the-main-line-seed-snapshot-stamp-out }

**第 1 步——acquire 时内联 seed。** seed 随 spec 一起走，slot 落地就是灌好数据的
`PROVISIONED`：

```bash
curl -sS -u <user>:<password> -X POST http://<your-host>:48080/api/slots \
  -H 'Content-Type: application/json' \
  --data @- <<'JSON'
{"spec":{"category":"postgresql","schemaSuffix":"base","callerApp":"my-suite","callerRun":"run-001","timeoutSeconds":900,
 "seed":{"seedSql":[
   "CREATE TABLE t (id INT PRIMARY KEY, name VARCHAR(50))",
   "INSERT INTO t VALUES (1, 'alpha'), (2, 'beta')"]}}}
JSON
```

**第 2 步——拍成模板快照。** `POST /api/slots/{slotId}/snapshot` 带 `autoDeleteOnRelease: false`，把 slot 的数据（PostgreSQL 是表定义加行数据）抓进服务端快照存储，成为长期模板。（不传旗标缺省是 `true`：快照会在第 3 步随 slot 一起被删——随 release 消亡的基线才是缺省，模板要显式 opt-in。）

```bash
curl -sS -u <user>:<password> -X POST \
  http://<your-host>:48080/api/slots/slot-V1StGXR8-Z5jdHi6B-myT/snapshot \
  -H 'Content-Type: application/json' \
  -d '{"autoDeleteOnRelease": false}'
```

```json
{ "snapshotId": "snap-k7Fj3KcYx0mQ9pL2wN8aB", "slotId": "slot-V1StGXR8-Z5jdHi6B-myT", "createdAt": "2027-01-01T12:10:00Z", "autoDeleteOnRelease": false }
```

**第 3 步——释放源 slot。** 带 `autoDeleteOnRelease: false` 建的快照是独立对象：release 不会级联，快照留在原地。

**第 4 步——从此从快照 acquire。** 在普通 acquire 里加顶层 `snapshotId`：

```bash
curl -sS -u <user>:<password> -X POST http://<your-host>:48080/api/slots \
  -H 'Content-Type: application/json' \
  --data @- <<'JSON'
{"spec":{"category":"postgresql","schemaSuffix":"run","callerApp":"my-suite","callerRun":"run-002","timeoutSeconds":900},
 "snapshotId":"snap-k7Fj3KcYx0mQ9pL2wN8aB"}
JSON
```

响应是一个全新 slot——新 `slotId`、新随机 schema、新凭证——已经处于 `PROVISIONED` 且
带着快照里的内容。一次调用顶掉 acquire → provision → seed 三步，这就是「每次运行从同
一份数据起步」的快路径。

## 一次 acquire 同时给快照和 seed { #snapshot-seed-in-one-acquire }

`snapshotId` 和内联 `seed` 可以同时给。顺序固定：**快照先打底，seed 后增量**。仍是
一次调用，仍落在 `PROVISIONED`。

## seed 请求限额 { #seed-request-limits }

acquire 内联 seed 和 `POST /api/slots/{slotId}/provision` 的独立 seed 都会在状态变更、
driver 调用之前检查。seed 序列化后的 JSON 缺省最多 **64 MiB**，条目总数缺省最多
**10,000 条**。RabbitMQ 的 exchange、queue、binding 三类合在一起计数。

配置项：

- `kailash.seed.max-bytes`：序列化 JSON 字节数，缺省 `67108864`（64 MiB）。
- `kailash.seed.max-entries`：seed 条目总数，缺省 `10000`。
- `kailash.seed.max-spec-envelope-bytes`：非 seed 规格外壳字节数，缺省
  `1048576`（1 MiB），硬上限 `4194304`（4 MiB）。引擎按「整个 spec 序列化字节数
  减去 seed 序列化字节数」计算。

这三个配置不能超过全局硬上限：seed JSON 64 MiB、条目数 10,000、规格外壳 4 MiB。
外壳缺省仍为 1 MiB，但可以配置到 4 MiB。配置值超过任一硬上限会在启动时直接被拒。
超过有效上限返回 `400`，消息含实际值和上限，不含 seed 内容。没有 seed 的 spec 也要检查
外壳限额。

kailash 的请求体上限为 **69 MiB**，公式是 **seed 64 MiB + 规格外壳硬上限 4 MiB +
JSON 请求余量 1 MiB**。这 1 MiB 用于 acquire/provision 最外层的 JSON 字段，保证合法
seed 与外壳不会被 body Filter 提前拦截。seed 超过 64 MiB、但请求体不超过 69 MiB 时
返回 seed 限额的 `400`；外壳超过有效上限返回 `400`；请求体超过 69 MiB 时在 seed
校验之前返回 `413`。wxcount 公共默认仍为 64 MiB。

### 插件迁移 { #seed-plugin-migration }

插件 seed DTO 必须实现 `SeedSpec.seedEntryCount()`，返回它实际要写入的真实条目数。
插件可以覆盖 `seedEntryLimit()` 设置更严的插件条目上限；引擎取插件上限与全局上限中
较小的值。两个方法都不能放宽全局限制。

`seedEntryCount()` 的默认实现会立即报明确的迁移错误，不会返回 `0`——返回 0 会让
旧插件绕过条数校验。旧插件尚未实现该方法时，引擎日志会点名需要迁移的插件类和
category，并返回可控的内部错误，而不是 `AbstractMethodError`。升级插件后才能继续
使用它的 seed DTO。

## 会碰到的护栏 { #guardrails-you-will-meet }

全部在任何东西被创建之前检查：

- 快照 id 不存在、或是别人的 → 一模一样的 `404 SLOT-1018`（存在性本身也是
  私有的——防枚举）；
- 快照还在创建中 → `409 SLOT_TRANSITIONAL`，稍等重试；
- 快照的 category 与你 spec 的 category 不符 → `400`；
- 创建会超出已配置的配额 → `400 SLOT-1019`，报错信息会指你去 `DELETE`。

## 模板配额与清理 { #template-quotas-and-cleanup }

模板快照（`autoDeleteOnRelease: false`）**没有 TTL**，sweeper 永远不动它——只能由属主（或 ROOT）显式删除。默认基线快照（`autoDeleteOnRelease: true`）则在源 slot 释放时自动删除：

```bash
curl -sS -u <user>:<password> -X DELETE \
  http://<your-host>:48080/api/snapshots/snap-k7Fj3KcYx0mQ9pL2wN8aB
```

正因为模板没有自动回收路径，创建改由按属主的配额把守：`kailash.snapshot.max-per-owner`
（个数，缺省 **20**）、`kailash.snapshot.max-bytes-per-owner`（字节数，缺省不限）和全局兜底
`kailash.snapshot.max-total-bytes`（缺省 **20 GB**）。三个键都不设**不等于**不限——个数和全局字节的缺省值照样生效；要放开就显式配更大的值。配额只拒绝新快照，从不
淘汰已有的。

所以保洁纪律归你：把快照当容器镜像 tag 对待——留几个做模板用的，其余删掉。

## 逐 category 说明 { #category-notes }

除 `chrome` 外所有 category 都支持快照（浏览器 context 没有快照语义——设计如此）。一个例外限定：`hatchet` 支持快照与原地滚回，但**不支持**从快照批量开新 slot——acquire 带 hatchet 的 `snapshotId` 会按设计返回 `501 SLOT-1020`。
`demo` 的快照存在 driver 内存里，kailash 重启即丢；数据面各家把载荷存在服务端，重启
不丢。逐 category 细节见[资源类型](../categories/postgresql.zh.md)各页。

## 接下来 { #whats-next }

在测试之间把 slot 回滚到它自己的快照（pytest / JUnit 的重置套路）见
[pytest 夹具](pytest-fixtures.zh.md)和 [JUnit 集成测试](junit-it.zh.md)。
