---
tags: [guide]
---

# Chrome 隧道

浏览器在共享服务器，应用却跑在你的电脑上，测试里的 `127.0.0.1` 该怎么连？
用 Chrome 隧道，让浏览器通过你机器上的 client 发请求，测试 URL 不必改成公网地址。
下面配置 `proxyPort` 对应的隧道；申请 slot 和连接 CDP relay 的步骤见
[Chrome](../categories/chrome.zh.md)。

## 问题 { #the-problem }

共享 Chrome 与被测应用可能运行在不同机器上。Chrome 访问
`http://127.0.0.1:<port>` 时，`127.0.0.1` 指 Chrome 所在机器，而不是开发者机器。
隧道让浏览器请求通过开发者机器建立连接，因此测试可以保留本地 URL。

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

关键是请求最终从哪里连接目标：**隧道 client 在你的机器上建立连接**。
Chrome 打开 `http://127.0.0.1:<port>` 时，经 SOCKS 代理把请求交给 client，
由 client 连接本机的开发服务。因此用例里的本地 URL 可以保持原样。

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
curl -sS -u <user>:<password> -X POST http://<your-host>:48080/api/slots \
  -H 'Content-Type: application/json' \
  --data @- <<'JSON'
{"spec":{"category":"chrome","proxyPort":1080,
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
- **fail-closed：隧道不可用时请求失败。** 不会回退到直连。
- **通过 `spec.proxyPort` 配置代理。** relay 拦截客户端的
  `Target.createBrowserContext`，不能从 CDP 客户端另设 per-context 代理。

## 直连必须另有外部网络 { #direct-access }

不打算走隧道时，需要在自定义部署中给 Chrome 配置可访问外网的网络。
参考栈只有 `internal: true` 网络，也不接控制面的服务名网络，因此：

- 不传 `proxyPort` 或设为 `null` 表示**不配置代理**；外部 HTTP 请求会失败，不会回落成直连。
- 配了 `proxyPort` 后，`http://127.0.0.1:48080` 这类宿主发布口仍可访问，因为隧道 client
  从宿主网络视角拨号。
- 自定义部署要让浏览器直连外网，必须显式给 Chrome 另接一个可出外网的网络；只把
  `proxyPort` 设为 `null` 不会凭空产生路由。

## 接下来 { #whats-next }

relay 的认证、逐 context 隔离和命令改写说明见
[Chrome](../categories/chrome.zh.md) category 页。
