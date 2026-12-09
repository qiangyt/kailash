---
tags: [category]
---

# RabbitMQ

`rabbitmq` slot = 共享 RabbitMQ 实例上的一个私有 vhost（virtual host），配一个凭证组共享的 AMQP 用户：acquire 建一个名为 `kg-<8hex>[-<后缀>]` 的 vhost（其中 `<8hex>` 是 kailash 随机派生的 8 个十六进制字符），建（或复用）本 slot 所属组的用户，并给该用户在这个 vhost 上授满 `.*` 权限——除此之外没有任何权限。本页是该 category 的手册——spec 字段、seed 形态、acquire 响应里有什么、以及本插件特有的行为。

## spec 字段

`RabbitmqSlotSpec` 的 category 专属字段（字段名即 acquire `spec` 对象里的 JSON 名）：

| 字段 | 类型 | 必填 | 默认 | 含义 |
| --- | --- | --- | --- | --- |
| `vhostName` | string | 否 | `null` | vhost 名后缀；全名是 `kg-<8hex>-<后缀>`。**`null`/空 = 纯随机名** `kg-<8hex>`——driver 替你派生。非空值按白名单校验（`^[a-z][a-z0-9_-]{0,50}$`：小写开头，之后小写/数字/`_`/`-`，≤51 字符——`kg-<8hex>-` 前缀已占 12 个字符）；非法后缀被 `400` 拒掉。 |
| `seed` | object | 否 | 空 | provision 时声明的拓扑（exchange/queue/binding），见下方 [seed 字段](#seed-fields)。 |

基类 spec 字段同样适用：`callerApp`、`callerRun`、`timeoutSeconds` 是所有 category 必填；可选的引擎级字段 `requestedCredentials`、`precreateResource`、`version` 的通用语义见 [spec 与凭证](../concepts/specs-credentials.zh.md)。这三个字段在 RabbitMQ 下的具体行为：

- `requestedCredentials`——支持。同一凭证组的 slot 共享一个 AMQP 用户（你指定的组 username，或新组的 `ku_<8hex>`），且全部钉在一台实例上。组用户对组内**每个** vhost 授满 `.*`——权限边界 = vhost 边界，凭证边界 = 组边界。
- `precreateResource`——`null` 和 `true` 都建 vhost 空壳（vhost 就是给应用直接消费的，没有「先不建」的形态）；显式 `false` 被 `400` 拒掉。
- `version`——driver 没有声明任何版本模式（单实例 4.x 一条线，无版本路由），所以 `version` 必须是 `null`；传任何值都是 `400`。

## seed 字段 { #seed-fields }

`RabbitmqSeedSpec`——`seed` 对象——是一份声明式拓扑清单。它只建结构：**不预置消息**——发消息、收消息是你客户端自己的事。

| 字段 | 类型 | 必填 | 默认 | 含义 |
| --- | --- | --- | --- | --- |
| `exchanges` | object[] | 否 | `[]` | exchange 声明清单——最先声明。 |
| `queues` | object[] | 否 | `[]` | queue 声明清单——第二批声明。 |
| `bindings` | object[] | 否 | `[]` | binding 声明清单（仅 queue 目的地）——最后声明，排在其引用的 exchange 和 queue 之后。 |

条目形态：

`ExchangeDecl`：

| 字段 | 类型 | 必填 | 默认 | 含义 |
| --- | --- | --- | --- | --- |
| `name` | string | 是 | — | exchange 名；空白被 `400` 拒掉。 |
| `type` | string | 是 | — | exchange 类型：`direct`、`topic`、`fanout`、`headers`。空白被 `400` 拒掉。 |
| `durable` | boolean | JSON 必填（当前 DTO 是 primitive boolean，省略返回 400） | — | broker 重启后存活。 |
| `arguments` | object | 否 | `{}` | 扩展参数（如 `alternate-exchange` 等 `x-` 参数）。`null` 值被拒，报错带键名。 |

`QueueDecl`：

| 字段 | 类型 | 必填 | 默认 | 含义 |
| --- | --- | --- | --- | --- |
| `name` | string | 是 | — | queue 名；空白被 `400` 拒掉。 |
| `durable` | boolean | JSON 必填（当前 DTO 是 primitive boolean，省略返回 400） | — | broker 重启后存活。 |
| `exclusive` | boolean | JSON 必填（当前 DTO 是 primitive boolean，省略返回 400） | — | 仅限声明它的连接使用。 |
| `autoDelete` | boolean | JSON 必填（当前 DTO 是 primitive boolean，省略返回 400） | — | 最后一个消费者退订后自动删除。 |
| `arguments` | object | 否 | `{}` | 扩展参数（如 `x-max-length`、`x-message-ttl`）。`null` 值被拒，报错带键名。 |

`BindingDecl`：

| 字段 | 类型 | 必填 | 默认 | 含义 |
| --- | --- | --- | --- | --- |
| `source` | string | 是 | — | 源 exchange 名；空白被 `400` 拒掉。 |
| `destination` | string | 是 | — | 目的 **queue** 名；空白被 `400` 拒掉。exchange 到 exchange 的 binding 不支持。 |
| `routingKey` | string | 否 | `""` | 路由键；`null` 归一为空串（fanout/headers 的语义）。 |
| `arguments` | object | 否 | `{}` | 扩展参数（如 headers exchange 的 `x-match`）。`null` 值被拒，报错带键名。 |

两条行为须知：

- 声明是**幂等**的——同参重复声明在 RabbitMQ 里本就是 no-op（参数不一致 broker 才报错），所以 driver 不自造判重逻辑。
- 声明按 `exchanges → queues → bindings` 固定序逐条执行。某条失败时，半成品 slot 会被拆干净（删 vhost，连带全部拓扑）再标成 `FAILED`——清理由引擎编排收口（provision 阶段 driver 手里没有 admin 凭证），不留半成品。

## 凭证与连接

acquire 响应里有：

- `resourceName`——实际建好的 vhost 名，如 `kg-a1b2c3d4-demo`。
- `connection`——结构化连接字段：`scheme: amqp`、`host`/`port`、`vhost`（你的 vhost）、`managementUrl`（该实例的管理 API/UI 基址，如 `http://<your-host>:49672`）。客户端用不了现成 URL 时从这里取字段。
- `urls`——拿来即用的 AMQP 连接串，每次响应现算，你的 vhost 已作为路径段带上：无密键 `amqp`、带密键 `amqpAuth`（凭证在 URL userinfo 里）：

  ```text
  amqp://ku_a1b2c3d4:<password>@<your-host>:45672/kg-a1b2c3d4-demo
  ```
- `credentials`——组 AMQP 用户的 `username` + `password`（独立 slot 是 `ku_<8hex>`，组内 slot 是你的组 username）。绝不是实例管理员账号，且**不带任何 user tag**——登不了管理界面；`connection.managementUrl` 是给管理员看拓扑用的。
- `status`、`expiresAt`——常规的 slot 账目字段。

## 最小例子

acquire 时内联 seed——一次调用直接到 `PROVISIONED`，拓扑已就位：

```bash
curl -sS -u <user>:<password> -X POST http://<your-host>:48080/api/slots \
  -H 'Content-Type: application/json' \
  --data @- <<'JSON'
{"spec":{"category":"rabbitmq","vhostName":"demo","callerApp":"my-suite","callerRun":"run-001","timeoutSeconds":900,
 "seed":{
   "exchanges":[{"name":"orders","type":"topic","durable":true}],
   "queues":[{"name":"orders-q","durable":true,"exclusive":false,"autoDelete":false}],
   "bindings":[{"source":"orders","destination":"orders-q","routingKey":"orders.#"}]}}}
JSON
```

响应 `200`（值有省略）：

```json
{
  "slotId": "slot-V1StGXR8-Z5jdHi6B-myT",
  "category": "rabbitmq",
  "resourceName": "kg-a1b2c3d4-demo",
  "connection": {
    "category": "rabbitmq", "scheme": "amqp",
    "host": "<your-host>", "port": 45672,
    "vhost": "kg-a1b2c3d4-demo", "managementUrl": "http://<your-host>:49672"
  },
  "urls": {
    "amqp": "amqp://<your-host>:45672/kg-a1b2c3d4-demo",
    "amqpAuth": "amqp://ku_a1b2c3d4:<password>@<your-host>:45672/kg-a1b2c3d4-demo"
  },
  "credentials": { "username": "ku_a1b2c3d4", "password": "..." },
  "status": "PROVISIONED",
  "expiresAt": "2027-01-01T12:15:00Z"
}
```

把任意 AMQP 0-9-1 客户端指向 `urls.amqpAuth`——向 `orders` exchange 按 `orders.#` 下的路由键发消息，就落进 `orders-q`。

用完释放——vhost（连同其中的拓扑和消息）被删除；组的最后一个 slot 释放时连组用户一起删：

```bash
curl -sS -u <user>:<password> -X DELETE \
  'http://<your-host>:48080/api/slots/slot-V1StGXR8-Z5jdHi6B-myT'
```

## 注意事项 { #notes }

- **快照抓的是结构，不是数据**：vhost 里的自定义 exchange/queue/binding 及其 arguments（内建的 `amq.*` 和默认 exchange 被排除）——不含消息体、不含用户、不含权限。restore 先清掉 slot 当前的自定义拓扑（先删 queue 再删 exchange——binding 随删消失，queue 里的消息随之清除），再按快照回放。模板分发（acquire 带 snapshotId）把同一份拓扑回放进一个全新的 vhost。payload 落盘持久化，kailash 重启不丢。见[快照](../concepts/snapshots.zh.md)。
- **凭证组钉实例**：组物理上只建在一台实例上，组内 slot 全落在那台；组的容量上限 = 一台实例的容量。授权按 (vhost, user) 逐条存，所以复用组会把每个成员的 vhost 累积进共享用户的权限并集。
- **日志探针返回空页**——RabbitMQ Management API 没有日志端点；排查看容器日志。统计探针报 vhost 内的 queue 数和消息总数。
- **容量**：单实例 vhost 上限缺省 50（driver 护栏 `kailash.plugin.rabbitmq.max-capacity`）。
