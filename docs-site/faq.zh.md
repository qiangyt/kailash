---
tags: [faq]
---

# FAQ

kailash 日常使用中最常撞上的报错与意外，按「症状」组织：每条都是**你看到什么 → 为什么 → 怎么处置**，附可直接照抄的命令。答案背后的概念在[概念章](concepts/slots-lifecycle.zh.md)与[运维章](administration/compose-stack.zh.md)；端点全表在 [API 参考](api-reference.zh.md)。

所有示例都假设 API 在 `http://<your-host>:18080`、走 Basic 认证——换成你实例的 host/端口和自己的凭证即可。

## acquire 报 400：校验失败 { #acquire-fails-with-400-validation-failed }

**你看到：** `POST /api/slots` 答 `400`，message key 是 `wxcount.validation.failed`；或 `400` + `KAILASH-4001`（`kailash.invalid_argument`）。

**原因：** spec 没过 bean 校验或边界检查。最容易踩的两条字段规则：

- `timeoutSeconds` 在所有 category 上都**必填**。缺 → `400 wxcount.validation.failed`；`0`、负数、超过服务端上限（`kailash.slot.max-timeout`，缺省 **1h**）→ `400 kailash.invalid_argument`。没有「永不过期」这个取值。
- `callerApp` 与 `callerRun` 必填（各 ≤64 字符）——它们是审计追溯的维度。

**处置：** 对照该 category 的字段清单复查 spec（[Categories 章](categories/postgresql.zh.md)每个 category 一页，字段约束都在）。报错消息会指明被拒的字段。

```bash
curl -sS -u <user>:<password> -X POST http://<your-host>:18080/api/slots \
  -H 'Content-Type: application/json' \
  -d '{"spec":{"category":"redis","callerApp":"my-app","callerRun":"run-1","timeoutSeconds":600}}'
```

## acquire（或 release/provision/snapshot）报 409 SLOT_TRANSITIONAL { #acquire-or-releaseprovisionsnapshot-fails-with-409-slot_transitional }

**你看到：** 对刚碰过的 slot 做操作，答 `409` + code `SLOT-1017`（`kailash.slot.transitional`）。

**原因：** 该 slot 处于过渡态（`ALLOCATING`、`PROVISIONING`、`RELEASING`、`SNAPSHOTTING` 或 `RESTORING`）——另一个操作的 driver IO（建资源、灌 seed、清资源）正在进行，API 拒绝穿插。刻意与之相似的 `409 SLOT-1002` 正相反：状态冲突，**不会**自愈。

**处置：** 稍等片刻原样重试——`SLOT-1017` 的语义就是*稍后重试*，在途操作结束后自愈。测试里撞上就退避重试，别直接判失败。细节：[slot 与生命周期](concepts/slots-lifecycle.zh.md#why-you-sometimes-get-409-slot_transitional)。

**release** 在放弃前已内置短重试：force-drop 释放先等过渡态窗口结束（最多 `kailash.slot.claim-retry-attempts` × `claim-retry-backoff`，缺省 3 × 5s）让对手操作提交，窗口结束后仍处过渡态才答 `409`——release 上见到 `409` 说明窗口真的卡住了，查 `GET /api/slots/{id}` 与服务端日志。

## acquire 报 400 SLOT-1008 CATEGORY_DISABLED { #acquire-fails-with-400-slot-1008-category_disabled }

**你看到：** `400` + code `SLOT-1008`（`kailash.slot.category_disabled`），而 `GET /api/categories` 里明明列着这个 category。

**原因：** category 存在但被禁用。所有 category 出盒都是 disabled；常见部署会显式启用其中大多数，但有几个（如 `demo`、`mysql`、`chrome`）不开热开关就一直关着。disabled 的 category 仍然可见、实例照常注册——只有 acquire 被门控。

**处置：** 先 enable（要 ROOT）再 acquire：

```bash
curl -sS -u <user>:<password> -X POST \
  http://<your-host>:18080/api/categories/mysql/enable
```

开关语义与栈的出盒默认值：[实例与开关](administration/instances-and-enablement.zh.md#category-enablement-the-hot-switch)。

## acquire 报 503：实例 DOWN 或满容 { #acquire-fails-with-503-instance-down-or-out-of-capacity }

**你看到：** `503` + code `SLOT-1010`（`no_available_instance`）或 `SLOT-1015`（`no_capacity`）。

**原因：** 放置层找不到候选。`SLOT-1010` 是该 category（请求了 version 时还带上版本）没有健康的已注册实例；`SLOT-1015` 是有健康实例但全满。常见根因是实例被标了 **DOWN**：后台探测每 `kailash.pool.probe-interval`（缺省 **10s**）跑一轮，**连续失败 `kailash.pool.probe-failure-threshold` 次（缺省 3）**才把实例移出放置候选——单次瞬时失败不会；重启过或搬过家的资源在探测连续看不着它之后才是 DOWN（缺省约 30s），恢复进池是自动的（探测一成功立即翻回）。

**处置：** 先看实例与健康状态：

```bash
curl -sS -u <user>:<password> http://<your-host>:18080/api/categories/redis/instances
```

- 实例 `healthy: false` → 确认该资源在其注册 endpoint 上真的可达；探测再次成功会自动翻回健康。若地址或凭证已永久变更，重新注册（PUT 是 upsert 语义）。
- 健康但满容 → 腾 slot（见[下下条](#slots-left-over-after-a-crashed-or-killed-test-run)）或注册更多实例。

放置与健康探测的深入讲解：[实例池与放置](concepts/instances-placement.zh.md#health-probing)。

## 测试崩掉/被杀后留下残留 slot { #slots-left-over-after-a-crashed-or-killed-test-run }

**你看到：** `GET /api/slots` 里挂着旧运行留下的 slot——没人会再 release 它们，在 TTL 到期前一直占着。

**原因：** 测试进程没来得及 release 就死了。slot 的元数据活得比进程久（这正是 TTL 兜底的意义），所以残留会带着凭证待在那里，直到 sweeper 回收。

**处置：** 按你这次运行的 callerApp/callerRun 标签列出，逐个 release。绝不碰仍在跑的那一轮的 slot——归属隔离对别人的 slot 回 403 就是为了这个。

```bash
curl -sS -u <user>:<password> \
  'http://<your-host>:18080/api/slots?callerApp=my-app&callerRun=run-42&size=100'

curl -sS -u <user>:<password> -X DELETE \
  'http://<your-host>:18080/api/slots/slot-V1StGXR8-Z5jdHi6B-myT?forceDrop=true'
```

`forceDrop=true` 会连底层资源一起 deprovision，基础设施侧不留任何东西。想还原某个 slot 经历过什么，读它的审计轨迹：`GET /api/slots/{slotId}/history`。

## Connection refused { #connection-refused }

**你看到：** curl 或 client 立即失败，报 `Connection refused`（端口上没有任何东西在听）。

**原因：** kailash 栈没在跑，或你连错了 host/端口。这是网络层的拒绝——请求根本没到 API。

**处置：**

1. 先探匿名健康端点：

   ```bash
   curl -sS http://<your-host>:18080/actuator/health
   ```

   答 `{"status":"UP",...}` 说明 API 活着，是你 client 配置错了；同样 refused 说明栈没起。

2. 核对你的消费方配置——仓里 `.env` / `.env.local` 的 `KAILASH_HOST` 与 `KAILASH_API_PORT`——是否与实例运维方发布的值一致。缺省端口布局见[部署自己的实例](getting-started/deploy-your-own.zh.md#ports)。
3. 栈没起 → 找运维方启动（compose up；见[部署自己的实例](getting-started/deploy-your-own.zh.md)）。服务端没起这件事，client 侧无解。

## slot 用到一半消失了（TTL 与 sweeper） { #your-slot-vanished-mid-test-ttl-and-the-sweeper }

**你看到：** 几分钟前还好好的 slot 没了：release 答 `404`，它的资源不存在了，或（Chrome relay 场景）握手答 `410 SLOT-1016`。

**原因：** 每个 slot 都有死期——acquire 受理时刻加上它的 `timeoutSeconds`。后台 sweeper 每 `kailash.slot.scan-interval`（缺省 **60s**）扫一轮，对到期 slot 执行完整 release（吊销凭证、deprovision 资源、删行）。在服务端看来什么都没坏：是 slot 活过了它的 TTL。

**处置：** `timeoutSeconds` 按这次 acquire 的实际所需给——不要一刀切给个巨大值，也不要无脑顶到 1h 上限。TTL 是兜底不是计划：测试做完主动 release；长场景跑过了死期就重新 acquire 换新 slot。如果整套测试的 slot 总是提前死，查一下是不是有复制粘贴来的 TTL 和它的实际使用阶段对不上。

TTL 与 sweeper 的完整模型：[slot 与生命周期](concepts/slots-lifecycle.zh.md#ttl-every-slot-has-a-deadline)。

## 还是没解决？ { #still-stuck }

- [API 参考](api-reference.zh.md)——全部端点、权限与错误码。
- [指南章](guides/pytest-fixtures.zh.md)——按任务走的教程（pytest、JUnit、凭证组、快照、Chrome 隧道、Web 界面）。
- [部署自己的实例](getting-started/deploy-your-own.zh.md)——起一套栈并运维它。
