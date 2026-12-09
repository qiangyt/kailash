---
tags: [category]
---

# Redis（钉库）

`redis-pinned` slot = 共享 Redis 实例上的一个 db index（0–15）——与直连的 [Redis](redis.zh.md) 同类，但消费方**不直连后端**。slot 经 **proxy** 连接，proxy 把该 slot 的所有连接钉死在分到的 db 上：凭证物理上到不了别的 db，发 `SELECT` 也不行。隔离由服务端强制（proxy 路由 + 后端 ACL），不靠 db index 纪律；key 原文经 proxy 不改写。本页是该 category 的手册；三档 redis 隔离形态的横向对照见 [Redis 隔离三档](../concepts/redis-isolation-tiers.zh.md)。

## spec 字段 { #spec-fields }

`RedisPinnedSlotSpec` 只有一个 category 专属字段：

| 字段 | 类型 | 必填 | 默认 | 含义 |
| --- | --- | --- | --- | --- |
| `seed` | object | 否 | `null` | provision 时经 proxy 灌入钉死 db 的 key/value 条目，见下方 [seed 字段](#seed-fields)。 |

基类 spec 字段同样适用：`callerApp`、`callerRun`、`timeoutSeconds` 是所有 category 必填——见 [spec 与凭证](../concepts/specs-credentials.zh.md)。三个可选的引擎级字段在本插件被刻意收紧：

- `requestedCredentials`——**不支持**：传任何非空值都是 fail-fast 的 `400`。每个 slot 都拿一套全新的 ACL 用户，没有共享模型。
- `precreateResource`——**不支持**：没有资源实体可「预建」，所以**任何**非空值（`true` 或 `false`）都是 `400`。缺省（`null`）无动作。
- `version`——driver 声明的合法取值是 `["8"]`；`null` 表示不按版本过滤。

## seed 字段 { #seed-fields }

`RedisPinnedSeedSpec`——`seed` 对象：

| 字段 | 类型 | 必填 | 默认 | 含义 |
| --- | --- | --- | --- | --- |
| `entries` | object[] | 否 | `[]` | provision 时按顺序灌入钉死 db 的 key/value 条目。单条形态如下： |

单条 entry（`SeedEntry`）——与直连 redis 类别完全相同：

| 字段 | 类型 | 必填 | 默认 | 含义 |
| --- | --- | --- | --- | --- |
| `key` | string | 是 | — | key 名（key **不**改写——proxy 只改写 channel）。null 或空串被 `400` 拒掉。 |
| `value` | string（base64） | 是 | — | value 字节。JSON 里是 **base64 串**；如 `aGVsbG8=` 即 `hello`。null 被 `400` 拒掉。 |
| `ttlSeconds` | integer | 否 | `null` | 过期秒数（`SET` 后跟 `EXPIRE`）；`null` = 不过期。 |

## 凭证与连接 { #credentials-and-connecting }

acquire 响应里有：

- `resourceName`——钉死的 db index 十进制字符串，如 `"3"`。
- `connection`——结构化连接字段：`scheme: redis`、`host`/`port`（**proxy 的**数据面地址）、`db`——钉死的 db index，**仅供参考**：路由在服务端钉死，你切不了。
- `urls`——无密键 `redis`（刻意**不带** `/db` 段——带 db 后缀会暗示你可以自己选 db）、带密键 `redisAuth`（凭证在 URL userinfo 里）：

  ```text
  redis://slot-slot-V1StGXR8-Z5jdHi6B-myT:<password>@<your-host>:<proxy-port>
  ```
- `credentials`——per-slot ACL 用户的 `username` + `password`（`slot-<slotId>`，密码来自 `ACL GENPASS`）。
- `status`、`expiresAt`——常规的 slot 账目字段。

连接规则：

1. **永远用 username + password 双值 AUTH**（三参 `AUTH` 或带认证的 `HELLO`）。本类别直接拒绝只带密码的 AUTH——proxy 把每条连接的身份绑到 slot 路由上、重认证时再验一次，连接中途换身份这条路走不通。
2. **无视 client URL 里的 db。** `redis://.../3` 后缀或客户端的 database 配置没有任何效果：`SELECT` 由 proxy 本地应答（`+OK`）、从不切后端 db。db 由路由决定，不由你决定。
3. **客户端握手：** `CLIENT SETNAME` 与 `CLIENT KILL/LIST/INFO` 被拒；`CLIENT GETNAME` 与 `CLIENT SETINFO` 可用（SETINFO 本地应答），Lettuce/Jedis 握手行为正常。

## 最小例子 { #minimal-example }

```bash
curl -sS -u <user>:<password> -X POST http://<your-host>:48080/api/slots \
  -H 'Content-Type: application/json' \
  --data @- <<'JSON'
{"spec":{"category":"redis-pinned","callerApp":"my-suite","callerRun":"run-001","timeoutSeconds":900,
 "seed":{"entries":[{"key":"greeting","value":"aGVsbG8=","ttlSeconds":300}]}}}
JSON
```

响应 `200`（值有省略）：

```json
{
  "slotId": "slot-V1StGXR8-Z5jdHi6B-myT",
  "category": "redis-pinned",
  "resourceName": "3",
  "connection": {
    "category": "redis-pinned", "scheme": "redis",
    "host": "<your-host>", "port": 46400, "db": 3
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

使用——URL 没有 `/3` db 后缀、也没有 channel 前缀要拼：

```bash
redis-cli -u 'redis://slot-slot-V1StGXR8-Z5jdHi6B-myT:<password>@<your-host>:<proxy-port>' GET greeting
"hello"
```

用完释放——路由、ACL 用户、db 内容都随 slot 一起拆掉：

```bash
curl -sS -u <user>:<password> -X DELETE \
  'http://<your-host>:48080/api/slots/slot-V1StGXR8-Z5jdHi6B-myT'
```

## 命令面 { #command-surface }

slot 凭证能做什么、不能做什么，一张表看清：

| 命令 | 行为 |
| --- | --- |
| `AUTH`（只带密码） | 拒——用 username + password 认证 |
| `SELECT` | proxy 本地应答（`+OK`），从不切后端 db |
| `MULTI` / `EXEC` / `DISCARD` | 可用；队列内命令逐条转换 |
| `EVAL` / `EVALSHA` / `EVAL_RO` / `EVALSHA_RO` | **受限**——只放行已登记的 Lua 规则（见下节） |
| `SCRIPT LOAD` / `SCRIPT EXISTS` | 放行 |
| `SCRIPT FLUSH` / `SCRIPT KILL` / `SCRIPT DEBUG` | 拒 |
| `FUNCTION` / `FCALL` | 拒 |
| `TFUNCTION` / `TFCALL` / `TFCALLASYNC` | 拒 |
| `PUBSUB CHANNELS` / `NUMSUB` / `SHARDCHANNELS` / `SHARDNUMSUB` / `NUMPAT` | **禁**——管理查询，直接发和 Lua 内发一样拒 |
| `PUBLISH` / `SUBSCRIBE` / `PSUBSCRIBE` / `SSUBSCRIBE` | 可用，channel 按 slot 隔离 |
| `FLUSHDB` / `FLUSHALL` | 拒（清库走 kailash，不走 slot） |
| `DBSIZE` | 经 proxy 可用；数本 slot 钉死 db 的 key 数（同 db 多 slot 为合计——db 级隔离模型）；要 slot 精确计数用 stats 端点 |
| `RANDOMKEY` | 拒 |
| `MOVE` / `COPY` / `SWAPDB` / `MIGRATE` | 拒 |
| `CLIENT KILL` / `LIST` / `INFO`、裸 `INFO`、`CLIENT SETNAME` | 拒 |
| `CLIENT GETNAME` / `CLIENT SETINFO` | 可用 |

未列出的命令与直连 redis 类别行为一致：ACL 从全命令起步减去禁用清单（跨 db 搬数、嗅探、复制、实例运维、危险的 `CLIENT` 子命令）。

## EVAL 只跑已登记脚本 { #eval-is-registered-scripts-only }

proxy 无法判断任意 Lua 脚本里的 `KEYS[n]` 是 key 还是 channel，所以它不猜，而是让脚本过**已登记规则引擎**：每个脚本解析成 AST（绝不做正则文本匹配）、按结构与版本化规则整段匹配，只有规则允许的 `redis.call` 序列才放行——channel 参数由规则标出的位置改写成 slot 前缀。**匹配不到规则的脚本直接拒绝**，报 `ERR lua script is not registered`。

实际影响：

- **Redisson 开箱即用**——加锁/解锁脚本族已预置为规则，覆盖 **Redisson 3.1.0 至 3.52.0**（结构族采集区间；`EVAL` 与 `EVALSHA` 两种形态都含）：

  | 脚本族 | 覆盖版本段 |
  | --- | --- |
  | `tryLockInnerAsync` | 3.1.0 – 3.12.2 · 3.12.3 – 3.18.1 · 3.19.0 – 3.52.0 |
  | `unlockInnerAsync` | 3.2.0 – 3.10.5 · 3.10.6 – 3.21.3 · 3.22.0 – 3.23.5 · 3.24.0 – 3.52.0 |
  | `forceUnlockAsync` | 3.1.0 – 3.21.3 · 3.22.0 – 3.52.0 |

  比 3.52.0 更新的 Redisson 版本按 fail-closed 拒绝（`ERR lua script is not registered`），直到其脚本结构被采集、规则由运维登记。
- **你自己的 Lua 脚本会被拒**——除非 kailash 运维方为它的确切结构登记了规则；规则集是服务端的版本化配置，slot 消费方扩展不了。需要任意脚本就用[前缀隔离档](redis-ns.zh.md)或直连 [redis](redis.zh.md) 类别。
- 升级客户端库导致脚本结构变化时，可能表现为 `ERR lua script is not registered`——这是 fail-closed 设计：脚本变了就先拒绝，直到登记了匹配规则，绝不静默错路由。

## 注意事项 { #notes }

- **acquire 会清库。** 分到的 db index 在 acquire 时先清干净再灌 seed；release 按序删 proxy 路由、ACL 用户、db 内容。不会给下一个拿到这个 db 号的 slot 留任何东西。
- **release 永远是完整清理**：proxy 路由、ACL 用户、db 内容按序随 slot 一起删。「只删行不拆资源」这条路不存在——那样会留下无主数据，而后续 acquire 不允许假设它的存在。
- **容量 = 每台实例 16 个 slot**（db index 0–15，协议硬限制）；实例占满后第 17 个并发 acquire 报 `503`。
- **快照**抓走钉死 db 里的全部 key（value 字节 + 各自剩余 TTL），restore 重灌时 TTL 原样保留。payload 上限 `kailash.plugin.redis-pinned.snapshot-max-bytes`（缺省 512 MB）——超限快照直接报错拒绝，不做静默截断。见[快照](../concepts/snapshots.zh.md)。
- **实例注册是 proxy 形态的**（运维侧的事，但它解释了你可能撞上的报错）：注册 endpoint 是 proxy 数据面端口而不是后端；注册信息还带后端地址、proxy 管理 API 坐标、两阶段认证的辅助凭证。注册配错会在 acquire 探针处以 `400` 失败，而不是等你用 slot 时才炸。
- **不提供 BYOC**：本类别的实例无法在裸数据面 agent 宿主机上交付（`supportsAgent()` 返回 `false`——仅声明；注册本身会成功，acquire 期 driver 缺 Camellia 管理面属性键即 fail-fast——裸 agent 宿主机拿不出管理面属性）。proxy 及其管理面必须就在 kailash 栈内。
- 与所有 category 一样出盒 disabled：部署方先 enable、注册至少一台健康实例，第一次 acquire 才落得了地（见[实例与开关](../administration/instances-and-enablement.zh.md)）。
