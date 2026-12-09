---
tags: [category]
---

# Chrome

A `chrome` slot is a browser context on a shared headless Chrome instance:
acquire issues `Target.createBrowserContext` over CDP (Chrome DevTools
Protocol — Chrome's remote-control API). The context starts without any
pages, so create a page after connecting. You
never talk to the chrome instance directly — your client connects to a
kailash **CDP relay**, which authenticates you and rewrites the traffic so only
your context is reachable. The bundled Compose stack serves that relay from
the data-plane agent (its embedded relay, host port `48082`); a standalone
`kailash-cdp-relay` service is also available for deployments that want
bridges to survive control-plane restarts. This page is the reference for the
category.

## Spec fields

`ChromeSlotSpec` has exactly one category-specific field:

| Field | Type | Required | Default | Meaning |
| --- | --- | --- | --- | --- |
| `proxyPort` | integer | no | `null` | SOCKS5 proxy port for this browser context — per-context egress through the kailash tunnel. When set, the driver passes `socks5://<tunnel-host>:<proxyPort>` to `Target.createBrowserContext`; the host part is deployment-side configuration (`kailash.plugin.chrome.tunnel-host`), not something you send. `null` means **no proxy is configured**; it does not guarantee direct access. In the bundled `internal: true` stack, external HTTP is unreachable without `proxyPort`. A custom deployment can allow direct access only by attaching Chrome to a network with external egress. Validated to 1–65535; out of range is a `400`. Admission is a per-tenant allowlist (fail-closed): the chrome instance must declare a `proxy-port-allowlist` attribute (JSON map of tenantId → allowed ports, with `"*"` as the key for tenantless/platform slots); a port not listed for your slot's tenant — or any `proxyPort` on an instance without the attribute — is rejected with `400 kailash.slot.spec_field_invalid`. |

The base spec fields apply as well: `callerApp`, `callerRun` and
`timeoutSeconds` are required everywhere — see
[Specs & Credentials](../concepts/specs-credentials.md). The three optional
engine-wide fields are deliberately restricted here:

- `requestedCredentials` — **not supported**: any non-null value is a
  fail-fast `400`. A browser context has no credential semantics, so there is
  no sharing model.
- `precreateResource` — **not supported**: the browser context *is* the slot
  (acquire is `Target.createBrowserContext` — without a context there is no
  slot), so there is no "don't create" form; *any* non-null value (`true` or
  `false`) is a `400`. The default (`null`) is the only accepted value.
- `version` — the driver declares no version patterns, so `version` must be
  `null`; any value is a `400`.

There is no `seed` either: `ChromeSlotSpec` carries no seed field — a browser
context takes no initialization data. (A non-empty seed reaching the driver
is a contract violation and fails.)

## Credentials and connecting

The acquire response carries:

- `resourceName` — the browser contextId chrome assigned (a 32-hex-character
  string).
- `connection` — the structured connection: `scheme` (`http`/`https`),
  `host`/`port` (the **CDP relay that serves the slot**, not chrome's own
  port; the base is agent-side configuration — `KAILASH_AGENT_PUBLIC_BASE_URL`,
  which the reference stacks set to
  `http://${KAILASH_PUBLIC_HOST}:${KAILASH_AGENT_RELAY_PORT}` — the published
  host port is `48082` in the full stack, `12082` in standard, `18082` in the
  e2e stack — overridable per
  instance via the chrome instance's `public_base_url` attribute; set it to the
  host-and-port your consumers actually dial) and `path`
  (`/api/slots/<slotId>/cdp`, carried in full by both url keys).
- `urls` — two keys over the same authority and path: `ws` (the WebSocket CDP
  endpoint — the one mainstream clients use) and `http` (debugging and HTTP
  discovery only — Playwright/Puppeteer/chromedp HTTP auto-discovery does not
  fit the relay path):

  ```text
  ws://<your-host>:48082/api/slots/slot-V1StGXR8-Z5jdHi6B-myT/cdp
  ```
- `credentials` — `null`. CDP has no credential semantics; authentication
  happens at the relay with your kailash account instead (see below).
- `status`, `expiresAt` — the usual slot bookkeeping.

Connecting is two steps:

1. **Authenticate with your kailash account** — the same user/password you
   call the API with, as an `Authorization` header on the WebSocket
   handshake: `Basic base64(<user>:<password>)`, or `Bearer <token>` from
   `POST /api/auth/login`.
2. **Speak CDP** — the relay rewrites and filters commands and events so your
   client sees exactly one browser and one context: yours.

The relay also proxies chrome's HTTP discovery endpoints under the same path
(e.g. `GET {urls.http}/json/list`), so tooling that probes those first keeps
working.

## Network access and `proxyPort`

The browser's page traffic is separate from the CDP relay connection. The
bundled Compose stack attaches Chrome only to an `internal: true` network, so
Chrome cannot reach external HTTP directly and does not share the control
plane's service-name network. Use `proxyPort` and the
[Chrome Tunnel guide](../guides/chrome-tunnel.md) for page navigation in that
stack; the tunnel client dials from the host's network view, including host
published ports such as `http://127.0.0.1:48080`.

Omitting `proxyPort` or setting it to `null` means no proxy is configured. It
is not a promise of direct connectivity: in the isolated stack, direct
external requests fail. Direct access requires a custom deployment that
explicitly attaches Chrome to a network with external egress.

## Minimal example

```bash
curl -sS -u <user>:<password> -X POST http://<your-host>:48080/api/slots \
  -H 'Content-Type: application/json' \
  --data @- <<'JSON'
{"spec":{"category":"chrome","proxyPort":1080,"callerApp":"my-suite","callerRun":"run-001","timeoutSeconds":900}}
JSON
```

Response `200` (values abbreviated):

```json
{
  "slotId": "slot-V1StGXR8-Z5jdHi6B-myT",
  "category": "chrome",
  "resourceName": "A1B2C3D4E5F60718293A4B5C6D7E8F90",
  "connection": {
    "category": "chrome", "scheme": "http",
    "host": "<your-host>", "port": 48082,
    "path": "/api/slots/slot-V1StGXR8-Z5jdHi6B-myT/cdp"
  },
  "urls": {
    "http": "http://<your-host>:48082/api/slots/slot-V1StGXR8-Z5jdHi6B-myT/cdp",
    "ws": "ws://<your-host>:48082/api/slots/slot-V1StGXR8-Z5jdHi6B-myT/cdp"
  },
  "credentials": null,
  "status": "ALLOCATED",
  "expiresAt": "2027-01-01T12:15:00Z"
}
```

Use it with any CDP-capable client on `urls.ws` — Playwright, for example:

```python
import base64
from playwright.sync_api import sync_playwright

ws_url = slot.urls["ws"]
auth = base64.b64encode(b"<user>:<password>").decode()

with sync_playwright() as p:
    browser = p.chromium.connect_over_cdp(
        ws_url, headers={"Authorization": f"Basic {auth}"}
    )
    context = browser.contexts[0]  # your slot's browser context
    page = context.new_page()      # acquire created the context, not a page
    page.goto("http://127.0.0.1:<your-app-port>")  # dialed by the tunnel client
    print(page.title())
```

Release when done — the browser context and every page in it are disposed:

```bash
curl -sS -u <user>:<password> -X DELETE \
  'http://<your-host>:48080/api/slots/slot-V1StGXR8-Z5jdHi6B-myT'
```

## Notes

- **Snapshots and logs are unsupported by design** — a browser context has
  no snapshot or log semantics. The snapshot and restore endpoints fail for
  chrome slots with `501 SLOT-1020` (the driver raises `UnsupportedOperationException`,
  which the engine translates; `kailash.snapshot.template_distribution_unsupported`
  on the acquire-with-snapshot path). The logs endpoint fails with
  `501 SLOT-1023` (`kailash.slot.probe_logs_unsupported`) — the same
  translation under its own error code.
- **A chrome restart wipes every context.** Browser contexts live in chrome's
  memory, so after an instance restart the slots stay in the ledger but probe
  `DOWN` (their contexts are gone). Release still works — a "context not
  found" error at deprovision is treated as the goal state already reached.
- **`proxyPort` is the tunnel hook**: with it, this context's traffic exits
  through the kailash tunnel's SOCKS5 egress — which is what lets the shared
  headless chrome reach services on your own machine, loopback included (the
  driver forces loopback through the proxy). Without it, no proxy is configured;
  the bundled isolated stack has no direct external route. The end-to-end setup
  is covered by the chrome tunnel guide in the Guides chapter. Admission is a
  per-tenant allowlist declared on the chrome instance (`proxy-port-allowlist`
  attribute): your tenant and port must both be listed, and an instance without
  the attribute rejects every `proxyPort` (fail-closed).
- **Client-side proxy injection is blocked**: the relay intercepts
  `Target.createBrowserContext` coming from your client, so a per-context
  proxy can only enter through the spec field — not by asking chrome
  directly.
- **The CDP command surface is allowlisted**: the relay admits the
  page-automation domains (`Page.`, `Runtime.`, `Network.`, `DOM.`, `CSS.`,
  `Log.`, `Performance.`, `Emulation.`, `Input.`, `Accessibility.`,
  `Storage.`, `Database.`, `IndexedDB.`, `ServiceWorker.`, `Fetch.`,
  `Tracing.`, `Profiler.`, `HeapProfiler.`, `Schema.`, `SystemInfo.`), six
  named browser-level commands (`Browser.getVersion`, `Browser.getWindowForTarget`,
  `Browser.getWindowBounds`, `Browser.setWindowBounds`, `Browser.setContentsSizes`,
  `Browser.setDownloadBehavior`), the target/context
  management commands the isolation model synthesizes or gates
  (`Target.setAutoAttach`/`createTarget`/`createBrowserContext`/`getBrowserContexts`/
  `disposeBrowserContext`/`closeTarget`/`attachToTarget`/`getTargetInfo`/`getTargets`/
  `setDiscoverTargets`, `WebMCP.enable`) — and nothing else. Context-scoped
  commands that omit the `browserContextId` (e.g. `Browser.grantPermissions`,
  the `Storage` cookie commands) get the slot's contextId injected and are
  admitted by that path. Any other method (e.g. `Browser.crash`,
  `Target.exposeDevToolsProtocol`) is rejected with a
  `CDP method <m> is not allowed on a slot bridge` error. `Target.createTarget`
  additionally validates the `url` scheme: missing, `http://`, `https://` or
  `about:` passes; every other scheme (`file:`, `javascript:`, `chrome:`,
  `blob:`, `data:`, ...) is rejected.
- **Disabled by default**: the product ships chrome disabled
  (`kailash.plugin.chrome.enabled` defaults to `false`); the repository's
  reference Compose stack explicitly enables it. For your own deployment,
  enable it at deploy time (`kailash.plugin.chrome.enabled=true`) or
  hot-switch it with `POST /api/categories/chrome/enable` (ROOT — see
  [Auth & Ownership](../concepts/auth-ownership.md)); acquiring while
  disabled fails with `400 SLOT-1008` (`CATEGORY_DISABLED`).
- **Capacity**: the per-instance concurrent-context ceiling defaults to 50
  (driver guardrail `kailash.plugin.chrome.max-capacity`); the reference
  stacks declare `chrome-1` with capacity **40** (full and standard) and the
  e2e test stack with **20**. Chrome instances are declared
  without admin credentials — the CDP discovery endpoint is anonymous.
- **Per-slot relay connection limit**: `kailash.cdp-relay.max-connections-per-slot`
  defaults to **4** and must be at least 1. It counts established bridges and
  authenticated handshakes still connecting to the upstream. A full slot rejects
  the WebSocket handshake with **429**; closing a bridge or an upstream setup
  failure releases its slot. Invalid WebSocket upgrade requests are rejected
  before reservation: non-`GET` → 405; an `Upgrade` value other than a single
  `websocket` value, a `Connection` value other than exactly `Upgrade` or
  `upgrade`, or an invalid `Sec-WebSocket-Key` → 400; missing/unsupported
  `Sec-WebSocket-Version` → 426.
