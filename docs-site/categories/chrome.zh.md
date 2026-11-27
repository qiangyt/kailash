---
tags: [category]
---

# Chrome

`chrome` slot = 共享无头 Chrome 实例上的一个浏览器 context：acquire 经 CDP（Chrome DevTools Protocol——Chrome 的远程控制协议）发出 `Target.createBrowserContext` 并在其中打开一个 `about:blank` 页面，你连上时 context 已就绪。你永远不直连 chrome 实例——客户端连的是 kailash 的 **CDP relay**，由它认证你、改写流量，让你只能触达自己的 context。自带 Compose 栈的 relay 由数据面 agent 承载（agent 内嵌 relay，宿主口 `18082`）；另有独立 `kailash-cdp-relay` 服务可用——给需要「桥不随控制面重启断」的部署。本页是该 category 的手册。

## spec 字段

`ChromeSlotSpec` 只有一个 category 专属字段：

| 字段 | 类型 | 必填 | 默认 | 含义 |
| --- | --- | --- | --- | --- |
| `proxyPort` | integer | 否 | `null` | 这个浏览器 context 的 SOCKS5 代理端口——经 kailash 隧道的 per-context 出口。非空时 driver 把 `socks5://<tunnel-host>:<proxyPort>` 传给 `Target.createBrowserContext`；host 部分是部署侧配置（`kailash.plugin.chrome.tunnel-host`），不由你携带。`null` = 直连。校验范围 1–65535，越界 `400`。 |

基类 spec 字段同样适用：`callerApp`、`callerRun`、`timeoutSeconds` 是所有 category 必填——见 [spec 与凭证](../concepts/specs-credentials.zh.md)。三个可选引擎级字段在这里刻意受限：

- `requestedCredentials`——**不支持**：任何非 null 值直接 `400`。浏览器 context 没有凭证语义，不存在共享模型。
- `precreateResource`——**不支持**：浏览器 context 就是 slot 本体（acquire 就是 `Target.createBrowserContext`——没有 context 就没有这个 slot），不存在「先不建」的形态；任何非 null 值（`true` 或 `false`）都是 `400`。只有缺省（`null`）被接受。
- `version`——driver 没有声明任何版本模式，所以 `version` 必须是 `null`；传任何值都是 `400`。

也没有 `seed`：`ChromeSlotSpec` 不带 seed 字段——浏览器 context 不接受初始化数据。（非空 seed 到达 driver 即契约违规，直接失败。）

## 凭证与连接

acquire 响应里有：

- `resourceName`——chrome 分配的浏览器 contextId（32 个十六进制字符）。
- `connection`——结构化连接字段：`scheme`（`http`/`https`）、`host`/`port`（**为该 slot 服务的 CDP relay**，不是 chrome 自己的端口；基址是 agent 侧配置——`KAILASH_AGENT_PUBLIC_BASE_URL`，参考栈缺省 `http://127.0.0.1:18082`，chrome 实例的 `public_base_url` 属性可逐实例覆盖——把它配成消费方实际能拨的宿主地址和端口）、`path`（`/api/slots/<slotId>/cdp`，两条 url 键都完整携带）。
- `urls`——同一 authority + path 上的两个键：`ws`（WebSocket CDP 端点——主流客户端用这个）和 `http`（调试与 HTTP 发现用——Playwright/Puppeteer/chromedp 的 HTTP 自动发现与 relay 的路径不兼容）：

  ```text
  ws://<your-host>:18082/api/slots/slot-V1StGXR8-Z5jdHi6B-myT/cdp
  ```
- `credentials`——`null`。CDP 没有凭证语义；认证改在 relay 上做，用你的 kailash 账号（见下）。
- `status`、`expiresAt`——常规的 slot 账目字段。

连接分两步：

1. **用你的 kailash 账号认证**——就是你调 API 用的那套用户名/密码，放在 WebSocket 握手的 `Authorization` 头里：`Basic base64(<user>:<password>)`，或用 `POST /api/auth/login` 换来的 `Bearer <token>`。
2. **讲 CDP**——relay 会改写和过滤命令与事件，让你的客户端只看到一个浏览器、一个 context：你的那个。

relay 还在同一路径下代理 chrome 的 HTTP 发现端点（如 `GET {urls.http}/json/list`），所以先探测这些端点的工具链照常工作。

## 最小例子

```bash
curl -sS -u <user>:<password> -X POST http://<your-host>:18080/api/slots \
  -H 'Content-Type: application/json' \
  --data @- <<'JSON'
{"spec":{"category":"chrome","callerApp":"my-suite","callerRun":"run-001","timeoutSeconds":900}}
JSON
```

响应 `200`（值有省略）：

```json
{
  "slotId": "slot-V1StGXR8-Z5jdHi6B-myT",
  "category": "chrome",
  "resourceName": "A1B2C3D4E5F60718293A4B5C6D7E8F90",
  "connection": {
    "category": "chrome", "scheme": "http",
    "host": "<your-host>", "port": 18082,
    "path": "/api/slots/slot-V1StGXR8-Z5jdHi6B-myT/cdp"
  },
  "urls": {
    "http": "http://<your-host>:18082/api/slots/slot-V1StGXR8-Z5jdHi6B-myT/cdp",
    "ws": "ws://<your-host>:18082/api/slots/slot-V1StGXR8-Z5jdHi6B-myT/cdp"
  },
  "credentials": null,
  "status": "PROVISIONED",
  "expiresAt": "2027-01-01T12:15:00Z"
}
```

用任意支持 CDP 的客户端连 `urls.ws`——比如 Playwright：

```python
import base64
from playwright.sync_api import sync_playwright

ws_url = slot.urls["ws"]
auth = base64.b64encode(b"<user>:<password>").decode()

with sync_playwright() as p:
    browser = p.chromium.connect_over_cdp(
        ws_url, headers={"Authorization": f"Basic {auth}"}
    )
    context = browser.contexts[0]  # 你的 slot 的浏览器 context
    page = context.pages[0]        # 它的 about:blank 壳页面
    page.goto("https://example.com")
    print(page.title())
```

用完释放——浏览器 context 连同其中的全部页面一起销毁：

```bash
curl -sS -u <user>:<password> -X DELETE \
  'http://<your-host>:18080/api/slots/slot-V1StGXR8-Z5jdHi6B-myT'
```

## 注意事项 { #notes }

- **快照和日志是设计性不支持**——浏览器 context 没有快照和日志语义。对 chrome slot 调快照、restore 端点会失败，返回 `501 SLOT-1020`（driver 抛 `UnsupportedOperationException`，由 engine 转译；acquire-with-snapshot 路径为 `kailash.snapshot.template_distribution_unsupported`）。日志端点返回 `501 SLOT-1023`（`kailash.slot.probe_logs_unsupported`）——同款转译，独立错误码。
- **chrome 重启会清空所有 context。** 浏览器 context 存在 chrome 内存里，实例重启后 slot 账目还在，但探测为 `DOWN`（context 已没了）。release 照常可用——deprovision 遇到「context 不存在」族错误视为目标态已达成。
- **`proxyPort` 是隧道钩子**：设了它，这个 context 的流量就经 kailash 隧道的 SOCKS5 出口出去——共享无头 chrome 正是靠这个访问你自己机器上的服务，loopback 也不例外（driver 强制 loopback 走代理）。端到端搭建见 Guides 章的 chrome 隧道指南。
- **客户端侧注入代理被拦住**：relay 会拦截来自你客户端的 `Target.createBrowserContext`，所以 per-context 代理只能经 spec 字段进——不能绕过 relay 直接让 chrome 建。
- **默认关闭**：产品出厂时 chrome 是 disabled（`kailash.plugin.chrome.enabled` 缺省 `false`）；仓库自带的参考 Compose 栈在编排层显式开启了它。你自己的部署里，可部署时用配置开启（`kailash.plugin.chrome.enabled=true`），或运行期热切换 `POST /api/categories/chrome/enable`（ROOT 权限——见[认证与归属](../concepts/auth-ownership.zh.md)）；disabled 时 acquire 报 `400 SLOT-1008`（`CATEGORY_DISABLED`）。
- **容量**：单实例并发 context 上限缺省 50（driver 护栏 `kailash.plugin.chrome.max-capacity`）；自带栈申报的 `chrome-1` 容量是 20。chrome 实例申报不需要 admin 凭证——CDP 发现端点是匿名可达的。
