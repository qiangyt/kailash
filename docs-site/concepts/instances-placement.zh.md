# 实例池与放置

本页讲实例池——kailash 怎么知道有哪些 PostgreSQL、Elasticsearch、MySQL…… 服务器可用，它们的健康如何被跟踪，以及你 acquire 一个 slot 时引擎怎么挑其中一台放上去。适合要注册容量的运维同学，也适合在 acquire 拿到 `503` 时排查的用户。栈侧的安装配置见[部署自己的实例](../getting-started/deploy-your-own.zh.md)。

## 实例池

kailash 引擎自己不管理任何容器。它管理的是一份**实例**注册表——真实的数据库服务器、消息队列、浏览器——以行的形式存在 meta 数据库里，启动时加载。每个 slot 一定落在某个已注册实例上，slot 行会记下是哪台。

在内置 compose 栈里约定**实例名 = compose 服务名**：PostgreSQL 服务 `pg-1` 注册为实例 `pg-1`，其余同理（`es-1`、`redis-1`、`minio-1`、`hatchet-1`、`mysql-8`、`mysql-9`、`rabbitmq-1`、`chrome-1`）。

## 注册

注册实例就是调 `PUT /api/categories/{category}/instances/{name}`（仅 ROOT），带上 endpoint、version、capacity、admin 凭证和可选 attributes。注册是 fail-fast 的：引擎先校验 category 和 version，然后用这组凭证真去探测 endpoint——连不通的实例直接被拒（`400 SLOT-1012`），不会带着病进池。同名重注册是 upsert：行被覆盖并重新探测。

注册有两条路径：

- **栈启动时**——一次性的 `kailash-init` 容器读自己的环境变量，把栈内全部服务逐个注册完就退出；`docker wait kailash-init` 查它的退出码。见[部署自己的实例](../getting-started/deploy-your-own.zh.md)。
- **手工注册外部实例**——栈外的东西（另一台机器上的 MySQL、托管的 Elasticsearch）用注册 API `PUT /api/categories/{category}/instances/{name}`（ROOT 专属）注册，用 `DELETE` 同端点摘除。实例上还挂着活跃 slot 时摘除会被拒（`409 SLOT-1013`）。

`GET /api/categories` 能看到每个 category 的池状态——注册了几台实例（`instanceCount`）、当前健康几台（`healthyCount`）；`GET /api/categories/{category}/instances` 列出实例本身（任何已认证用户都可读）。

## 健康探测 { #health-probing }

每隔 `kailash.pool.probe-interval`（默认 **10s**），引擎用各 category driver 自己的检查探测每个已注册实例（MySQL 是真发一次 `SELECT 1`；缺省是 TCP 连接）。

**连续失败 `kailash.pool.probe-failure-threshold` 次（默认 3）才把实例翻成 DOWN**——一次瞬时抖动（管理接口返回一次 503、一次 GC 停顿）不会把实例踢出放置候选，容忍窗口约 (阈值-1)×探测周期（默认约 20s）。把阈值设成 `1` 即失败一次就翻。

DOWN 的实例：

- 被**移出放置候选**——新 slot 不会再落上去；
- **不会**被自动摘除——已有 slot 不受影响，行也留着，因为实例抖动是运维事件，不是毁掉账本的理由；
- 之后某次探测成功会**立即**翻回 UP 重新加入放置，失败计数同时清零（恢复不设防，踢出才设防）。

翻转才会打日志（DOWN 打 WARN 并带连续失败次数，恢复打 INFO）；还没达到阈值的每次失败打一条 INFO 方便看出「正在抖」，已经 DOWN 之后继续失败则不再打（防刷屏）。首轮探测在启动就绪后立即执行，不等第一个周期。

翻转期间（实例还没被踢出）来的 acquire 会照常选中它，拿到的是驱动层的真实错误（连不上），而不是 `503`；实例真死掉之后，探测翻 DOWN，acquire 才报 `503 SLOT-1010`。

## 放置：你的 slot 落在哪台

acquire 时引擎跑一条固定流水线。租户是第一道：USER 的候选 = **本租户**的健康实例（ROOT 是平台运维方、全池候选——它的 slot 不落租户归属）。你能**读到什么**也按同一规则：实例列表与 category 实例计数按「请求者可见实例」取口径，`totalUsed` 维持跨租户聚合的全局 slot 计数。单租户部署（一切都在内建 `default` 租户里）行为零变化。

1. **站点序列**——租户配了 `sitePriority`（ROOT 专属 `PUT /api/tenants`）则每个站点按序成为一个候选段；没配 = 没有站点维、全池一段。
2. **段内硬过滤**——健康、enabled、版本匹配、有余容、凭证组钉在创建实例、快照钉在归属侧——候选必须全过。
3. **client 亲和**——请求带了 `clientId`（见[认证与归属](auth-ownership.zh.md#clientid-placement-hint)）时，该 client 上次 acquire 的实例只要还在当前段候选里就直接用它。
4. **加权评分**——否则挑 `(活跃 slot 数 + 排队指令数 + 1) / weight` 最小的那台，并列取名字字母序最小。`weight` 由各 agent 自行申报，只在**本池内**相对比较——按自己的压测/机型设置。
5. **下一段，然后 PROVIDER 池**——某段候选耗尽（全满/全不健康/被过滤）就进下一站点；全部站点耗尽后，`providerFallback=ENABLED` 的租户落入共享 **PROVIDER 池**（PROVIDER 池 agent 的实例，无站点概念）——受该租户 `providerSlotQuota` 个活跃 PROVIDER slot 的配额约束。PROVIDER 池交付的 slot 带 `provider: true` 且 `site: null`——你的工具能看出自己跑在兜底容量上。兜底 `DISABLED`（或配额耗尽）时 acquire 失败：`409 SLOT-1022`。

容量复核最后仍在行锁内进行，两个并发 acquire 不会把某台实例的 `capacity` 超卖。

错误形态：没有健康候选 → `503 SLOT-1010`（`NO_AVAILABLE_INSTANCE`）；有候选但全满 → `503 SLOT-1015`（`NO_CAPACITY`）；放置流水线拒绝（兜底禁用、钉住的组不可用、PROVIDER 配额耗尽）→ `409 SLOT-1022`，其 `message` 是逐字诊断文案。acquire 请求里传 `whenFull: "WAIT"` 可以排队等容量空出来，而不是立即失败。注意每种状态的 slot——包括 `FAILED`——在 release 之前都占着容量。

## 多版本路由

有版本概念的 driver 会声明它支持的模式——MySQL driver 声明 `8.*` 和 `9.*`——每个已注册实例带着自己的具体版本。内置栈注册了两个 MySQL 实例 `mysql-8` 和 `mysql-9`，所以 spec 里写 `version: "8.4"` 只会路由到 `mysql-8`，`version: "9.1"` 只会路由到 `mysql-9`；不写 `version` 则由放置在该 category 全部健康实例里挑。driver 不支持的版本串在 acquire 时直接拒掉：`400 SLOT-1011`。

## 接下来

左右放置的 spec 字段（`requestedCredentials`、`version`、`precreateResource`）详见 [spec 与凭证](specs-credentials.zh.md)；放置之后 slot 的经历见 [slot 与生命周期](slots-lifecycle.zh.md)。
