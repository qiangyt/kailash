---
tags: [guide]
---

# Chrome Tunnel

This page explains how a `chrome` slot reaches services running on **your**
machine — the mechanism behind the spec's `proxyPort` field. The chrome
category itself (acquire, the CDP (Chrome DevTools Protocol) relay, connecting) is documented in
[Chrome](../categories/chrome.md); this page is the tunnel end-to-end.

## The problem

The shared headless chrome runs next to the kailash server, but the
application under test usually runs on *your* machine — a dev server at
`http://127.0.0.1:<port>`. From chrome's host, `127.0.0.1` is itself, not you.
Asking everyone to rewrite test URLs to a public address would poison the
suite, so kailash does the opposite: it brings chrome's egress to you.

## How it works

Three pieces:

1. **A tunnel server** (chisel) lives in the kailash stack, authenticated,
   exposing a control port for clients.
2. **A tunnel client you run on your machine** connects out to that control
   port and *reverse-registers* a SOCKS5 port on the server side
   (`R:0.0.0.0:<port>:socks`). That SOCKS listener is reachable only inside
   the stack's docker network — chrome resolves the server by its service
   name (the driver's `kailash.plugin.chrome.tunnel-host`, default
   `kailash-tunnel`).
3. **Your chrome slot's `proxyPort`** points the browser context at it. When
   `proxyPort` is set, the driver creates the context with
   `proxyServer=socks5://<tunnel-host>:<proxyPort>`.

The key consequence: **the dial happens on the tunnel client — your machine.**
Chrome navigating to `http://127.0.0.1:<port>` exits through the SOCKS proxy,
and the client dials `127.0.0.1:<port>` from your host's network — your dev
server answers. Test URLs stay `127.0.0.1`-shaped, unchanged.

## Setup: your port, your client

Pick **your own SOCKS port** on the tunnel server and keep it fixed,
configured once (conventionally `KAILASH_SOCKS_PORT` in your environment). The
tunnel client authenticates with the same username/password pair as your
kailash API account, reconnects on its own (the chisel client's built-in
retry), and runs either as a docker compose service or a native daemon — both
forms are set up once and then left running, like the server itself.

The one hard constraint: **the client must run with your machine's network
view** (`network_mode: host` in the compose form). SOCKS dialing happens on
the client side, so in a bridge container `127.0.0.1` is the *container* — the
browser's loopback navigations then all dial the wrong host and fail with
`ERR_SOCKS_CONNECTION_FAILED`.

## Acquiring through the tunnel

Pass your SOCKS port as `proxyPort` in the chrome spec:

```bash
curl -sS -u <user>:<password> -X POST http://<your-host>:18080/api/slots \
  -H 'Content-Type: application/json' \
  --data @- <<'JSON'
{"spec":{"category":"chrome","proxyPort":11080,
          "callerApp":"my-suite","callerRun":"run-001","timeoutSeconds":900}}
JSON
```

Connect over the relay as usual (see [Chrome](../categories/chrome.md)) and
navigate — this context's traffic, loopback included, exits through your
machine. Omitting `proxyPort` or setting it to `null` means no proxy is
configured; it does not enable direct access in the bundled isolated stack.

Behavior worth knowing:

- **Your port must be allowlisted.** The chrome instance declares a
  `proxy-port-allowlist` attribute — a JSON map of tenant ID to allowed ports
  (`"*"` is the key for tenantless/platform slots). Acquiring with a
  `proxyPort` your slot's tenant is not listed for — or on an instance without
  the attribute at all — fails with `400 kailash.slot.spec_field_invalid`
  (fail-closed). Ask the deployment admin to add your tenant and port.
- **Loopback is forced through the proxy.** Chrome has bypassed proxies for
  `localhost`/`127.0.0.1` by default since Chrome 72, so the driver sets
  `proxyBypassList="<-loopback>"` — the reversed rule — on the context.
  Without it your `127.0.0.1` pages would silently go direct and fail.
- **It fails closed.** If the tunnel is down, navigations error out — nothing
  silently falls back to a direct dial from the wrong host.
- **The proxy can only enter through the spec.** The relay intercepts
  client-side `Target.createBrowserContext` calls, so a per-context proxy set
  from your CDP client is blocked — `proxyPort` is the only door.

## Direct access requires an external network

The reference Compose stack attaches Chrome only to an `internal: true`
network. That network has no external route, and Chrome is not attached to the
control plane's service-name network. Consequently:

- `proxyPort` omitted or `null` means **no proxy is configured**; external HTTP
  requests fail rather than falling back to a direct connection.
- Host-published services such as `http://127.0.0.1:18080` remain reachable when
  `proxyPort` is set, because the tunnel client dials them from the host's
  network view.
- A custom deployment that wants direct browser egress must explicitly attach
  Chrome to another network with external connectivity. Setting `proxyPort` to
  `null` alone does not create that route.

## What's next

The relay half of the story — authentication, per-context isolation, command
rewriting — is on the [Chrome](../categories/chrome.md) category page.
