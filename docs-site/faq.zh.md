---
tags: [faq]
---

# FAQ

kailash 日常使用中最常撞上的报错与意外，按「症状」组织：每条都是**你看到什么 → 为什么 → 怎么处置**，附可直接照抄的命令。答案背后的概念在[概念章](concepts/slots-lifecycle.zh.md)与[运维章](administration/compose-stack.zh.md)；端点全表在 [API 参考](api-reference.zh.md)。

所有示例都假设 API 在 `http://<your-host>:48080`、走 Basic 认证——换成你实例的 host/端口和自己的凭证即可。

## acquire 报 400：校验失败 { #acquire-fails-with-400-validation-failed }

**你看到：** `POST /api/slots` 答 `400`，message key 是 `wxcount.validation.failed`；或 `400` + `KAILASH-4001`（`kailash.invalid_argument`）。

**原因：** spec 没过 bean 校验或边界检查。最容易踩的两条字段规则：

- `timeoutSeconds` 在所有 category 上都**必填**。缺 → `400 wxcount.validation.failed`；`0`、负数、超过服务端上限（`kailash.slot.max-timeout`，缺省 **1h**）→ `400 SLOT-1025`（`kailash.slot.spec_field_invalid`）。没有「永不过期」这个取值。
- `version` 可选。传了就必须匹配 category 支持的版本；无版本概念的 category 则必须省略。给无版本概念的 category 传版本、或传支持清单之外的版本 → `400 SLOT-1025`（`kailash.slot.spec_field_invalid`）。不传表示不做版本过滤。
- `callerApp` 与 `callerRun` 必填（各 ≤64 字符）——它们是审计追溯的维度。

**处置：** 对照该 category 的字段清单复查 spec（[Categories 章](categories/postgresql.zh.md)每个 category 一页，字段约束都在）。报错消息会指明被拒的字段。

```bash
curl -sS -u <user>:<password> -X POST http://<your-host>:48080/api/slots \
  -H 'Content-Type: application/json' \
  -d '{"spec":{"category":"redis","callerApp":"my-app","callerRun":"run-1","timeoutSeconds":600}}'
```

## acquire（或 release/provision/snapshot）报 409 SLOT_TRANSITIONAL { #acquire-or-releaseprovisionsnapshot-fails-with-409-slot_transitional }

**你看到：** 对刚碰过的 slot 做操作，答 `409` + code `SLOT-1017`（`kailash.slot.transitional`）。

**原因：** 该 slot 处于过渡态（`ALLOCATING`、`PROVISIONING`、`RELEASING`、`SNAPSHOTTING` 或 `RESTORING`）——另一个操作的 driver IO（建资源、灌 seed、清资源）正在进行，API 拒绝穿插。刻意与之相似的 `409 SLOT-1002` 正相反：状态冲突，**不会**自愈。

**处置：** 稍等片刻原样重试——`SLOT-1017` 的语义就是*稍后重试*，在途操作结束后自愈。测试里撞上就退避重试，别直接判失败。若这个 409 来自带了 `idempotencyKey` 的 acquire，说明键绑定的 slot 上还有一次获取在飞——键不变、原样重发即可；等待上界就是那次在飞窗口（裸 acquire ≤ 60s，带 `snapshotId` ≤ 30min，引擎崩溃后 ≤ 12min）。细节：[slot 与生命周期](concepts/slots-lifecycle.zh.md#why-you-sometimes-get-409-slot_transitional)与[幂等 acquire](concepts/slots-lifecycle.zh.md#idempotent-acquire)。

**release** 在放弃前已内置短重试：release 先等过渡态窗口结束（最多 `kailash.slot.claim-retry-attempts` × `claim-retry-backoff`，缺省 3 × 5s）让对手操作提交，窗口结束后仍处过渡态才答 `409`——release 上见到 `409` 说明窗口真的卡住了，用 `GET /api/slots` 列表按 `q`、`callerApp` 或 `callerRun` 找，或直接看服务端日志。没有按 id 查单个 slot 的 GET 端点。

## acquire 超时了，重发会多建一个 slot 吗？ { #my-acquire-timed-out-will-resending-it-create-a-second-slot }

**你看到：** acquire 调用撞上客户端超时（服务端 driver 可能还在建资源），你想重试——但不想重试出一个重复 slot、一直泄漏到 TTL 到期。

**原因：** 没有保护时服务端分不清重试与新获取——第一次请求实际已成功、重发随后到达时，会建出第二个 slot，带自己的凭证与 TTL。

**处置：** 从一开始 acquire 就带上 `idempotencyKey`，超时后原样重发即可。键绑定的 slot 还活着时，重发返回既有 slot 而不是建第二个；你能撞上的每个分支都会告诉你下一步做什么（在飞 `409` → 退避重发；已过期 `410` → 等键释放；参数不一致 `400` → 逐字重发、换键、或先 release）：

```bash
curl -sS -u <user>:<password> -X POST http://<your-host>:48080/api/slots \
  -H 'Content-Type: application/json' \
  -d '{"spec":{"category":"redis","callerApp":"my-app","callerRun":"run-1","timeoutSeconds":600},"idempotencyKey":"run-1:redis-main"}'
```

一次获取一个键（`callerRun + ":" + 资源角色` 是个好拼法）；不同 category 的键天然独立、可共用。完整语义：[幂等 acquire](concepts/slots-lifecycle.zh.md#idempotent-acquire)。

## acquire 报 400 SLOT-1008 CATEGORY_DISABLED { #acquire-fails-with-400-slot-1008-category_disabled }

**你看到：** `400` + code `SLOT-1008`（`kailash.slot.category_disabled`），而 `GET /api/categories` 里明明列着这个 category。

**原因：** category 存在但被禁用。所有 category 缺省都是 disabled；部署时启用需要的那几个（仓库自带的 full 参考栈起栈即全量启用）。disabled 的 category 仍然可见、实例照常注册——只有 acquire 被门控。

**处置：** 先 enable（要 ROOT）再 acquire：

```bash
curl -sS -u <user>:<password> -X POST \
  http://<your-host>:48080/api/categories/mysql/enable
```

开关语义与栈的缺省状态：[实例与开关](administration/instances-and-enablement.zh.md#category-enablement-the-hot-switch)。

## acquire 报 503：实例 DOWN 或满容 { #acquire-fails-with-503-instance-down-or-out-of-capacity }

**你看到：** `503` + code `SLOT-1010`（`no_available_instance`）或 `SLOT-1015`（`no_capacity`）。

**原因：** 放置层找不到候选。`SLOT-1010` 是该 category（请求了 version 时还带上版本）没有健康的已注册实例——一个实例都没申报时也是它；`SLOT-1015` 是有健康实例但全满。常见根因是实例被标了 **DOWN**：健康值来自归属 agent——它按心跳节拍（缺省 **10s**）探测自己的实例并上报实测值——重启过或搬过家的资源在下一拍上报（约 10s）即翻 `healthy: false`，恢复进池是自动的（下一拍健康上报立即翻回）。若整个 agent 掉线（WebSocket 断开），其名下实例全部标 DOWN，直到它重连重新注册。

**处置：** 先看实例与健康状态：

```bash
curl -sS -u <user>:<password> http://<your-host>:48080/api/categories/redis/instances
```

- 实例 `healthy: false` → 确认该资源在其申报 endpoint 上真的可达；agent 的探测再次成功会自动翻回健康。若地址或凭证已永久变更，改 agent 的 `agent.yml` 后重启 agent（注册是 upsert 语义）。
- 健康但满容 → 腾 slot（见[下下条](#slots-left-over-after-a-crashed-or-killed-test-run)）或在 agent 清单里申报更多实例。

放置与健康探测的深入讲解：[实例池与放置](concepts/instances-placement.zh.md#health-probing)。

## 测试崩掉/被杀后留下残留 slot { #slots-left-over-after-a-crashed-or-killed-test-run }

**你看到：** `GET /api/slots` 里挂着旧运行留下的 slot——没人会再 release 它们，在 TTL 到期前一直占着。

**原因：** 测试进程没来得及 release 就死了。slot 的元数据活得比进程久（这正是 TTL 兜底的意义），所以残留会带着凭证待在那里，直到 sweeper 回收。

**处置：** 按你这次运行的 callerApp/callerRun 标签列出，逐个 release。绝不碰仍在跑的那一轮的 slot——归属隔离对别人的 slot 回 403 就是为了这个。

```bash
curl -sS -u <user>:<password> \
  'http://<your-host>:48080/api/slots?callerApp=my-app&callerRun=run-42&size=100'

curl -sS -u <user>:<password> -X DELETE \
  'http://<your-host>:48080/api/slots/slot-V1StGXR8-Z5jdHi6B-myT'
```

release 会连底层资源一起 deprovision，基础设施侧不留任何东西。想还原某个 slot 经历过什么，读它的审计轨迹：`GET /api/slots/{slotId}/history`。

## 想让 slot 的数据活过 release { #keep-a-slots-data-past-release }

**你看到：** 你想让数据（schema 内容、key、对象……）在 slot 释放后继续存在，但 release 总是把底层资源一起拆掉。

**原因：** release 是完整清理——行、资源、凭证一起走，没有「只删行」这条退路。

**处置：** 给 slot 打快照时带 `autoDeleteOnRelease: false`——模板快照与 slot 的日常清理解耦，能活过 release，之后还能分发到新 slot 上：

```bash
curl -sS -u <user>:<password> -X POST \
  http://<your-host>:48080/api/slots/slot-V1StGXR8-Z5jdHi6B-myT/snapshot \
  -H 'Content-Type: application/json' \
  --data '{"autoDeleteOnRelease": false}'
```

然后再 release slot。缺省值（`autoDeleteOnRelease: true`）给的是随 slot 一起消亡的基线快照——适合做逐测重置，做不了模板。模板要显式 opt-in、永远不会被自动删除、由 per-owner 配额兜底而不是过期；回收它的唯一途径是显式 `DELETE /api/snapshots/{snapshotId}`。

## EVAL 报 `ERR lua script is not registered`（redis-pinned） { #eval-fails-with-err-lua-script-is-not-registered-redis-pinned }

**你看到：** 在 `redis-pinned` slot 上，`EVAL`/`EVALSHA` 答 `ERR lua script is not registered`。

**原因：** 钉库档不改写 key，所以 proxy 无从判断任意脚本里的 `KEYS[n]` 指的是 key 还是 channel。它不猜——只放行**已登记规则**结构匹配的脚本（AST 匹配，绝不做正则）。Redisson 的加锁/解锁脚本族已预置，Redisson 用户无感；其余脚本在没有登记匹配其确切结构的规则之前一律拒绝。

**处置：** 在用 Redisson 就查版本——预置的加锁/解锁规则族覆盖 **Redisson 3.1.0 至 3.52.0**（各脚本族的分段区间见[类别页](categories/redis-pinned.zh.md#eval-is-registered-scripts-only)），区间之外的版本脚本同样被拒。否则要么让运维登记规则，要么把负载挪到 `redis-ns`（脚本可跑，有 key 名可见边界）或直连 `redis` 类别（脚本零限制，但隔离不靠服务端强制）。细节见 [Redis（钉库）](categories/redis-pinned.zh.md#eval-is-registered-scripts-only)。

## redis-ns 上的 Lua 脚本能看到什么 { #what-a-lua-script-on-redis-ns-can-see }

**你看到：** 什么也看不到——本条是你在 `redis-ns` slot 上跑脚本前该知道的诚实边界。

**原因：** 前缀隔离档会改写你命令点名的每个 key，但脚本跑在 Redis 内部，而 Redis ACL 不过滤命令的*返回结果*。所以脚本内的 `KEYS` / `SCAN` / `RANDOMKEY` / `DBSIZE` 看到的是物理 keyspace：他人 slot 的 key **名**和全库计数可枚举。其余全部封死——他人的 value（`GET`、`DUMP`）、`SORT` 间接 key、stream、channel 被后端 ACL 拒；`PUBSUB` 管理查询（`CHANNELS`、`NUMSUB`、`SHARDCHANNELS`、`SHARDNUMSUB`、`NUMPAT`）直接禁用，命令和 Lua 内一致。

**处置：** 在这一档把 key *名*当作非秘密对待（value 依然隔离）。连名字可见都不能接受就用[钉库档](categories/redis-pinned.zh.md)——那档的脚本被限制为只跑已登记规则。完整边界见 [Redis（前缀隔离）](categories/redis-ns.zh.md#the-honest-boundary-what-scripts-can-still-see)。

## Connection refused { #connection-refused }

**你看到：** curl 或 client 立即失败，报 `Connection refused`（端口上没有任何东西在听）。

**原因：** kailash 栈没在跑，或你连错了 host/端口。这是网络层的拒绝——请求根本没到 API。

**处置：**

1. 先探匿名健康端点：

   ```bash
   curl -sS http://<your-host>:48080/actuator/health
   ```

   答 `{"status":"UP",...}` 说明 API 活着，是你 client 配置错了；同样 refused 说明栈没起。

2. 核对你的客户端配置——代码里连接用的 host 和端口——是否与实例运维方发布的值一致。缺省端口布局见[部署自己的实例](getting-started/deploy-your-own.zh.md#ports)。
3. 栈没起 → 找运维方启动（compose up；见[部署自己的实例](getting-started/deploy-your-own.zh.md)）。服务端没起这件事，client 侧无解。

## slot 用到一半消失了（TTL 与 sweeper） { #your-slot-vanished-mid-test-ttl-and-the-sweeper }

**你看到：** 几分钟前还好好的 slot 没了：release 答 `404`，它的资源不存在了，或（Chrome relay 场景）握手答 `410 SLOT-1016`。

**原因：** 每个 slot 都有死期——acquire 受理时刻加上它的 `timeoutSeconds`。后台 sweeper 每 `kailash.slot.scan-interval`（缺省 **60s**）扫一轮，对到期 slot 执行完整 release（吊销凭证、deprovision 资源、删行）。在服务端看来什么都没坏：是 slot 活过了它的 TTL。

**处置：** `timeoutSeconds` 按这次 acquire 的实际所需给——不要一刀切给个巨大值，也不要无脑顶到 1h 上限。TTL 是兜底不是计划：测试做完主动 release；长场景跑过了死期就重新 acquire 换新 slot。如果整套测试的 slot 总是提前死，查一下是不是有复制粘贴来的 TTL 和它的实际使用阶段对不上。

TTL 与 sweeper 的完整模型：[slot 与生命周期](concepts/slots-lifecycle.zh.md#ttl-every-slot-has-a-deadline)。

## 404 写着 "reclaimed by the sweeper"（slot TTL 到期被回收） { #404-says-reclaimed-by-the-sweeper-slot-expired }

**你看到：** 对早先 acquire 的 slot 做操作，答 `404 SLOT-1001`，message 是 `slot not found: <id>; slot expired (TTL) and was reclaimed by the sweeper at <time>; acquire a new slot (TTL is set by acquire timeoutSeconds)`。

**原因：** slot 有 TTL（acquire 时的 `timeoutSeconds`）。到期后 sweeper 回收该 slot 并删行——后续调用答 `404 SLOT-1001`。审计轨迹里还留着 sweeper 的 RELEASE 行时，404 message 会带上回收事实——`<time>` 是 ISO-8601 UTC，取自审计行。归因分两档：上面的 TTL 文案只在回收时 slot 已过 `expiresAt` 时出现；message 是 `a release was in flight and the sweeper completed the reclaim at <time>; acquire a new slot if still needed` 则是中性档——一次卡死的在途 release 被 sweeper 对账收尾，不是 TTL 到期。纯 `slot not found: <id>`（没有 reclaimed 段）说明该 slot 从未存在、被手动 release 过、审计行已过保留期（缺省 30 天）、或审计被 ROOT 手动 purge（purge 会删 slot 的 RELEASE 行——只有 purge/export 自身留痕行豁免）。回收刚完成的极短窗口内审计行可能尚未可见，message 会短暂保持普通文案。

**处置：** 重新 acquire 一个新 slot；如果 slot 总比测试先到期，下次 acquire 调大 `timeoutSeconds`。想还原该 slot 的完整生命周期，读它的审计轨迹——owner 能查的前提是审计里还留着该 slot 的 ACQUIRE 成功行（slot 行删除后归属判定靠它）；审计行清空（过保留期或被 purge）后只有 ROOT 能查——ROOT 拿到（多半为空的）列表，原 owner 会 403：

```bash
curl -sS -u <user>:<password> \
  http://<your-host>:48080/api/slots/slot-V1StGXR8-Z5jdHi6B-myT/history
```

`timeoutSeconds` 怎么取值见[slot 用到一半消失了](#your-slot-vanished-mid-test-ttl-and-the-sweeper)。

## 还是没解决？ { #still-stuck }

- [API 参考](api-reference.zh.md)——全部端点、权限与错误码。
- [指南章](guides/pytest-fixtures.zh.md)——按任务走的教程（pytest、JUnit、凭证组、快照、Chrome 隧道、Web 界面）。
- [部署自己的实例](getting-started/deploy-your-own.zh.md)——起一套栈并运维它。
