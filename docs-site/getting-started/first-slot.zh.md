# 第一个 slot

本页以 PostgreSQL——能走全每个阶段的 category——为例，走完 slot 的完整生命周期：acquire、seed、使用、快照、带快照重新 acquire、release。适合想弄明白[快速开始](quickstart.zh.md)里那些调用背后到底发生了什么的读者。示例都假设你已按[部署自己的实例](deploy-your-own.zh.md)起好 full 栈（`http://<your-host>:48080`），并用 HTTP Basic 认证（`-u <user>:<password>`）。standard 与 embedded 的同一 API 分别在 `12080` 与 `14080`。

## 1. Acquire

```bash
curl -sS -u <user>:<password> -X POST http://<your-host>:48080/api/slots \
  -H 'Content-Type: application/json' \
  -d '{"spec":{"category":"postgresql","schemaSuffix":"demo","callerApp":"my-suite","callerRun":"run-001","timeoutSeconds":900}}'
```

`spec` 字段逐行解释：

| 字段 | 含义 |
| --- | --- |
| `category` | 要分配的资源类型——这里是 `postgresql`。合法取值见 `GET /api/categories`。 |
| `callerApp` | 审计必填：哪个套件在用这个 slot（最长 64 字符）。 |
| `callerRun` | 审计必填：该套件的哪一次运行（最长 64 字符）。 |
| `timeoutSeconds` | TTL 秒数，必填。到期 slot 被自动回收；不传直接 400。上限为服务端 `kailash.slot.max-timeout`（默认 1h）。 |
| `schemaSuffix` | PostgreSQL 专属：schema 名后缀。driver 派生真实名字 `kg_<8hex>_<后缀>`——并发的 slot 永不撞名。 |
| `seed` | 可选（上面没传）：初始数据，provision 时灌入。 |

响应 `200`（字段值有省略）：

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
    "libpqAuth": "postgresql://ku_a1b2c3d4:<password>@<your-host>:45432/kailash?options=-c%20search_path%3Dkg_a1b2c3d4_demo%2Cpublic"
  },
  "credentials": { "username": "ku_a1b2c3d4", "password": "..." },
  "status": "ALLOCATED",
  "expiresAt": "2027-01-01T12:15:00Z"
}
```

- `resourceName`——实际为你建好的 schema。
- `connection`——结构化连接事实（这里：host、port、database，以及 schema 的 `searchPath`）。客户端用不了现成 URL 时从这里取字段。
- `urls`——拿来即用的连接串；上面展示的 `jdbc` 键已把 `search_path` 钉在你的 schema，`libpqAuth` 是同一条 URL 的 libpq 形态且凭证已带上（无密键如 `libpq` 不含凭证——单独传）。完整键集见 [category 页](../categories/postgresql.zh.md)。
- `credentials`——slot 专属的数据库角色，不是实例管理员。
- `status: ALLOCATED`——壳已建好，还没灌任何数据。
- `expiresAt`——死期（acquire 受理时刻 + `timeoutSeconds`）。

## 2. 灌数（provision）

```bash
curl -sS -u <user>:<password> -X POST http://<your-host>:48080/api/slots/slot-V1StGXR8-Z5jdHi6B-myT/provision \
  -H 'Content-Type: application/json' \
  --data @- <<'JSON'
{"spec":{"category":"postgresql","seedSql":[
  "CREATE TABLE t (id INT PRIMARY KEY, name VARCHAR(50))",
  "INSERT INTO t VALUES (1, 'alpha'), (2, 'beta')"
]}}
JSON
```

语句按顺序在你的 schema 内、以你的 slot 角色逐条执行——每条独立提交（任意 SQL 没法包进一个事务），所以某条失败时已执行的语句会留在原地、slot 标 `FAILED`；用 `release` 清理。此时 slot 进入 `PROVISIONED`。

捷径：acquire 时在 `spec` 里内联同一个 `seed` 对象，一步直达 `PROVISIONED`。两条路径，同一个终点。

## 3. 用一下

`urls.libpqAuth` 就是下面这条 `psql` 命令——URL 已把 `search_path` 钉在你的 schema，裸 SQL 默认直接落进去；下面的例子还是把表名带上 schema（`resourceName`）限定，两种写法等效：

```bash
psql "postgresql://ku_a1b2c3d4:<password>@<your-host>:45432/kailash?options=-c%20search_path%3Dkg_a1b2c3d4_demo%2Cpublic" \
  -c 'SELECT * FROM kg_a1b2c3d4_demo.t;'
```

```text
 id | name
----+-------
  1 | alpha
  2 | beta
(2 rows)
```

## 4. 打快照

```bash
curl -sS -u <user>:<password> -X POST \
  http://<your-host>:48080/api/slots/slot-V1StGXR8-Z5jdHi6B-myT/snapshot \
  -H 'Content-Type: application/json' \
  -d '{"autoDeleteOnRelease": false}'
```

响应 `200`：

```json
{ "snapshotId": "snap-k7Fj3KcYx0mQ9pL2wN8aB", "slotId": "slot-V1StGXR8-Z5jdHi6B-myT", "createdAt": "2027-01-01T12:10:00Z", "autoDeleteOnRelease": false }
```

PostgreSQL 快照把 schema 里的建表定义和行数据抓到服务端存储。`autoDeleteOnRelease: false` 让它成为独立的长期模板——源 slot 释放后它依然存在（本教程第 6 步就靠这一点）。（缺省是 `true`：不传旗标打的快照是随 release 消亡的基线，slot 释放时自动删除——适合做逐测重置基线，做不了模板。模板要显式 opt-in。）快照也严格私有——只有 owner（或 ROOT）能看到、能使用。

## 5. 释放源 slot

```bash
curl -sS -u <user>:<password> -X DELETE \
  'http://<your-host>:48080/api/slots/slot-V1StGXR8-Z5jdHi6B-myT'
```

schema `kg_a1b2c3d4_demo` 随 slot 一起被删掉；快照不受影响——因为它建的时候就带了 `autoDeleteOnRelease: false`。

## 6. 带快照重新 acquire

在普通 acquire 上加一个顶层 `snapshotId`：

```bash
curl -sS -u <user>:<password> -X POST http://<your-host>:48080/api/slots \
  -H 'Content-Type: application/json' \
  --data @- <<'JSON'
{"spec":{"category":"postgresql","schemaSuffix":"replay","callerApp":"my-suite","callerRun":"run-002","timeoutSeconds":900},
 "snapshotId":"snap-k7Fj3KcYx0mQ9pL2wN8aB"}
JSON
```

响应是一个**新** slot——新 `slotId`、新 schema `kg_<8hex>_replay`——状态直接就是 `PROVISIONED`，快照里的表和数据已经在里面：

```bash
psql "postgresql://ku_e5f6a7b8:<password>@<your-host>:45432/kailash?options=-c%20search_path%3Dkg_e5f6a7b8_replay%2Cpublic" \
  -c 'SELECT * FROM kg_e5f6a7b8_replay.t;'
```

查出来的还是第 3 步那两行。这就是让每个测试 run 一次调用拿到同一份预灌数据库的标准做法。（也可以把快照原地滚回它自己的 slot：`POST /api/snapshots/{snapshotId}/restore`。）

## 7. 清理

释放第二个 slot——它上面若有默认基线快照，也会一起删除——然后删掉第 4 步建的模板快照。模板不会随源 slot 级联删除，必须显式清理：

```bash
curl -sS -u <user>:<password> -X DELETE \
  'http://<your-host>:48080/api/slots/<secondSlotId>'
curl -sS -u <user>:<password> -X DELETE \
  'http://<your-host>:48080/api/snapshots/snap-k7Fj3KcYx0mQ9pL2wN8aB'
```

## 接下来

各阶段背后的机制：[slot 与生命周期](../concepts/slots-lifecycle.zh.md)（slot 八个状态与 sweeper）、[spec 与凭证](../concepts/specs-credentials.zh.md)（凭证组）、[快照](../concepts/snapshots.zh.md)（配额与可见性）。PostgreSQL 的完整 spec 字段表在它的[资源页](../categories/postgresql.zh.md)上，其余每个 category 也各有一页。
