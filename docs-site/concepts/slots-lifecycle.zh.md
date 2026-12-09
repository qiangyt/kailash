# slot 与生命周期

本页讲 slot 状态机——每个 slot 会经过的八个状态、TTL 规则、以及负责回收到期/卡死 slot 的 sweeper。适合想预判 slot 行为、或想弄明白 API 为什么返回 409 的读者。本页内容的操作版走查见[第一个 slot](../getting-started/first-slot.zh.md)。

## 八个状态

slot 就是引擎 meta 数据库里的一行，带一个 `status` 列。三个状态是**稳态**（slot 停在那里等你操作），五个是**过渡态**（上面有 driver 操作正在飞）：

| 状态 | 类别 | 含义 |
| --- | --- | --- |
| `ALLOCATED` | 稳态 | 壳已建好（比如 schema 已创建），但还没灌任何数据。 |
| `PROVISIONED` | 稳态 | 灌数完成，slot 可用。 |
| `FAILED` | 稳态 | 灌数失败；终态——用 `release` 清理。 |
| `ALLOCATING` | 过渡态 | acquire 已受理，driver 正在建资源壳。 |
| `PROVISIONING` | 过渡态 | provision 已受理，driver 正在灌你的 seed。 |
| `RELEASING` | 过渡态 | release 已受理，driver 正在拆底层资源。 |
| `SNAPSHOTTING` | 过渡态 | 正在抓快照；slot 的数据面不受影响。 |
| `RESTORING` | 过渡态 | 正在往 slot 里恢复快照；slot 暂时不可用。 |

状态流转：

- **acquire** → `ALLOCATING` → `ALLOCATED`（没给 seed）或 `PROVISIONED`（acquire 内联了 seed）
- **provision** → `ALLOCATED` → `PROVISIONING` → `PROVISIONED`，driver 出错则 `FAILED`
- **release** → 任意稳态 → `RELEASING` → 行被物理删除，底层资源一起拆掉（schema、index、bucket、vhost……）——没有"只删行"这条路径
- **snapshot / restore** 是状态中性旁路：引擎记下前态，翻成 `SNAPSHOTTING` / `RESTORING`，做完回到前态——`ALLOCATED` 的 slot 不会因为一次失败的 restore 被"提升"成别的状态。

## TTL：每个 slot 都有死期 { #ttl-every-slot-has-a-deadline }

acquire spec 里的 `timeoutSeconds` 是**必填**——没有"永不过期"这回事：

- 不传 → `400 wxcount.validation.failed`（请求在到引擎之前就被 bean validation 拦下）。
- 传 0、负数、或超过上限的值 → `400 SLOT-1025 kailash.slot.spec_field_invalid`。上限是服务端 `kailash.slot.max-timeout`（默认 **1h**）。

引擎把 `expiresAt`（每个 slot 响应里都可见）算成 acquire 受理时刻 + TTL。TTL 是兜底，不是使用计划——测试跑完就主动 release，每个 acquire 的 TTL 按该测试实际所需来取。

## sweeper

后台 sweeper 每隔 `kailash.slot.scan-interval`（默认 **60s**）跑一轮，做两件事：

1. **到期回收**——所有 `expiresAt` 已过的 slot 被自动 release，语义与手动 release 完全一致：底层资源（schema、index、bucket……）被拆掉，审计事件以触发源 `SWEEPER` 落行。（死期到来时恰好卡在过渡态的 slot 本轮跳过，交给第二段对账收敛。）
2. **过渡态对账**——一行卡在过渡态超过 `kailash.slot.transition-reconcile`（默认 **10min**）说明引擎在 driver IO 中途崩了。sweeper 按状态收敛它：`ALLOCATING`/`RELEASING` 行拆掉资源后删行，`PROVISIONING` 置 `FAILED`，`SNAPSHOTTING`/`RESTORING` 回到记下的前态。

slot 元数据存在 meta 数据库里而不是内存里——kailash 重启什么都不丢，sweeper 照常继续巡。

## 为什么有时会拿到 409 SLOT_TRANSITIONAL { #why-you-sometimes-get-409-slot_transitional }

对处于过渡态的 slot 做任何非只读操作，都会收到 `409 SLOT_TRANSITIONAL`（SLOT-1017）。语义是**稍后重试**：在飞的操作会完成，slot 会自己落回稳态。它刻意与 `SLOT_STATE_CONFLICT`（SLOT-1002）分开编码——后者是当前状态本来就不允许该操作（比如对已 `PROVISIONED` 的 slot 再 provision），等多久都**不会**自愈。acquire 调用方可以用 `idempotencyKey` 让这类重试免于重复建 slot——见[幂等 acquire](#idempotent-acquire)。

## 幂等 acquire：用 `idempotencyKey` 安全重试 { #idempotent-acquire }

一次 acquire 超时后，你从自己这侧无法回答一个问题：服务端到底建没建 slot，还是响应丢了？盲目重发可能建出第二个 slot——泄漏形态：第一个 slot 带着凭证一直挂到 TTL 到期才被回收。acquire 请求上的可选 `idempotencyKey` 让重试变安全：

- 键是 **1–128 个 ASCII 可打印字符**的字符串（空串、超长、含控制字符或非 ASCII 字符 → `400`）。服务端不解释键内容——只保证「你的账号 + 该 category + 该键」这个三元组在带键 slot 存活期间唯一。
- **同键 + 完全相同的 `spec` 重发，返回既有 slot**，不会建第二个。响应与首次 acquire 完全同形；TTL **不续期**——维持首次受理时刻定型。
- 键只在 slot 行存活期间被绑定：release、sweeper 的回收、崩溃 acquire 的清理都会释放键供复用。键没有独立 TTL，也没有清理任务。

### 一次获取一个键 { #one-key-per-acquisition }

一个键标识**对某一类资源的一次逻辑获取**。同一次运行里，同 category 的每个 slot 各要一个键：一次 run 同时要主 PG 和 IAM PG 是两次获取，用键 `20261128-host-pid:pg-main` 与 `20261128-host-pid:pg-iam`——`callerRun + ":" + 资源角色` 是个好拼法。不同 category 的键天然独立，同一键可跨 category 复用。

### 命中键时服务端答什么 { #what-the-server-answers-on-a-key-hit }

重发会命中你的键绑定的 slot；该行的状态决定应答，按此顺序判定：

| 键绑定 slot 的状态 | 应答 | 处置 |
| --- | --- | --- |
| 已过 `expiresAt`（任何状态，含释放中途） | `410 SLOT-1016`——已过期、待回收 | 等 sweeper 释放键（通常 1–2 分钟；回收积压时更久）再重试——重试会新建 slot。 |
| 过渡态（`ALLOCATING`/`PROVISIONING`/`RELEASING`/`SNAPSHOTTING`/`RESTORING`） | `409 SLOT-1017`——同键的对手获取正在飞 | 退避后**原样重发、键不变**——不要换键。 |
| 稳态且 `spec` 一致、且 `snapshotId` 与键的快照绑定一致 | 返回既有 slot | 直接用——命中返回不构成后续使用的保活：若并发 release 恰在返回后删了该 slot，重新带同键 acquire 即可（会拿到新 slot）。 |
| 稳态但 `spec` 不一致，或 `snapshotId` 与键的快照绑定不一致（含裸 acquire 换带快照重试、带快照换裸重试） | `400 SLOT-1025`——该键绑定的是另一笔获取请求 | 原样重发原请求、换新键、或先 release 绑定的 slot。 |
| `FAILED` | 原样返回，带 `status: FAILED` | 唯一出路是 `release(slotId)`；之后带同键重试。 |

`FAILED` 是稳态：单独列一行是因为它的处置特殊，但上表的判定顺序对它同样适用（`spec` 一致的重发原样返回它，不一致的重发拿 `400`）。

等待类分支能有多长：裸 acquire 的 driver IO **≤ 60s** 内完成；带 `snapshotId` 的 acquire **≤ 30min**（快照恢复是最慢的指令）；引擎在 acquire 中途崩溃时，sweeper 的过渡态对账 **≤ 12min** 内收敛该行。

### 重试必须逐字重发 { #retries-must-be-verbatim }

重试必须原样重发请求——`spec` 里含 `timeoutSeconds` 与 seed，**任何**改动（加长 TTL、换 seed）都是一次新获取，要换新键或先 release 绑定的 slot。键同时绑定 `snapshotId`：首次带快照的 acquire 会把该快照 ID 盖在 slot 上，同键重试换了 `snapshotId`——包括裸 acquire 换带快照、带快照换裸 acquire——就是 `400 SLOT-1025`（响应消息带两个快照 ID 与 slotId）。`whenFull`/`clientId` 是受理策略与放置选择，不在键的绑定范围内。

### 升级顺序有讲究 { #upgrade-order-matters }

旧版 kailash 服务端会**静默丢弃未知的 `idempotencyKey` 字段**。先升生成 client（它开始带键）后升服务端，重发仍会建出第二个 slot——而 client 却以为有保护。**永远先升 kailash 服务端、后升消费方代码。**

## 为什么 driver 慢不会卡住 API

每个写操作分三步：slot 先翻进过渡态 → 执行 driver 的 IO（建 schema、灌 seed、拆资源）→ 落定终态。driver 的 IO 不占数据库锁，所以一个 driver 花 20 秒的 acquire，不会卡住其他 slot 上的 API 调用。上面那几个过渡态，正是「某一步在飞」的可见痕迹。

## 连接：`connection` 与 `urls`

每个 slot 响应（acquire 响应与每条列表行）用两个字段告诉你怎么连上资源：

- **`connection`**——结构化事实：公共字段 `scheme`/`host`/`port`，加各 category 专属字段（PostgreSQL 的 `database`/`searchPath`、redis 的 `db`/`channelPrefix`、rabbitmq 的 `vhost`……）。形态是多态的，以自身的 `category` 字段为鉴别键。客户端用不了现成 URL 时，用这些字段自己拼——不要解析 URL 字符串。
- **`urls`**——拿来即用的连接串，每次响应由 `connection` + `credentials` 现算（不落库）。按你的客户端选键（JDBC 驱动用 `jdbc`，psql 用 `libpq`/`libpqAuth`，SQLAlchemy 用 `sqlalchemyPsycopg2`，CDP 客户端用 `ws`……），拿来即用。无密键不含凭证——`credentials.username`/`password` 单独传；同名键加 `Auth` 后缀即带密键，凭证已在 URL 里。

有哪些键、每个键适配哪个客户端，由 category 自有：逐键完整表格在各 [category 页](../categories/postgresql.zh.md)，运行时 `describe_category` 返回同样的用法说明。少数键有客户端特定坑（asyncpg 不接受 PostgreSQL URL 的 `options`；Go 的 MySQL 驱动不认 `mysql://`；MinIO 必须开 path-style 寻址；CDP 客户端该用 chrome 的 `ws` 键）——各 category 页都点名了。

## 指令通道统一：都在 agent 上执行

driver IO 从不在引擎进程里跑。所有 slot 操作——acquire、provision、release、snapshot、restore、slot 级探测——都经同一个 resolver 派发给 slot 绑定实例的归属 agent，宿主形态只有两种：

- **分离式 agent**（分离部署）：引擎把类型化参数序列化，经 agent 的反向 JSON-RPC WebSocket 下发指令；agent 对资源执行后经同一连接回传结果。指令在服务端落 journal，引擎崩溃重启后可对账在飞操作。
- **一体式（内嵌 agent，`kailash.agent.embedded=true`）**：agent 内核跑在引擎自己的 JVM 里，派发是进程内方法直调——零序列化、零网络。

两种形态下可观察的生命周期完全一致；一体式只是省掉了线上传输。一个运维差别：分离式部署里归属 agent 掉线（WebSocket 断开）时，其名下 slot 的任何写操作会以 `503 AGENT-1003`（`kailash.agent.disconnected`）fail-fast——不缓冲、不等待——agent 重连后自愈。

## 接下来

slot 落在哪儿由实例池决定——见[实例池与放置](instances-placement.zh.md)；acquire 时传入的字段见 [spec 与凭证](specs-credentials.zh.md)。
