---
tags: [category]
---

# Redis（前缀隔离）

`redis-ns` slot = 共享 Redis keyspace 上的一个 **key 前缀域**——redis 三档隔离中的前缀隔离档。消费方经 proxy 连接，你碰到的每个 key 和 channel 在后端都物理带前缀 `1|<slotId>|` 存储；proxy 出向剥前缀、入向加前缀，你的代码从头到尾只见到逻辑 key。与[钉库档](redis-pinned.zh.md)不同：没有 db index、没有 16 slot 上限，任意 Lua 脚本可用——代价是下文如实写明的诚实边界。本页是该 category 的手册；三档横向对照见 [Redis 隔离三档](../concepts/redis-isolation-tiers.zh.md)。

## spec 字段 { #spec-fields }

`RedisNsSlotSpec` 只有一个 category 专属字段：

| 字段 | 类型 | 必填 | 默认 | 含义 |
| --- | --- | --- | --- | --- |
| `seed` | object | 否 | `null` | provision 时经 proxy 灌入的逻辑 key/value 条目，见下方 [seed 字段](#seed-fields)。 |

基类 spec 字段同样适用：`callerApp`、`callerRun`、`timeoutSeconds` 是所有 category 必填——见 [spec 与凭证](../concepts/specs-credentials.zh.md)。三个可选的引擎级字段在本插件被刻意收紧：

- `requestedCredentials`——**不支持**：传任何非空值都是 fail-fast 的 `400`。每个 slot 都拿一套全新的 ACL 用户，没有共享模型。
- `precreateResource`——**不支持**：没有资源实体可「预建」，所以**任何**非空值（`true` 或 `false`）都是 `400`。缺省（`null`）无动作。
- `version`——driver 声明的合法取值是 `["8"]`；`null` 表示不按版本过滤。

## seed 字段 { #seed-fields }

`RedisNsSeedSpec`——`seed` 对象：

| 字段 | 类型 | 必填 | 默认 | 含义 |
| --- | --- | --- | --- | --- |
| `entries` | object[] | 否 | `[]` | provision 时按顺序灌入的 key/value 条目。单条形态如下： |

单条 entry（`SeedEntry`）：

| 字段 | 类型 | 必填 | 默认 | 含义 |
| --- | --- | --- | --- | --- |
| `key` | string | 是 | — | **逻辑** key 名——不带任何前缀写；`1|<slotId>|` 由 proxy 在线路上加。null 或空串被 `400` 拒掉。 |
| `value` | string（base64） | 是 | — | value 字节。JSON 里是 **base64 串**；如 `aGVsbG8=` 即 `hello`。null 被 `400` 拒掉。 |
| `ttlSeconds` | integer | 否 | `null` | 过期秒数（`SET` 后跟 `EXPIRE`）；`null` = 不过期。 |

## 凭证与连接 { #credentials-and-connecting }

acquire 响应里有：

- `resourceName`——**slotId 本身**。slot 的 namespace *就是* slotId：物理前缀 `1|<slotId>|` 由它派生，且前缀不当作秘密（见下方诚实边界——它不需要保密）。
- `connection`——结构化连接字段：`scheme: redis`、`host`/`port`（**proxy 的**数据面地址）。直连后端 Redis 不在本类别契约内。没有 `db` 字段——本类别没有 db 概念。
- `urls`——无密键 `redis`（刻意**不带** `/db` 段）、带密键 `redisAuth`（凭证在 URL userinfo 里）：

  ```text
  redis://slot-slot-V1StGXR8-Z5jdHi6B-myT:<password>@<your-host>:<proxy-port>
  ```
- `credentials`——per-slot ACL 用户的 `username` + `password`（`slot-<slotId>`，密码来自 `ACL GENPASS`）。
- `status`、`expiresAt`——常规的 slot 账目字段。

连接规则：

1. **永远用 username + password 双值 AUTH**（三参 `AUTH` 或带认证的 `HELLO`）。本类别直接拒绝只带密码的 AUTH——proxy 把每条连接的身份绑到 slot 路由上、重认证时再验一次。
2. **没有 db 概念。** `redis://.../3` 后缀或客户端的 database 配置没有任何效果，`SELECT` 由 proxy 本地应答（`+OK`）——应答到不了后端（脚本内的 `SELECT` 另被后端 ACL 拒），keyspace 无论如何只有一个。
3. **客户端握手：** `CLIENT SETNAME` 与 `CLIENT KILL/LIST/INFO` 被拒；`CLIENT GETNAME` 与 `CLIENT SETINFO` 可用，Lettuce/Jedis 握手行为正常。

## 最小例子 { #minimal-example }

```bash
curl -sS -u <user>:<password> -X POST http://<your-host>:18080/api/slots \
  -H 'Content-Type: application/json' \
  --data @- <<'JSON'
{"spec":{"category":"redis-ns","callerApp":"my-suite","callerRun":"run-001","timeoutSeconds":900,
 "seed":{"entries":[{"key":"greeting","value":"aGVsbG8=","ttlSeconds":300}]}}}
JSON
```

响应 `200`（值有省略）——注意 `resourceName` 就是 slotId、urls 不带 `/db` 段：

```json
{
  "slotId": "slot-V1StGXR8-Z5jdHi6B-myT",
  "category": "redis-ns",
  "resourceName": "slot-V1StGXR8-Z5jdHi6B-myT",
  "connection": {
    "category": "redis-ns", "scheme": "redis",
    "host": "<your-host>", "port": 16390
  },
  "urls": {
    "redis": "redis://<your-host>:<proxy-port>",
    "redisAuth": "redis://slot-slot-V1StGXR8-Z5jdHi6B-myT:<password>@<your-host>:<proxy-port>"
  },
  "credentials": { "username": "slot-slot-V1StGXR8-Z5jdHi6B-myT", "password": "..." },
  "status": "PROVISIONED",
  "expiresAt": "2027-01-01T12:15:00Z"
}
```

使用——逻辑 key，代码里任何地方都没有前缀：

```bash
redis-cli -u 'redis://slot-slot-V1StGXR8-Z5jdHi6B-myT:<password>@<your-host>:<proxy-port>' GET greeting
"hello"
```

用完释放——路由、ACL 用户、前缀下全部 key 都随 slot 一起拆掉：

```bash
curl -sS -u <user>:<password> -X DELETE \
  'http://<your-host>:18080/api/slots/slot-V1StGXR8-Z5jdHi6B-myT'
```

## 命令面 { #command-surface }

| 命令 | 行为 |
| --- | --- |
| `AUTH`（只带密码） | 拒——用 username + password 认证 |
| `SELECT` | proxy 本地应答（`+OK`），到不了后端——本档一切都在 db0；脚本内的 `SELECT` 另被后端 ACL 拒（`-select`） |
| `MULTI` / `EXEC` / `DISCARD` | 可用；队列内命令逐条转换，嵌套回复也转换 |
| `EVAL` / `EVALSHA` / `EVAL_RO` / `EVALSHA_RO` | 可用——显式 `KEYS` 由 converter 加前缀；边界见下节 |
| `SCRIPT LOAD` / `SCRIPT EXISTS` | 放行 |
| `SCRIPT FLUSH` / `SCRIPT KILL` / `SCRIPT DEBUG` | 拒 |
| `FUNCTION` / `FCALL` | 拒 |
| `TFUNCTION` / `TFCALL` / `TFCALLASYNC` | 拒 |
| `PUBSUB CHANNELS` / `NUMSUB` / `SHARDCHANNELS` / `SHARDNUMSUB` / `NUMPAT` | **禁**——管理查询，直接发和 Lua 内发一样拒 |
| `PUBLISH` / `SUBSCRIBE` / `PSUBSCRIBE` / `SSUBSCRIBE` | 可用，channel 按 slot 隔离 |
| `FLUSHDB` / `FLUSHALL` | 拒（清库走 kailash，不走 slot） |
| `DBSIZE` | 经 proxy 可用；数全库（db0 全部 slot）的 key 总数——诚实边界内（见下节同款声明）；要本 slot 前缀域精确计数用 stats 端点 |
| `RANDOMKEY` | 拒 |
| `MOVE` / `COPY` / `SWAPDB` / `MIGRATE` | 拒 |
| `SORT` / `SORT_RO` | 可用——key pattern 与 `STORE` 目标被改写，特殊形态（`BY nosort`、`GET #`、`pattern->field`）语义保持 |
| `XREAD` / `XREADGROUP` | 可用——回复里的 stream 名剥掉前缀 |
| `CLIENT KILL` / `LIST` / `INFO`、`INFO`、`CLIENT SETNAME` | 拒 |
| `CLIENT GETNAME` / `CLIENT SETINFO` | 可用 |

未列出的命令行为与直连 redis 类别一致：converter 对未特判的命令做透明的 key/channel
改写（含 `SORT`、带 `STORE`/`STOREDIST` 的 `GEORADIUS`）。

## 诚实边界：脚本还能看到什么 { #the-honest-boundary-what-scripts-can-still-see }

key/channel 全量改写覆盖你命令里**显式点名**的每个 key——但 Lua 脚本跑在 Redis *内部*，而 Redis ACL 不过滤命令**返回的结果**。确切含义如下：

- **直接命令完全隔离。** `KEYS`、`SCAN`、以及经 proxy 的一切读写都只见到你自己的 namespace——converter 把它们圈在你的前缀内。
- **脚本内的 `KEYS` / `SCAN` / `RANDOMKEY` / `DBSIZE` 可以枚举他人 slot 的 key *名*和全库数量。** 它们看到的是物理 keyspace，而 ACL 改写不了脚本的返回值。
- **但 value 封得住。** 他人的 `GET`、`DUMP`、`SORT` 间接 key、stream、channel 一律被后端 ACL 拒——脚本能知道某个 key *存在*、能拿到全库计数，永远读不到任何人的数据内容。
- **PUBSUB 管理查询整体禁用**（`CHANNELS`、`NUMSUB`、`SHARDCHANNELS`、`SHARDNUMSUB`、`NUMPAT`）——直接命令和 Lua 内一致拒。普通 `PUBLISH`/`SUBSCRIBE` 不受影响。
- 前缀就是 slotId，且**不当作秘密**：猜到它没有任何收益——访问控制靠 ACL，不靠名字的隐蔽性。

如果你的负载不能接受 co-tenant 可见 key 名，改用[钉库档](redis-pinned.zh.md)——那档的脚本被限制为只跑已登记规则。

## 注意事项 { #notes }

- **acquire 从空 namespace 开始。** slot 前缀下的残留数据在 acquire 时清掉；release 按序删 proxy 路由、ACL 用户、前缀下全部 key。什么都不留。
- **release 永远是完整清理**：proxy 路由、ACL 用户、前缀下全部 key 按序随 slot 一起删。「只删行不拆资源」这条路不存在——那样会留下无主前缀域，而后续 acquire 不允许假设它的存在。
- **容量没有 16 上限。** 本档没有会用完的 db index：天花板是运维方按实例申报的值（driver 护栏缺省 100 个 slot、可配置——真实上限是后端内存，且不承诺任何按 slot 的用量限制）。
- **快照**按前缀域抓取、payload 存**逻辑 key**（前缀剥掉），所以同一份快照既可回滚进同 namespace、也可分发进跨 namespace（目标 slot 自己的前缀会被应用）。payload 上限 `kailash.plugin.redis-ns.snapshot-max-bytes`（缺省 512 MB）——超限直接报错。见[快照](../concepts/snapshots.zh.md)。
- **实例注册是 proxy 形态的**（运维侧的事，但它解释了你可能撞上的报错）：注册 endpoint 是 proxy 数据面端口，注册信息带后端地址与 proxy 管理 API 坐标。注册配错会在 acquire 探针处以 `400` 失败，而不是等你用 slot 时才炸。
- **不提供 BYOC**：本类别的实例无法在裸数据面 agent 宿主机上交付（`supportsAgent()` 返回 `false`——仅声明；注册本身会成功，acquire 期 driver 缺 Camellia 管理面属性键即 fail-fast——裸 agent 宿主机拿不出管理面属性）。proxy 及其管理面必须就在 kailash 栈内。
- 与所有 category 一样出盒 disabled：部署方先 enable、注册至少一台健康实例，第一次 acquire 才落得了地（见[实例与开关](../administration/instances-and-enablement.zh.md)）。
