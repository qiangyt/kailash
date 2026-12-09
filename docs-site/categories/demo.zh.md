---
tags: [category]
---

# Demo

`demo` slot = 数据面 agent 自己内存里的几条字符串——没有容器、没有网络资源、没有凭证。它存在有两个理由：① 引擎的**零容器回归器**（完整 slot 生命周期——acquire、provision、快照、restore、release——对着一台内存状态机跑）；② **第三方插件开发的参照模板**：`SlotDriver` SPI 的每个方法在这里都有最小正确实现。想学插件开发，先读这个插件的源码；Plugin Development 章会带着你走一遍。

## spec 字段

`DemoSlotSpec` 的 category 专属字段：

| 字段 | 类型 | 必填 | 默认 | 含义 |
| --- | --- | --- | --- | --- |
| `label` | string | 否 | `null` | 随 spec 携带的自由标签。driver 不对它做任何动作——它的存在是为了示范「category 专属的透传字段」长什么样。 |
| `seed` | object | 否 | 空 | provision 时追加进 slot 内存列表的字符串条目，见下方 [seed 字段](#seed-fields)。 |

基类 spec 字段同样适用：`callerApp`、`callerRun`、`timeoutSeconds` 是所有 category 必填——见 [spec 与凭证](../concepts/specs-credentials.zh.md)。三个可选引擎级字段在这里刻意受限：

- `requestedCredentials`——**不支持**：任何非 null 值直接 `400`。内存列表没有凭证，不存在共享模型。
- `precreateResource`——**不支持**：没有资源实体可建（「资源」就是内存里的几条 entry），所以任何非 null 值（`true` 或 `false`）都是 `400`。只有缺省（`null`）被接受。
- `version`——driver 没有声明任何版本模式，所以 `version` 必须是 `null`；传任何值都是 `400`。

## seed 字段 { #seed-fields }

`DemoSeedSpec`——`seed` 对象：

| 字段 | 类型 | 必填 | 默认 | 含义 |
| --- | --- | --- | --- | --- |
| `entries` | string[] | 否 | `[]` | 按顺序追加进 slot 内存列表的字符串条目。`null` 元素被拒，报错带下标。 |

## 凭证与连接

acquire 响应里有：

- `resourceName`——`demo-<slotId>`——占位名；没有真实资源可命名。
- `connection`——三个基础字段（`scheme`/`host`/`port`）全为 `null`——slot 背后没有网络资源。
- `urls`——空对象；没有东西可连。
- `credentials`——`null`。
- `status`、`expiresAt`——常规的 slot 账目字段；TTL 和超时清扫的行为与任何其他 category 完全一致。

没有东西可连——demo 的意义就是生命周期 API 本身：acquire、灌 seed、快照、restore、探测、release。

## 最小例子

带 label 和内联 seed acquire——一次调用直接到 `PROVISIONED`：

```bash
curl -sS -u <user>:<password> -X POST http://<your-host>:48080/api/slots \
  -H 'Content-Type: application/json' \
  --data @- <<'JSON'
{"spec":{"category":"demo","label":"hello","callerApp":"my-suite","callerRun":"run-001","timeoutSeconds":900,
 "seed":{"entries":["alpha","beta"]}}}
JSON
```

响应 `200`（值有省略）：

```json
{
  "slotId": "slot-V1StGXR8-Z5jdHi6B-myT",
  "category": "demo",
  "resourceName": "demo-slot-V1StGXR8-Z5jdHi6B-myT",
  "connection": { "category": "demo", "scheme": null, "host": null, "port": null },
  "urls": {},
  "credentials": null,
  "status": "PROVISIONED",
  "expiresAt": "2027-01-01T12:15:00Z"
}
```

把生命周期走一遍——快照、restore、删除、释放：

```bash
# 抓当前 entries
curl -sS -u <user>:<password> -X POST \
  http://<your-host>:48080/api/slots/slot-V1StGXR8-Z5jdHi6B-myT/snapshot

# 把 entries 回滚到快照时刻
curl -sS -u <user>:<password> -X POST \
  http://<your-host>:48080/api/snapshots/snap-k7Fj3KcYx0mQ9pL2wN8aB/restore

# 删除快照（默认快照随源 slot 删除；要跨 release 保留须设 autoDeleteOnRelease:false）
curl -sS -u <user>:<password> -X DELETE \
  http://<your-host>:48080/api/snapshots/snap-k7Fj3KcYx0mQ9pL2wN8aB

# 释放 slot
curl -sS -u <user>:<password> -X DELETE \
  'http://<your-host>:48080/api/slots/slot-V1StGXR8-Z5jdHi6B-myT'
```

## 注意事项 { #notes }

- **instance-mode 是实际生效形态**（agent-only 拓扑）：一切 acquire 都落在已注册实例上，demo 也不例外——没有申报 demo 实例时 acquire 报 `503 SLOT-1010`。给 agent 侧 demo driver 开 `kailash.plugin.demo.instance-mode=true`，并在它的 `agent.yml` 里申报一个 demo 实例（full 参考栈申报 `demo-1`、`capacity: 1`——endpoint 只服务实例级 TCP 健康探测，背后没有容器）。配合 driver 的 `maxCapacity()=1` 语义，一台申报实例就是零容器的独占容量控制——这正是这个开关要验证的东西。
- **默认关闭**：产品出厂时 demo 是 disabled（`kailash.plugin.demo.enabled` 缺省 `false`）；仓库自带的参考 Compose 栈在编排层显式开启了它。你自己的部署里，可用配置开启（`kailash.plugin.demo.enabled=true`），或运行期热切换 `POST /api/categories/demo/enable`（ROOT 权限——见[认证与归属](../concepts/auth-ownership.zh.md)）；disabled 时 acquire 报 `400 SLOT-1008`（`CATEGORY_DISABLED`）。
- **快照也在内存里**：snapshot 把 slot 的 entries 深拷进 driver 侧的内存 map。与 payload 落盘的数据插件不同，demo 快照**挺不过 agent 重启**——restore 一个 driver 已不持有的引用会以 `400`（`snapshot does not exist`）失败。通用模型见[快照](../concepts/snapshots.zh.md)。
- **探测结果恒定**：健康恒 `UP`（没有可坏的东西），日志返回空页，统计报当前条目数。
- **release 清空 entries**——内存壳的清理是幂等的，所以 TTL 清扫和 release 的行为与真实 category 完全一致。
