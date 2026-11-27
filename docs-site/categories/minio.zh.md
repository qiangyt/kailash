---
tags: [category]
---

# MinIO

`minio` slot = 共享 MinIO 实例上的严格一个桶，靠凭证组做权限隔离：acquire 交付组的 AK/SK 凭证对，其 canned policy 显式枚举组内每个桶的 ARN——不用通配符，权限边界 = 组边界。本插件是 `requestedCredentials` / `precreateResource` 通用契约的参照实现。本页是该 category 的手册。

## spec 字段

`MinioSlotSpec` 的 category 专属字段：

| 字段 | 类型 | 必填 | 默认 | 含义 |
| --- | --- | --- | --- | --- |
| `bucket` | string | 是 | — | 桶名后缀；全桶名为 `kg-<组hex>-<bucket>`（`<组hex>` = 该凭证组随机派生的 8 个十六进制字符）。构造即校验：只允许小写字母/数字/连字符，长度 1–51（`kg-<8hex>-` 前缀占掉 S3 63 字符上限里的 12 个），不以连字符开头/结尾。 |
| `seed` | object | 否 | `null` | provision 时灌进本 slot 桶的对象，见下方 [seed 字段](#seed-fields)。 |

基类 spec 字段同样适用：`callerApp`、`callerRun`、`timeoutSeconds` 是所有 category 必填；可选的引擎级字段 `requestedCredentials`、`precreateResource`、`version` 的通用语义见 [spec 与凭证](../concepts/specs-credentials.zh.md)。这三个字段在 MinIO 下的具体行为：

- `requestedCredentials`——支持。同一凭证组的 slot 共享一对 AK/SK（你指定的组 username，或新组的 `ku-<8hex>`）、一个 canned policy（`kp-<8hex>`）和一个桶名前缀（`kg-<8hex>-`）。每次 acquire/release 都会把 policy 重写成组内当前桶的枚举清单。**多桶拓扑 = 同一 `requestedCredentials` 多次 acquire。** 组 username 在实例上已存在（外来账号）时 `400` 拒掉。
- `precreateResource`——缺省（`null`）= **不建桶**：acquire 只交付凭证，桶由你的应用自建（或 provision 时补建，见下）。显式 `true` 在 acquire 时建桶；显式 `false` 与缺省同义。provision 灌 seed 遇到桶不存在会先幂等补建。
- `version`——driver 没有声明任何版本模式，`version` 必须为 `null`，传值即 `400`。

## seed 字段 { #seed-fields }

`MinioSeedSpec`——`seed` 对象。entries 全部灌进本 slot 的唯一桶，所以 entry 不带桶名字段：

| 字段 | 类型 | 必填 | 默认 | 含义 |
| --- | --- | --- | --- | --- |
| `entries` | object[] | 否 | `[]` | provision 时按顺序灌进桶里的对象。 |

entry 形态：

| 字段 | 类型 | 必填 | 默认 | 含义 |
| --- | --- | --- | --- | --- |
| `objectKey` | string | 是 | — | 对象 key。null 或空串被 `400` 拒掉。 |
| `content` | string（base64） | 是 | — | 对象内容字节。JSON 里是 **base64 字符串**（DTO 字段是字节数组）；如 `aGVsbG8=` 表示 `hello`。null 被 `400` 拒掉。 |
| `contentType` | string | 否 | `null` | 对象 content type；`null` 时用 client 库默认值（`application/octet-stream`）。 |

灌 seed 以 **slot 的组凭证**执行——policy 本来就允许对组内桶 `s3:*`，admin 凭证不碰你的对象。某条 entry 失败会中止 provision 并把 slot 标 `FAILED`；用 `release` 清理。

## 凭证与连接

acquire 响应里有：

- `resourceName`——全桶名，如 `kg-a1b2c3d4-main`。
- `connection`——结构化连接字段：`scheme: http` + `host`/`port`（S3 API 地址）。minio-py/minio-js 不收完整 URL——host、port 从这里取，桶名（`resourceName`）单独传。
- `urls`——`http`：实例基址——本类别唯一的键，没有带密变体（S3 客户端的 AK/SK 走参数，不进 URL）：

  ```text
  http://<your-host>:19000
  ```
- `credentials`——`username` + `password` 即组的 access key / secret key（独立 slot 是 `ku-<8hex>`，组内 slot 是你的组 username）。绝不是实例 root 账号。
- `status`、`expiresAt`——常规的 slot 账目字段。

用任意 S3 client 配 AK/SK 连接，注意 **必须开 path-style 寻址**（`forcePathStyle: true`——否则桶名会被拼进主机名）——比如 `mc`：

```bash
mc alias set slot http://<your-host>:19000 <accessKey> <secretKey>
mc ls slot/kg-a1b2c3d4-main
```

## 最小例子

acquire 时内联 seed——一次调用直接到 `PROVISIONED`：

```bash
curl -sS -u <user>:<password> -X POST http://<your-host>:18080/api/slots \
  -H 'Content-Type: application/json' \
  --data @- <<'JSON'
{"spec":{"category":"minio","bucket":"main","callerApp":"my-suite","callerRun":"run-001","timeoutSeconds":900,
 "precreateResource":true,
 "seed":{"entries":[{"objectKey":"seed/hello.txt","content":"aGVsbG8=","contentType":"text/plain"}]}}}
JSON
```

响应 `200`（值有省略）：

```json
{
  "slotId": "slot-V1StGXR8-Z5jdHi6B-myT",
  "category": "minio",
  "resourceName": "kg-a1b2c3d4-main",
  "connection": {
    "category": "minio", "scheme": "http",
    "host": "<your-host>", "port": 19000
  },
  "urls": { "http": "http://<your-host>:19000" },
  "credentials": { "username": "ku-a1b2c3d4", "password": "..." },
  "status": "PROVISIONED",
  "expiresAt": "2027-01-01T12:15:00Z"
}
```

用完释放：

```bash
curl -sS -u <user>:<password> -X DELETE \
  'http://<your-host>:18080/api/slots/slot-V1StGXR8-Z5jdHi6B-myT'
```

## 注意事项 { #notes }

- **严格单 slot 单桶。** 要五个桶共用一套登录？用同一个 `requestedCredentials` acquire 五个 slot——共享 policy 的 ARN 清单随每次 acquire 增长、随每次 release 收缩。
- **不建桶也能正常过**：`precreateResource` 缺省下，桶一直没建的 slot 打快照得到的是**空快照**（正常 ref、零对象、不报错）。
- **快照**抓每个对象**当前版本**的完整观测态——内容字节、content type、用户元数据（`x-amz-meta-*`）和对象标签；restore 会先补建缺失的桶、清空桶，再把对象连同元数据与标签一并灌回。快照面只含对象本身：版本化桶的非当前版本不采集，桶配置（versioning/lifecycle/quota）不属快照面——归 acquire/spec 面。快照同时可当**模板**用：acquire 带 `snapshotId` 即从模板刻出一个新桶，对象与元数据原样恢复（同桶回滚与跨桶分发共享同一实现；分发目标是新建空桶，清场步在那里天然 no-op）。payload 上限 `kailash.plugin.minio.snapshot-max-bytes`（缺省 512 MB，元数据与标签计入上限）——超限直接失败，不截断。见[快照](../concepts/snapshots.zh.md)。
- **release** 会清空并删除桶，再把组 policy 重写为不含该桶；组的最后一个 slot 释放时连组 user 和 policy 一起删——实例上不留任何东西。
- **容量**：单实例桶数上限缺省 100（driver 护栏 `kailash.plugin.minio.max-capacity`）。
