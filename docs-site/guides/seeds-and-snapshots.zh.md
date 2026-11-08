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
curl -sS -u <user>:<password> -X POST http://<your-host>:18080/api/slots \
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
  http://<your-host>:18080/api/slots/slot-V1StGXR8-Z5jdHi6B-myT/snapshot \
  -H 'Content-Type: application/json' \
  -d '{"autoDeleteOnRelease": false}'
```

```json
{ "snapshotId": "snap-k7Fj3KcYx0mQ9pL2wN8aB", "slotId": "slot-V1StGXR8-Z5jdHi6B-myT", "createdAt": "2027-01-01T12:10:00Z", "autoDeleteOnRelease": false }
```

**第 3 步——释放源 slot。** 带 `autoDeleteOnRelease: false` 建的快照是独立对象：release 不会级联，快照留在原地。

**第 4 步——从此从快照 acquire。** 在普通 acquire 里加顶层 `snapshotId`：

```bash
curl -sS -u <user>:<password> -X POST http://<your-host>:18080/api/slots \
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

## 会碰到的护栏 { #guardrails-you-will-meet }

全部在任何东西被创建之前检查：

- 快照 id 不存在、或是别人的 → 一模一样的 `404 SLOT-1018`（存在性本身也是
  私有的——防枚举）；
- 快照还在创建中 → `409 SLOT_TRANSITIONAL`，稍等重试；
- 快照的 category 与你 spec 的 category 不符 → `400`；
- 创建会超出已配置的配额 → `400 SLOT-1019`，报错信息会指你去 `DELETE`。

## 配额与唯一出口 { #quotas-and-the-only-way-out }

快照**没有 TTL**，sweeper 永远不动它——唯一的回收路径是属主（或 ROOT）显式删除：

```bash
curl -sS -u <user>:<password> -X DELETE \
  http://<your-host>:18080/api/snapshots/snap-k7Fj3KcYx0mQ9pL2wN8aB
```

正因为没有任何东西自动删它们，创建改由按属主的配额把守：`kailash.snapshot.max-per-owner`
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
