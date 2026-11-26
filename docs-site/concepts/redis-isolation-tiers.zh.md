# Redis 隔离三档

redis 有三个 category，对应三种隔离模型：`redis`（最早的直连形态）、`redis-pinned`（经 proxy 的 db 钉死）和 `redis-ns`（经 proxy 的 key 前缀隔离）。三者并存——存量消费方不强制迁移——区别只在一个问题：**是什么拦住一份 slot 凭证去碰别人的数据？**本页把三个答案并排放在一起，并说明在档与档之间迁移要动什么。各 category 手册：[Redis](../categories/redis.zh.md) · [Redis（钉库）](../categories/redis-pinned.zh.md) · [Redis（前缀隔离）](../categories/redis-ns.zh.md)。

## 同一个问题的三个答案

- **`redis`——纪律。** slot 是一个由 ACL 用户看守的 db index。ACL 收窄的是*命令*面，*key 空间*却是实例上的所有 db：持凭证者发 `SELECT <别的db>` 就真的过去了。隔离成立是因为守规矩的客户端连自己的 db——不是因为服务端强制。
- **`redis-pinned`——钉死的路由。** 你连的 proxy 把该 slot 的所有连接送到后端一个固定 db 上。`SELECT` 由 proxy 本地应答、到不了后端；后端 ACL 无论如何都拒。key 经 proxy **原样不改写**——只有 channel 被改写。凭证物理上到不了别的 db。
- **`redis-ns`——改写的前缀。** 你连的 proxy 把你碰到的所有东西以 `1|<slotId>|` 前缀存进共享 keyspace，且把前缀对你隐藏。converter 覆盖 key 和 channel、覆盖命令和回复、覆盖事务内部。凭证只能寻址自己的前缀——只有一处如实登记的泄漏（脚本侧可枚举 key *名*，见下）。

三档共享同一套凭证模型（per-slot ACL 用户、服务端生成密码、username + password 双值 AUTH）和同一套生命周期（acquire 清场、release 全清）。威胁模型也相同：三档防的都是**持 slot 凭证的恶意消费方**伸手别人的数据。不防实例宿主机运维、kailash 管理员、以及任何能直达后端网络的人；也都不承诺用量隔离（按 slot 的 CPU、内存、连接数、QPS 不设限）。

## 横向对照

| | `redis` | `redis-pinned` | `redis-ns` |
| --- | --- | --- | --- |
| 你连的是 | Redis 实例 | proxy 数据面端口 | proxy 数据面端口 |
| key 隔离 | db index——靠客户端纪律 | db 钉在路由里；`SELECT` 本地应答、后端拒 | 物理前缀 `1|<slotId>|`，双向改写 |
| 线路上的 key 名 | 你的 | 你的（不改写） | 带前缀（对你隐藏） |
| channel 隔离 | 自己拼响应里给的 `channelPrefix` | proxy 改写 channel | proxy 改写 channel |
| 响应里的 `channelPrefix` | `kg_<8hex>` | `null` | `null` |
| `resourceName` | db index，如 `"3"` | db index，如 `"3"` | slotId |
| client URL 里的 db | 必填（`/3`） | 无效 | 无效 |
| `EVAL` / `EVALSHA` | 可用 | **只跑已登记的 Lua 规则**——Redisson 脚本族预置；其余全拒 | 可用——脚本可枚举他人 slot 的 key *名*和数量，永远读不到 value |
| `PUBSUB` 管理查询 | 可用 | 禁（直接与 Lua 内一致） | 禁（直接与 Lua 内一致） |
| `MULTI` / `EXEC` | 可用 | 可用 | 可用 |
| 单实例容量 | 16（db index 0–15） | 16（db index 0–15） | 运维申报（无 db index 上限） |
| `forceDrop=false` release | 允许（只删行） | 拒——`400 SLOT-1024` | 拒——`400 SLOT-1024` |
| BYOC（agent 注册实例） | 支持 | 不提供 | 不提供 |

## 怎么选档

- **留在 `redis`**：消费方是可信代码、做的是正常测试工作、单实例 16 个够用。它是唯一路径上没有 proxy、脚本零限制的档；也是唯一隔离不靠服务端强制的档。
- **换 `redis-pinned`**：凭证会交给不可信代码、数据保密要服务端强制，*且*你的 Lua 用法是 Redisson 形态（锁一族）或根本不用脚本。「EVAL 只跑已登记规则」是「key 永不改写」的代价：proxy 分不清脚本里的 `KEYS[2]` 是 key 还是 channel，所以拒绝猜。
- **换 `redis-ns`**：要服务端强制隔离*且*要任意脚本或单实例超过 16 个 slot，且 co-tenant 能看到你的 key *名*（永远看不到 value）这一点可接受。脚本边界是在共享 keyspace 里跑 Lua 的诚实代价：Redis ACL 不过滤脚本返回值。
- 两个代价都不能接受时，跑独立实例——「用部署做隔离」永远是第四个选项。

## 迁移要动什么

把消费方从 `redis` 迁到 `redis-pinned` 或 `redis-ns`，动的是连接装配和几个习惯——acquire/release 调用本身不变：

1. **改 acquire spec 里的 `category`。** 字段形态相同：`seed.entries` 的 `key`/`value`/`ttlSeconds` 列表（ns 期望逻辑 key——不带前缀）。
2. **客户端指向响应里的 `endpoint`**——现在是 proxy（`redis://<host>:<proxy-port>`）。URL 里的 `/db` 后缀和所有 `SELECT` 逻辑删掉：两个 proxy 档都本地应答 `SELECT`（`+OK`）、到不了后端（钉库档路由钉死一个 db；前缀隔离档一切都在 db0——该档脚本内的 `SELECT` 另被后端 ACL 拒）。
3. **删掉 channel 前缀拼装。** `redis` 上你要把响应里的 `channelPrefix` 拼进 channel 名；两个 proxy 档的 `channelPrefix` 都是 `null`，直接用裸 channel 名——proxy 负责 namespace。
4. **迁 `redis-pinned` 前把每个 Lua 脚本过一遍**：预置 Redisson 脚本族之外的任何脚本都报 `ERR lua script is not registered`，直到运维登记了匹配规则。`redis-ns` 上脚本能跑，但要按 key 名边界审计一遍。
5. **release 永远带 `forceDrop=true`。** 两个 proxy 档都以 `400 SLOT-1024` 拒绝 `forceDrop=false`。
6. **快照不跨档。** 一档上拍的快照恢复进该档的 slot（同 category 回滚与分发）；要把数据集搬到另一档，安排一次数据重灌。

ownership、TTL、sweeper、probe 端点一概不变——那些与 category 无关（见 [slot 与生命周期](slots-lifecycle.zh.md)）。
