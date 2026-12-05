---
tags: [guide]
---

# Chrome 隧道

本页讲 `chrome` slot 怎么访问跑在**你自己**机器上的服务——也就是 spec 里
`proxyPort` 字段背后的机制。chrome category 本身（acquire、CDP（Chrome DevTools Protocol）relay、怎么连）在
[Chrome](../categories/chrome.zh.md) 页；本页把隧道从头到尾讲通。

## 问题 { #the-problem }

共享的无头 chrome 跑在 kailash 服务器旁边，但被测应用通常跑在*你的*机器上——一个
`http://127.0.0.1:<port>` 的 dev server。站在 chrome 所在主机上，`127.0.0.1` 是它自己，
不是你。让大家把用例 URL 改成公网地址会把套件毁掉，所以 kailash 反着来：把 chrome 的
出口带到你这边。

## 工作机制 { #how-it-works }

三个角色：

1. **隧道 server**（chisel）住在 kailash 栈里，带认证，对外开一个控制口给 client
   连。
2. **跑在你机器上的隧道 client** 连出到那个控制口，在 server 侧*反向注册*一个
   SOCKS5 端口（`R:0.0.0.0:<port>:socks`）。这个 SOCKS 监听只在栈的 docker 网络内
   可达——chrome 按服务名解析 server（driver 配置
   `kailash.plugin.chrome.tunnel-host`，默认 `kailash-tunnel`）。
3. **你的 chrome slot 的 `proxyPort`** 把浏览器 context 指过去。`proxyPort` 非空时，
   driver 建 context 带 `proxyServer=socks5://<tunnel-host>:<proxyPort>`。

关键的推论：**拨号发生在隧道 client 侧——你的机器上。** chrome 导航到
`http://127.0.0.1:<port>` 时流量从 SOCKS 代理出来，client 在你主机的网络命名空间里拨
`127.0.0.1:<port>`——你的 dev server 应答。用例 URL 保持 `127.0.0.1` 形态，零改写。

## 配置：你的端口、你的 client { #setup-your-port-your-client }

在隧道 server 上选**你自己的 SOCKS 端口**并保持固定，配一次（惯例是
环境里的 `KAILASH_SOCKS_PORT`）。隧道 client 用与你的 kailash API 账号相同的
username/password 对认证，断了自己重连（chisel client 内建重试），可以跑成
docker compose 服务或原生 daemon——两种形态都是配一次后常驻，视同 server
本身。

唯一的硬约束：**client 必须以你机器的网络视角运行**（compose 形态下
`network_mode: host`）。SOCKS 拨号发生在 client 侧，所以在 bridge 容器里
`127.0.0.1` 是*容器自己*——浏览器的回环导航全拨错主机，报
`ERR_SOCKS_CONNECTION_FAILED`。

## 经隧道 acquire { #acquiring-through-the-tunnel }

把你的 SOCKS 端口作为 `proxyPort` 传进 chrome spec：

```bash
curl -sS -u <user>:<password> -X POST http://<your-host>:18080/api/slots \
  -H 'Content-Type: application/json' \
  --data @- <<'JSON'
{"spec":{"category":"chrome","proxyPort":11080,
          "callerApp":"my-suite","callerRun":"run-001","timeoutSeconds":900}}
JSON
```

照常经 relay 连接（见 [Chrome](../categories/chrome.zh.md)）然后导航——这个 context
的流量（含回环）全部从你的机器出去。不传 `proxyPort` 或设为 `null` 表示不配置代理，
不代表在自带隔离栈里就能直连。

值得知道的行为：

- **你的端口必须在白名单里。** chrome 实例申报 `proxy-port-allowlist`
  attribute——JSON map：租户 ID → 允许的端口数组（`"*"` 是无租户/平台级 slot
  的键）。用你的 slot 租户没在列的 `proxyPort` acquire——或实例压根没申报这个
  attribute——都会 `400 kailash.slot.spec_field_invalid`（fail-closed）。要用自己的
  端口，找部署管理员把你的租户和端口加进白名单。
- **回环被强制走代理。** chrome 自 72 起默认对 `localhost`/`127.0.0.1` 绕过代理，
  所以 driver 在 context 上设 `proxyBypassList="<-loopback>"`——反向规则。没有它，
  你的 `127.0.0.1` 页面会静默走直连然后失败。
- **失败是关死的。** 隧道断了导航就报错——不会静默回落成从错误主机直连。
- **代理只能从 spec 进。** relay 会拦截 client 侧发来的
  `Target.createBrowserContext`，从你的 CDP client 设 per-context 代理会被挡住——
  `proxyPort` 是唯一的门。

## 直连必须另有外部网络 { #direct-access }

参考 Compose 栈只把 Chrome 接到 `internal: true` 网络。该网络没有外部路由，Chrome
也不接控制面的服务名网络。因此：

- 不传 `proxyPort` 或设为 `null` 表示**不配置代理**；外部 HTTP 请求会失败，不会回落成直连。
- 配了 `proxyPort` 后，`http://127.0.0.1:18080` 这类宿主发布口仍可访问，因为隧道 client
  从宿主网络视角拨号。
- 自定义部署要让浏览器直连外网，必须显式给 Chrome 另接一个可出外网的网络；只把
  `proxyPort` 设为 `null` 不会凭空产生路由。

## 接下来 { #whats-next }

故事的 relay 那一半——认证、逐 context 隔离、命令改写——在
[Chrome](../categories/chrome.zh.md) category 页。
