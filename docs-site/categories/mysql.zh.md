---
tags: [category]
---

# MySQL

`mysql` slot = 共享 MySQL 实例上的一个私有 database，配一个专属 user：acquire 先 DROP 再 CREATE 一个名为 `kg-<8hex>[-<后缀>]` 的库（其中 `<8hex>` 是 kailash 随机派生的 8 个十六进制字符），建好（或复用）slot 的 user，授它对这一个库的 `ALL`、除此之外零权限。招牌能力是**双版本路由**：8.4 和 9.x 两台实例并排申报，`version` 字段决定 slot 落在哪条线上。本页是该 category 的手册。

## spec 字段

`MysqlSlotSpec` 的 category 专属字段：

| 字段 | 类型 | 必填 | 默认 | 含义 |
| --- | --- | --- | --- | --- |
| `databaseName` | string | 否 | `null` | 库名后缀；全库名为 `kg-<8hex>-<后缀>`。**`null`/空 = 纯随机名** `kg-<8hex>`——由 driver 替你派生。非空值走白名单校验（`^[a-z][a-z0-9_-]{0,50}$`：小写开头，后续小写/数字/`_`/`-`，≤51 字符——`kg-<8hex>-` 前缀占掉 MySQL 64 字符标识符上限里的 12 个）。 |
| `seed` | object | 否 | 空 | provision 时在库内执行的 SQL，见下方 [seed 字段](#seed-fields)。 |
| `createSchemaPrivilege` | boolean | 否 | `null`（=不授） | 三态。`true` 给 slot user 授通配 `ALL PRIVILEGES`（`kg-<slot hex>%.*`），让它能**自建库并用库**（自建库内建表、灌数据）——自己管理多套库的测试套件需要这个（只授 `CREATE` 能建库但不能在自建库内建表）。MySQL 支持库名通配 GRANT，所以与 PostgreSQL 的整库授权不同，这里始终收敛在 slot 自己的前缀内。默认不授（最小权限）。 |

基类 spec 字段同样适用：`callerApp`、`callerRun`、`timeoutSeconds` 是所有 category 必填；可选的引擎级字段 `requestedCredentials`、`precreateResource`、`version` 的通用语义见 [spec 与凭证](../concepts/specs-credentials.zh.md)。这三个字段在 MySQL 下的具体行为：

- `requestedCredentials`——支持。同一凭证组的 slot 共享一个 user（你指定的组 username，或新组的 `ku_<8hex>`）；`GRANT ALL ON <库>.*` 是天然增量的，组复用时把每个成员的库累加进共享 user 的授权并集。组 username 在实例上已存在（外来账号）时 `400` 拒掉。
- `precreateResource`——acquire 恒建库空壳（`null` 和 `true` 等价——库就是给应用直接消费的）；显式 `false` 被 `400` 拒掉。
- `version`——driver 声明的合法取值是 `["8.*", "9.*"]`。`"8.4"` 把 slot 路由到 8.4 线的健康实例，`"9.x"` 到 9 线；`null` 表示不按版本过滤。匹配规则是精确或 `N.*` 前缀——注意裸 `"8"` **不**命中 `8.*`。

## seed 字段 { #seed-fields }

`MysqlSeedSpec`——`seed` 对象：

| 字段 | 类型 | 必填 | 默认 | 含义 |
| --- | --- | --- | --- | --- |
| `seedSql` | string[] | 否 | `[]` | 按顺序执行的 SQL 语句，在你的库内、以你的 slot user 执行。任意 SQL：建表、灌数据。元素为 null 会被带下标的错误显式拒绝。 |

三点须知：

- seed 连接先执行 `USE <你的库>`——不带库名限定的表名永远落在本 slot 的库里，不会污染别人的库。
- 语句以 **slot user** 执行（最小权限：本库 `ALL`、库外零权限）。admin 级语句（`CREATE USER`、`GRANT`、跨库写）会以权限错误失败。
- 每条语句**独立提交**——MySQL 里 DDL 隐式提交，且语句是任意 SQL，不会包成一个事务。某条失败时，前面已成功的留在原地，slot 标 `FAILED`；用 `release` 清理。

## 凭证与连接

acquire 响应里有：

- `resourceName`——实际建好的库名，如 `kg-a1b2c3d4-demo`。
- `connection`——结构化连接字段：`scheme`/`host`/`port` + `database`（你的库）。客户端用不了现成 URL 时从这里取字段。
- `urls`——拿来即用的连接串，每次响应现算，每条都已落在你的库上。无密键不含凭证：`jdbc`、`mysql`、`sqlalchemyPymysql`、`sqlalchemyMysqldb`、`sqlalchemyMysqlconnector`；带密键 `jdbcAuth`/`mysqlAuth` 把凭证放在 URL userinfo 里（MySQL Connector/J 支持从 JDBC userinfo 读凭证——与 PG 的 query 形态不同）。
- `credentials`——slot user 的 `username` + `password`（独立 slot 是 `ku_<8hex>`，组内 slot 是你的组 username）。绝不是实例管理员账号。
- `status`、`expiresAt`——常规的 slot 账目字段。

一个客户端坑：Go 的 `database/sql` MySQL 驱动不认 `mysql://` URL——用 `connection.host`/`port`/`database` 自己拼 DSN。

## 最小例子

acquire 时内联 seed、钉在 8.4 线——一次调用直接到 `PROVISIONED`：

```bash
curl -sS -u <user>:<password> -X POST http://<your-host>:48080/api/slots \
  -H 'Content-Type: application/json' \
  --data @- <<'JSON'
{"spec":{"category":"mysql","databaseName":"demo","version":"8.4","callerApp":"my-suite","callerRun":"run-001","timeoutSeconds":900,
 "seed":{"seedSql":[
   "CREATE TABLE t (id INT PRIMARY KEY, name VARCHAR(50))",
   "INSERT INTO t VALUES (1, 'alpha'), (2, 'beta')"]}}}
JSON
```

响应 `200`（值有省略）：

```json
{
  "slotId": "slot-V1StGXR8-Z5jdHi6B-myT",
  "category": "mysql",
  "resourceName": "kg-a1b2c3d4-demo",
  "connection": {
    "category": "mysql", "scheme": "mysql",
    "host": "<your-host>", "port": 43306, "database": "kg-a1b2c3d4-demo"
  },
  "urls": {
    "jdbc": "jdbc:mysql://<your-host>:43306/kg-a1b2c3d4-demo",
    "jdbcAuth": "jdbc:mysql://ku_a1b2c3d4:<password>@<your-host>:43306/kg-a1b2c3d4-demo",
    "mysql": "mysql://<your-host>:43306/kg-a1b2c3d4-demo",
    "mysqlAuth": "mysql://ku_a1b2c3d4:<password>@<your-host>:43306/kg-a1b2c3d4-demo",
    "sqlalchemyPymysql": "mysql+pymysql://<your-host>:43306/kg-a1b2c3d4-demo",
    "sqlalchemyMysqldb": "mysql+mysqldb://<your-host>:43306/kg-a1b2c3d4-demo",
    "sqlalchemyMysqlconnector": "mysql+mysqlconnector://<your-host>:43306/kg-a1b2c3d4-demo"
  },
  "credentials": { "username": "ku_a1b2c3d4", "password": "..." },
  "status": "PROVISIONED",
  "expiresAt": "2027-01-01T12:15:00Z"
}
```

使用：

```bash
mysql -h <your-host> -P 43306 -u ku_a1b2c3d4 -p'<password>' \
  kg-a1b2c3d4-demo -e 'SELECT * FROM t;'
```

用完释放：

```bash
curl -sS -u <user>:<password> -X DELETE \
  'http://<your-host>:48080/api/slots/slot-V1StGXR8-Z5jdHi6B-myT'
```

## 注意事项 { #notes }

- **双版本路由**的意义就在并排申报两台实例：`"version": "8.4"` 的 acquire 永远不会落到 9.x 实例上，反之亦然。传 `null` 则任意健康实例都可放置。路由细节见[实例池与放置](../concepts/instances-placement.zh.md)。
- **组内的 `createSchemaPrivilege`**：user 是组共享的，组里任何一个 slot 请求该权限，等于给全组授（幂等 GRANT）；deprovision 时随 DROP USER 消失。通配前缀是**发起请求的 slot 自己**的 hex（`kg-<slot hex>%`），不是组的。
- **release 连自建库一起清**：删掉 slot 自己的库之后，deprovision 还会清扫该 slot `kg-<hex>%` 前缀下的残留库——经 `createSchemaPrivilege` 自建的库不会泄漏。组的最后一个 slot 释放时连组 user 一起 DROP。
- **快照**抓库的完整结构（`mysqldump --single-transaction`：表、视图、触发器、存储过程、事件——在线一致性读、不锁表）加全部行数据；模板分发时快照源库名在所有出现处全量改写——包括外键 REFERENCES 子句内层和视图/例程定义体，分发 slot 绝不会引用模板库。payload 上限 `kailash.plugin.mysql.snapshot-max-bytes`（缺省 512 MB）。见[快照](../concepts/snapshots.zh.md)。
- **容量**：单实例库数上限缺省 50（driver 护栏 `kailash.plugin.mysql.max-capacity`）。
