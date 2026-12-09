---
tags: [guide]
---

# MCP 服务端

kailash 内嵌了一个 [MCP](https://modelcontextprotocol.io) 服务器（streamable HTTP 传输）——
与 REST API 完全相同的 16 个工具，ZCode、Claude、Codex 以及任何会说 streamable HTTP 的
MCP 客户端都能调。

## 连接 { #connect }

- **URL**：`http://<kailash-host>:<port>/api/mcp`（本地栈就是
  `http://127.0.0.1:48080/api/mcp`）
- **认证**：HTTP **Basic**——用你自己的 kailash 账号（工具以*你*的身份执行；归属规则
  照常生效）
- **Accept**：每个请求都要带 `Accept: application/json, text/event-stream`（MCP
  streamable-HTTP 规范的要求；主流客户端默认就会带）

典型的客户端配置就是 URL 加一个 `Authorization: Basic <base64(user:password)>` 头——
载体长什么样，看你所用客户端的 MCP 配置文档。

## 无会话设计 { #stateless-by-design }

MCP 端点在服务端**不保存任何会话状态**：

| 方面 | 行为 |
|---|---|
| `Mcp-Session-Id` | 从不签发、从不校验——过期的头（比如重启前留下的）直接被忽略 |
| kailash 重启 | 对已连接的客户端透明——不用重新握手，不会冒 "Session not found" |
| `initialize` | 幂等——每次调用都返回完整结果 |
| `GET /api/mcp`（服务端推送流） | `405`——kailash 从不推送服务端主动发起的消息 |
| `DELETE /api/mcp`（关闭会话） | `405`——没有会话可关 |
| `logging/setLevel` | 不支持（那是按会话生效的能力，kailash 从未暴露过） |

每次工具调用都是独立的、逐请求认证；不依赖任何先前的握手。

## 工具 { #tools }

工具清单与 REST API 一一对应——发现类（`list_categories`、`describe_category`）、slot
生命周期（`acquire_slot`、`release_slot`、`provision_slot`、`snapshot_slot`、
`restore_snapshot`、`delete_snapshot`），以及只读查询（`list_slots`、`get_slot_health`、`get_slot_logs`、
`get_slot_stats`、`list_snapshots`、`get_slot_history`、`search_audit_events`、
`list_instances`）。不确定某个 category 怎么 acquire 时先调 `describe_category`——它
返回 spec 字段清单和一份可直接复制的 acquire 示例。

工具级错误以 `isError: true` 的结果返回，文本载荷形如 `ERROR <code> (<messageKey>):
<message>`——错误码与 REST API 相同。

`acquire_slot` 的参数：`category` 与 `timeoutSeconds`（都必填）、`specJson`
（category 专属字段）、`callerRun`、`whenFull`（`FAIL_FAST`/`WAIT`）、
`snapshotId`（模板流程）、`idempotencyKey`（可选）——只要超时后可能重试
acquire 就把键带上：同键 + 原样 spec 重发返回既有 slot 而不是建第二个，
slot 释放后键随之释放可复用。见[幂等 acquire](../concepts/slots-lifecycle.zh.md#idempotent-acquire)。

## 排障 { #troubleshooting }

- **每次调用都 401**：Basic 凭证错了或过期了——重新生成那个头。
- **400 提到 "Accept"**：你的客户端只发了一个 Accept 值——必须同时带
  `application/json` 和 `text/event-stream`。
- **所有工具都够不着**：kailash 栈没在跑——查 `GET /actuator/health`。
- **"Session not found"**：不会发生——端点是无会话的；连通性问题按「栈没在跑」排查。
