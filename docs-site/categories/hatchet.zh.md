---
tags: [category]
---

# Hatchet

`hatchet` slot = 共享 Hatchet 工作流引擎实例上的一个租户，配一个专属 API token：acquire 建租户、铸一个租户范围的 token，把 gRPC 地址、REST 管理面地址和 token 一起给你。workflow 定义不归 kailash 管——你的 worker 拿 token 自己注册，跟直连任何 Hatchet 实例一模一样。本页是该 category 的手册。

## spec 字段

`HatchetSlotSpec` **没有 category 专属字段**——整个 spec 就是 `{"category": "hatchet"}` 加基类字段。也没有 `seed`：结构（workflow 定义）由 client worker 注册，不经 kailash 灌入；租户 slug（`kailash-slot-<slotId>`）由服务端派生，不开放 client 指定。

基类 spec 字段同样适用：`callerApp`、`callerRun`、`timeoutSeconds` 是所有 category 必填——见 [spec 与凭证](../concepts/specs-credentials.zh.md)。三个可选引擎级字段在本插件受限：

- `requestedCredentials`——**不支持**：任何非 null 值都 fail-fast 报 `400`。每个 hatchet slot 都是独立租户配独立 token，没有共享模型。
- `precreateResource`——acquire 恒建租户（`null` 和 `true` 等价——租户就是给应用直接消费的）；显式 `false` 被 `400` 拒掉。
- `version`——driver 没有声明任何版本模式，`version` 必须为 `null`，传值即 `400`。

## 凭证与连接

acquire 响应里有：

- `resourceName`——租户 UUID（不是 slug）。
- `connection`——结构化连接字段：`host`/`port`，`scheme` 恒为 `null`（裸 gRPC 地址没有 URL scheme），外加 `managementUrl`（REST 地址，如 `http://<your-host>:48888`；实例没注册时为 `null`）。REST 端口与 gRPC 端口相互独立——别试图从一个推另一个。
- `urls`——`grpc`：裸 `host:port`——本类别唯一的键，没有带密变体（token 是凭证参数，不进 URL）：

  ```text
  <your-host>:47077
  ```
- `credentials`——只有 `token`（`username`/`password` 为 `null`）：acquire 时铸的租户范围 token。
- `status`、`expiresAt`——常规的 slot 账目字段。

两种接法：

- **worker 和 SDK client** 连 `urls.grpc`（gRPC）带 token——Hatchet 标准环境变量 `HATCHET_CLIENT_HOST_PORT` + `HATCHET_CLIENT_TOKEN` 就够。
- **REST 调用** 走 `connection.managementUrl`，带 `Authorization: Bearer <token>`。租户级端点的路径里带租户 id（`/api/v1/tenants/{tenant}/...`）——租户 id 就是 `resourceName`。

## 最小例子

```bash
curl -sS -u <user>:<password> -X POST http://<your-host>:48080/api/slots \
  -H 'Content-Type: application/json' \
  --data @- <<'JSON'
{"spec":{"category":"hatchet","callerApp":"my-suite","callerRun":"run-001","timeoutSeconds":900}}
JSON
```

响应 `200`（值有省略）：

```json
{
  "slotId": "slot-V1StGXR8-Z5jdHi6B-myT",
  "category": "hatchet",
  "resourceName": "7f3d9c2e-1a2b-4c5d-8e9f-0a1b2c3d4e5f",
  "connection": {
    "category": "hatchet", "scheme": null,
    "host": "<your-host>", "port": 47077,
    "managementUrl": "http://<your-host>:48888"
  },
  "urls": { "grpc": "<your-host>:47077" },
  "credentials": { "token": "..." },
  "status": "ALLOCATED",
  "expiresAt": "2027-01-01T12:15:00Z"
}
```

配合任意 Hatchet SDK 使用：

```bash
export HATCHET_CLIENT_HOST_PORT='<your-host>:47077'
export HATCHET_CLIENT_TOKEN='<token>'
# 照常注册 worker、触发 workflow——全部落在你的租户里
```

用完释放——撤销 token 记录并软删租户，slug 立即释放：

```bash
curl -sS -u <user>:<password> -X DELETE \
  'http://<your-host>:48080/api/slots/slot-V1StGXR8-Z5jdHi6B-myT'
```

## 快照与恢复

hatchet 的快照是**回滚重置**，不是数据拷贝。`POST /api/slots/{slotId}/snapshot` 记录租户命名实体（cron、scheduled run、rate limit）的标识；restore 取消在飞的 run、删掉快照之后新建的实体，基线里的保留不动。run 历史是只加的，永远不碰。通用机制见[快照](../concepts/snapshots.zh.md)。

基线里只有标识、没有内容，所以 hatchet 快照没法给新租户打底——没东西可灌。模板分发因此**设计上不支持**：acquire 带 hatchet 的 `snapshotId` 会报 `501 SLOT-1020`（`kailash.snapshot.template_distribution_unsupported`），而不是静默拿到一个空租户。真复制——采集完整实体定义、在新租户重建——属于未来可能的方向，当前不具备该能力。

## 注意事项 { #notes }

- **deprovision 只有一条路径**：release 撤销该租户的 token 记录，再经引擎的 `DELETE /api/v1/tenants/{tenant}` API 软删租户——slug 立即释放可复用。物理数据由 reap job 在宽限期后清理。已签发的 JWT 在个别读端点可能仍可用，不能把 release 当作 token 立即失效。
- **首任务延迟已预付**：建完租户后调度侧在 acquire 阶段就完成预置，所以首个 workflow 一般几秒内起跑，而不是几十秒。
- **容量**：单实例租户上限缺省 20（driver 护栏 `kailash.plugin.hatchet.max-capacity`）。
