---
tags: [category]
---

# PostgreSQL

`postgresql` slot = 共享 PostgreSQL 实例上的一个私有 schema，配一个专属数据库角色：acquire 返回名为 `kg_<8hex>_<后缀>` 的 schema（其中 `<8hex>` 是 kailash 随机派生的 8 个十六进制字符），加上一个拥有它的 slot 专属角色。本页是该 category 的手册——spec 字段、seed 形态、acquire 响应里有什么、以及本插件特有的行为。完整的生命周期走一遍用的是这个 category，见[第一个 slot](../getting-started/first-slot.zh.md)。

## spec 字段

`PgSlotSpec` 的 category 专属字段（字段名即 acquire `spec` 对象里的 JSON 名）：

| 字段 | 类型 | 必填 | 默认 | 含义 |
| --- | --- | --- | --- | --- |
| `schemaSuffix` | string | 是 | — | schema 名后缀。driver 派生全名 `kg_<8hex>_<后缀>`，并发 slot 永不撞名。按 PostgreSQL 标识符规则校验（`^[a-zA-Z_][a-zA-Z0-9_]{0,62}$`）；派生后的全名不能超过标识符 63 字节上限，所以后缀别起太长——`kg_<8hex>_` 前缀已占 12 个字符。 |
| `seed` | object | 否 | 空 | provision 时灌入的初始化数据，见下方 [seed 字段](#seed-fields)。 |
| `createSchemaPrivilege` | boolean | 否 | `null`（=不授） | 三态。`true` 给 slot 角色授库级 `CREATE`（`GRANT CREATE ON DATABASE`），让它能自建 schema——自己管理多套 schema 的测试套件需要这个。PostgreSQL 没有 schema 级通配授权，所以只能整库级授。默认不授（最小权限）。 |

基类 spec 字段同样适用：`callerApp`、`callerRun`、`timeoutSeconds` 是所有 category 必填；可选的引擎级字段 `requestedCredentials`、`precreateResource`、`version` 的通用语义见 [spec 与凭证](../concepts/specs-credentials.zh.md)。这三个字段在 PostgreSQL 下的具体行为：

- `requestedCredentials`——支持。同一凭证组的 slot 共享一个角色（你指定的组 username，或新组的 `ku_<8hex>`），且全部钉在一台实例上。
- `precreateResource`——`null` 和 `true` 都建 schema 空壳（schema 就是给应用直接消费的，没有「先不建」的形态）；显式 `false` 被 `400` 拒掉。
- `version`——driver 声明的合法取值是 `["18"]`；`null` 表示不按版本过滤。

## seed 字段 { #seed-fields }

`PgSeedSpec`——`seed` 对象：

| 字段 | 类型 | 必填 | 默认 | 含义 |
| --- | --- | --- | --- | --- |
| `seedSql` | string[] | 否 | `[]` | 按顺序执行的 SQL 语句，在你的 schema 内、以你的 slot 角色执行。任意 SQL：建表、建扩展、灌数据。 |

每条语句**独立提交**——PostgreSQL 里 DDL 隐含提交，且语句是任意 SQL，所以不会包成一个事务。某条失败时，前面已成功的留在原地，slot 标 `FAILED`；用 `release` 清理（`DROP ... CASCADE` 删 schema）。

## 凭证与连接

acquire 响应里有：

- `resourceName`——实际建好的 schema 名，如 `kg_a1b2c3d4_demo`。
- `connection`——结构化连接字段：`scheme`/`host`/`port`、`database`（schema 所在的实例库）、`searchPath`（`kg_a1b2c3d4_demo,public`）、`parameters`（实例 URL 自带的 query 参数，如 `sslmode`；没有参数时为 `null`，该字段声明为 `nullable=none`）。客户端用不了现成 URL 时从这里取字段，不要去解析 URL 字符串。
- `urls`——拿来即用的连接串，每次响应现算。无密键不含凭证：`jdbc`、`libpq`、`sqlalchemyPsycopg2`、`sqlalchemyPsycopg`，凭证（`credentials.username`/`password`）单独传；带密键（`jdbcAuth`、`libpqAuth`）凭证已带上——`jdbcAuth` 把 `user`/`password` 放 query（pgjdbc 会忽略 URL userinfo），`libpqAuth` 走 userinfo。每条 URL 都把 `search_path` 钉在你的 schema，不带 schema 前缀的 SQL 默认就落在你的 schema。
- `credentials`——slot 角色的 `username` + `password`（独立 slot 是 `ku_<8hex>`，组内 slot 是你的组 username）。绝不是实例管理员账号。
- `status`、`expiresAt`——常规的 slot 账目字段。

两个客户端坑：SQLAlchemy 两个键只适配 psycopg2/psycopg（3）方言——asyncpg 方言不接受 URL 里的 `options`，请改用 `libpqAuth`，或连上后用 `connection.searchPath` 自己设 `search_path`；node-postgres 在无密 `connectionString` 旁边传的 `user`/`password` 可能被忽略——请用 `libpqAuth`。

## 最小例子

acquire 时内联 seed——一次调用直接到 `PROVISIONED`：

```bash
curl -sS -u <user>:<password> -X POST http://<your-host>:48080/api/slots \
  -H 'Content-Type: application/json' \
  --data @- <<'JSON'
{"spec":{"category":"postgresql","schemaSuffix":"demo","callerApp":"my-suite","callerRun":"run-001","timeoutSeconds":900,
 "seed":{"seedSql":[
   "CREATE TABLE t (id INT PRIMARY KEY, name VARCHAR(50))",
   "INSERT INTO t VALUES (1, 'alpha'), (2, 'beta')"]}}}
JSON
```

响应 `200`（值有省略）：

```json
{
  "slotId": "slot-V1StGXR8-Z5jdHi6B-myT",
  "category": "postgresql",
  "resourceName": "kg_a1b2c3d4_demo",
  "connection": {
    "category": "postgresql", "scheme": "postgresql",
    "host": "<your-host>", "port": 45432, "database": "kailash",
    "searchPath": "kg_a1b2c3d4_demo,public", "parameters": null
  },
  "urls": {
    "jdbc": "jdbc:postgresql://<your-host>:45432/kailash?options=-c%20search_path%3Dkg_a1b2c3d4_demo%2Cpublic",
    "jdbcAuth": "jdbc:postgresql://<your-host>:45432/kailash?user=ku_a1b2c3d4&password=<password>&options=-c%20search_path%3Dkg_a1b2c3d4_demo%2Cpublic",
    "libpq": "postgresql://<your-host>:45432/kailash?options=-c%20search_path%3Dkg_a1b2c3d4_demo%2Cpublic",
    "libpqAuth": "postgresql://ku_a1b2c3d4:<password>@<your-host>:45432/kailash?options=-c%20search_path%3Dkg_a1b2c3d4_demo%2Cpublic",
    "sqlalchemyPsycopg2": "postgresql+psycopg2://<your-host>:45432/kailash?options=-c%20search_path%3Dkg_a1b2c3d4_demo%2Cpublic",
    "sqlalchemyPsycopg": "postgresql+psycopg://<your-host>:45432/kailash?options=-c%20search_path%3Dkg_a1b2c3d4_demo%2Cpublic"
  },
  "credentials": { "username": "ku_a1b2c3d4", "password": "..." },
  "status": "PROVISIONED",
  "expiresAt": "2027-01-01T12:15:00Z"
}
```

使用——`urls.libpqAuth` 就是下面这条 `psql` 命令（或取无密键、凭证单独传）：

```bash
psql "postgresql://ku_a1b2c3d4:<password>@<your-host>:45432/kailash?options=-c%20search_path%3Dkg_a1b2c3d4_demo%2Cpublic" \
  -c 'SELECT * FROM kg_a1b2c3d4_demo.t;'
```

用完释放：

```bash
curl -sS -u <user>:<password> -X DELETE \
  'http://<your-host>:48080/api/slots/slot-V1StGXR8-Z5jdHi6B-myT'
```

## 实例水位 { #instance-gauges }

agent 的心跳探测（默认每 10s 一拍）会在探测连接上——`SELECT 1` 通过之后——顺带采集两个水位读数，随健康结果一并上报。它们以只读形态出现在实例列表（`GET /api/categories/postgresql/instances` 的 `gauges` 字段），category 详情（`GET /api/categories/postgresql`）的 `gaugeFields` 用同一套键自描述：

| 键 | 含义 |
| --- | --- |
| `connections` | `pg_stat_activity` 连接计数，范围 = 实例 admin 凭证的可见范围——superuser 见全量会话；非 superuser 只见其可见行，读数偏低但仍是有效水位。探测连接自身计入。 |
| `connections_limit` | 实例的 `SHOW max_connections` 值。 |

读数是最后一拍的快照，不是实时值，且两层故障行为不同：agent 断连时读数保留在它报的最后一拍不动；实例资源本身离线时，agent 下一拍探测失败、读数被清为 null（`lastProbeDetail` 能看到 driver 的真实失败原因，如 `agent report: SELECT 1 failed: Connection refused ...`——实例为什么离线直接看这里，不用翻 agent 日志）。两种情形都要和条目的 `lastProbedAt` 时间戳一起读。某拍采集失败则该拍 gauges 上报为 null——不是采到零值的空 map（agent 侧记日志，不影响健康判定）——下一拍采集成功即恢复。拿 `connections` 对比 `connections_limit`，一眼可判满载还是有余量。

## 注意事项 { #notes }

- **快照**抓 schema 的完整结构（`pg_dump --schema-only`：identity 列、约束、索引、视图、自定义类型、生成列、注释）加 COPY 行数据——不含凭证和角色。从快照 acquire 会建一个全新的 schema 和一个全新的角色；快照源 schema 名会被改写成新 slot 的，引用不会指回模板。见[快照](../concepts/snapshots.zh.md)。
- **凭证组钉实例**：组物理上只建在一台实例上，组内 slot 全落在那台；组的容量上限 = 一台实例的容量。
- **组内的 `createSchemaPrivilege`**：角色是组共享的，组里任何一个 slot 请求该权限，等于给全组授（幂等授权）；deprovision 时随角色消失。
- release 会删 schema；组的最后一个 slot 释放时连角色一起删——实例上不留任何东西。
