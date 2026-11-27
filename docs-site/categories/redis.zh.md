---
tags: [category]
---

# Redis

`redis` slot = 共享 Redis 实例上的一个 db index（0–15），用 per-slot ACL 用户加固：acquire 把那个 db 清干净，然后发你一个专属的 `slot-<slotId>` 用户，密码由服务端生成——实例管理员密码绝不下发。这里没有可命名的资源实体，也没有凭证组；隔离靠 db index，ACL 收窄的是凭证能干什么。本页是该 category 的手册。

## spec 字段

`RedisSlotSpec` 只有一个 category 专属字段：

| 字段 | 类型 | 必填 | 默认 | 含义 |
| --- | --- | --- | --- | --- |
| `seed` | object | 否 | `null` | provision 时灌入本 db 的 key/value 条目，见下方 [seed 字段](#seed-fields)。 |

基类 spec 字段同样适用：`callerApp`、`callerRun`、`timeoutSeconds` 是所有 category 必填——见 [spec 与凭证](../concepts/specs-credentials.zh.md)。三个可选的引擎级字段在本插件被刻意收紧：

- `requestedCredentials`——**不支持**：传任何非空值都是 fail-fast 的 `400`。每个 redis slot 都拿一套全新的 ACL 用户，没有共享模型。
- `precreateResource`——**不支持**：隔离单位就是 db index 本身，没有资源实体可「预建」，所以**任何**非空值（`true` 或 `false`）都是 `400`。缺省（`null`）无动作。
- `version`——driver 声明的合法取值是 `["8"]`；`null` 表示不按版本过滤。

## seed 字段 { #seed-fields }

`RedisSeedSpec`——`seed` 对象：

| 字段 | 类型 | 必填 | 默认 | 含义 |
| --- | --- | --- | --- | --- |
| `entries` | object[] | 否 | `[]` | provision 时按顺序灌入本 db 的 key/value 条目。单条形态如下： |

单条 entry（`SeedEntry`）：

| 字段 | 类型 | 必填 | 默认 | 含义 |
| --- | --- | --- | --- | --- |
| `key` | string | 是 | — | key 名（不带 db 前缀——slot 的 db 已替你选好）。null 或空串被 `400` 拒掉。 |
| `value` | string（base64） | 是 | — | value 字节。JSON 里是 **base64 串**（DTO 字段是字节数组）；如 `aGVsbG8=` 即 `hello`。null 被 `400` 拒掉。 |
| `ttlSeconds` | integer | 否 | `null` | 过期秒数（`SET` 后跟 `EXPIRE`）；`null` = 不过期。 |

## 凭证与连接

acquire 响应里有：

- `resourceName`——db index 的十进制字符串，如 `"3"`。
- `connection`——结构化连接字段：`scheme: redis`、`host`/`port`、`db`（你的 db index）、`channelPrefix`（随机派生的 `kg_<8hex>` 前缀——其中 `<8hex>` 是 kailash 随机派生的 8 个十六进制字符；pub/sub channel 在服务端被限制在由它派生的 pattern 内，见[注意事项](#notes)）。
- `urls`——拿来即用的连接串，每次响应现算：无密键 `redis` 带 `/db` 段；带密键 `redisAuth` 把凭证放在 URL userinfo 里：

  ```text
  redis://slot-slot-V1StGXR8-Z5jdHi6B-myT:<password>@<your-host>:16379/3
  ```
- `credentials`——per-slot ACL 用户的 `username` + `password`。用户名是 `slot-<slotId>`——slotId 为 `slot-V1StGXR8-Z5jdHi6B-myT` 时，用户名就是 `slot-slot-V1StGXR8-Z5jdHi6B-myT`（没看错，双前缀）。密码来自 Redis 自己的 `ACL GENPASS`。
- `status`、`expiresAt`——常规的 slot 账目字段。

两条不注意就会踩的连接规则：

1. **永远用 username + password 双值 AUTH。** slot 用户不是 `default` 用户——只带密码的单参 AUTH（或 `redis://:<password>@...` 这种 URL）会打到 `default` 上，必吃 `WRONGPASS`（`redisAuth` 已是双参形态）。
2. **选好你的 db。** `redis`/`redisAuth` 两条 URL 已带 `/db` 段；你的客户端若不理会 URL 里的 db（如 Lettuce），连上后按 `connection.db` `SELECT`——`SELECT` 是刻意放行的。

## 最小例子

acquire 时内联 seed——一次调用直接到 `PROVISIONED`：

```bash
curl -sS -u <user>:<password> -X POST http://<your-host>:18080/api/slots \
  -H 'Content-Type: application/json' \
  --data @- <<'JSON'
{"spec":{"category":"redis","callerApp":"my-suite","callerRun":"run-001","timeoutSeconds":900,
 "seed":{"entries":[{"key":"greeting","value":"aGVsbG8=","ttlSeconds":300}]}}}
JSON
```

响应 `200`（值有省略）：

```json
{
  "slotId": "slot-V1StGXR8-Z5jdHi6B-myT",
  "category": "redis",
  "resourceName": "3",
  "connection": {
    "category": "redis", "scheme": "redis",
    "host": "<your-host>", "port": 16379, "db": 3, "channelPrefix": "kg_a1b2c3d4"
  },
  "urls": {
    "redis": "redis://<your-host>:16379/3",
    "redisAuth": "redis://slot-slot-V1StGXR8-Z5jdHi6B-myT:<password>@<your-host>:16379/3"
  },
  "credentials": { "username": "slot-slot-V1StGXR8-Z5jdHi6B-myT", "password": "..." },
  "status": "PROVISIONED",
  "expiresAt": "2027-01-01T12:15:00Z"
}
```

使用——`urls.redisAuth` 就是下面 `redis-cli -u` 的参数：

```bash
redis-cli -u 'redis://slot-slot-V1StGXR8-Z5jdHi6B-myT:<password>@<your-host>:16379/3' GET greeting
"hello"
```

用完释放——db 被清空、ACL 用户被删除：

```bash
curl -sS -u <user>:<password> -X DELETE \
  'http://<your-host>:18080/api/slots/slot-V1StGXR8-Z5jdHi6B-myT'
```

## 注意事项 { #notes }

- **acquire 会清库。** 分到的 db index 在 acquire 时先 `FLUSHDB` 清干净再灌 seed——你永远从空 db 开始。release 时再清一次并删掉 ACL 用户，不会给下一个拿到这个 db 号的 slot 留任何东西。
- **ACL 收窄了什么。** slot 用户从全命令（`+@all`、key 面 `~*`）起步，减去禁用清单：跨 db 搬数（`SWAPDB` / `MOVE` / `MIGRATE` / `COPY`）、嗅探/外传/提权（`MONITOR` / `SYNC` / `PSYNC` / `ACL`）、实例运维（`CONFIG` / `DEBUG` / `MODULE` / `SHUTDOWN` / `SLAVEOF` / `REPLICAOF` / `FUNCTION`）、`FLUSHDB` / `FLUSHALL`（清库走 kailash，不走 slot）、以及危险的 `CLIENT` 子命令（`KILL` / `PAUSE` / `UNPAUSE` / `NO-EVICT` / `NO-TOUCH`）。slot 间的隔离靠 db index 纪律；ACL 守的是命令面，不是 key 面。
- **pub/sub channel** 被限制在本 slot 前缀内：只有匹配 `events:<channelPrefix>:*` 或 `t:*:events:<channelPrefix>:*` 的频道放行。
- **容量 = 每台实例 16 个 slot**（db index 0–15，协议硬限制）；实例占满后第 17 个并发 acquire 报 `503`。
- **快照**抓走 db 里的全部 key（序列化后的 value 字节 + 各自剩余 TTL），restore 重灌时 TTL 原样保留。payload 上限 `kailash.plugin.redis.snapshot-max-bytes`（缺省 512 MB）——超限快照直接报错拒绝，不做静默截断——见[快照](../concepts/snapshots.zh.md)。
