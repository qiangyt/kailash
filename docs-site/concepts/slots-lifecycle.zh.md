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
- **release** 带 `forceDrop=true` → 任意稳态 → `RELEASING` → 行被物理删除，底层资源一起拆掉；`forceDrop=false` 没有 driver IO，直接删行
- **snapshot / restore** 是状态中性旁路：引擎记下前态，翻成 `SNAPSHOTTING` / `RESTORING`，做完回到前态——`ALLOCATED` 的 slot 不会因为一次失败的 restore 被"提升"成别的状态。

## TTL：每个 slot 都有死期 { #ttl-every-slot-has-a-deadline }

acquire spec 里的 `timeoutSeconds` 是**必填**——没有"永不过期"这回事：

- 不传 → `400 wxcount.validation.failed`（请求在到引擎之前就被 bean validation 拦下）。
- 传 0、负数、或超过上限的值 → `400 kailash.invalid_argument`。上限是服务端 `kailash.slot.max-timeout`（默认 **1h**）。

引擎把 `expiresAt`（每个 slot 响应里都可见）算成 acquire 受理时刻 + TTL。TTL 是兜底，不是使用计划——测试跑完就主动 release，每个 acquire 的 TTL 按该测试实际所需来取。

## sweeper

后台 sweeper 每隔 `kailash.slot.scan-interval`（默认 **60s**）跑一轮，做两件事：

1. **到期回收**——所有 `expiresAt` 已过的 slot 被自动 release，语义与手动 `forceDrop=true` 完全一致：底层资源（schema、index、bucket……）被拆掉，审计事件以触发源 `SWEEPER` 落行。（死期到来时恰好卡在过渡态的 slot 本轮跳过，交给第二段对账收敛。）
2. **过渡态对账**——一行卡在过渡态超过 `kailash.slot.transition-reconcile`（默认 **10min**）说明引擎在 driver IO 中途崩了。sweeper 按状态收敛它：`ALLOCATING`/`RELEASING` 行拆掉资源后删行，`PROVISIONING` 置 `FAILED`，`SNAPSHOTTING`/`RESTORING` 回到记下的前态。

slot 元数据存在 meta 数据库里而不是内存里——kailash 重启什么都不丢，sweeper 照常继续巡。

## 为什么有时会拿到 409 SLOT_TRANSITIONAL { #why-you-sometimes-get-409-slot_transitional }

对处于过渡态的 slot 做任何非只读操作，都会收到 `409 SLOT_TRANSITIONAL`（SLOT-1017）。语义是**稍后重试**：在飞的操作会完成，slot 会自己落回稳态。它刻意与 `SLOT_STATE_CONFLICT`（SLOT-1002）分开编码——后者是当前状态本来就不允许该操作（比如对已 `PROVISIONED` 的 slot 再 provision），等多久都**不会**自愈。

## 为什么 driver 慢不会卡住 API

每个写操作都走同一个短事务模式：一个小事务把行翻成过渡态并提交；driver 的 IO——建 schema、灌 seed、拆资源——在**任何数据库事务之外**执行，既不持连接也不持行锁；第二个小事务再落定终态。所以一个 driver 花 20 秒的 acquire，不会把数据库锁占住 20 秒，其他 slot 上的 API 调用完全不受影响。上面那五个过渡态，正是这个模式对外可见的痕迹。

## 接下来

slot 落在哪儿由实例池决定——见[实例池与放置](instances-placement.zh.md)；acquire 时传入的字段见 [spec 与凭证](specs-credentials.zh.md)。
