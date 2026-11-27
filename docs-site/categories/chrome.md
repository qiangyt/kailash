---
tags: [category]
---

# Chrome

A `chrome` slot is a browser context on a shared headless Chrome instance:
acquire issues `Target.createBrowserContext` over CDP (Chrome DevTools
Protocol — Chrome's remote-control API) and opens an
`about:blank` page in it, so the context is ready the moment you connect. You
never talk to the chrome instance directly — your client connects to a
kailash **CDP relay**, which authenticates you and rewrites the traffic so only
your context is reachable. The bundled Compose stack serves that relay from
the data-plane agent (its embedded relay, host port `18082`); a standalone
`kailash-cdp-relay` service is also available for deployments that want
bridges to survive control-plane restarts. This page is the reference for the
category.

## Spec fields

`ChromeSlotSpec` has exactly one category-specific field:

| Field | Type | Required | Default | Meaning |
| --- | --- | --- | --- | --- |
| `proxyPort` | integer | no | `null` | SOCKS5 proxy port for this browser context — per-context egress through the kailash tunnel. When set, the driver passes `socks5://<tunnel-host>:<proxyPort>` to `Target.createBrowserContext`; the host part is deployment-side configuration (`kailash.plugin.chrome.tunnel-host`), not something you send. `null` = direct connection. Validated to 1–65535; out of range is a `400`. |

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
  default `http://127.0.0.1:18082` in the reference stack — overridable per
  instance via the chrome instance's `public_base_url` attribute; set it to the
  host-and-port your consumers actually dial) and `path`
  (`/api/slots/<slotId>/cdp`, carried in full by both url keys).
- `urls` — two keys over the same authority and path: `ws` (the WebSocket CDP
  endpoint — the one mainstream clients use) and `http` (debugging and HTTP
  discovery only — Playwright/Puppeteer/chromedp HTTP auto-discovery does not
  fit the relay path):

  ```text
  ws://<your-host>:18082/api/slots/slot-V1StGXR8-Z5jdHi6B-myT/cdp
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

## Minimal example

```bash
curl -sS -u <user>:<password> -X POST http://<your-host>:18080/api/slots \
  -H 'Content-Type: application/json' \
  --data @- <<'JSON'
{"spec":{"category":"chrome","callerApp":"my-suite","callerRun":"run-001","timeoutSeconds":900}}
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
    page = context.pages[0]        # its about:blank shell page
    page.goto("https://example.com")
    print(page.title())
```

Release when done — the browser context and every page in it are disposed:

```bash
curl -sS -u <user>:<password> -X DELETE \
  'http://<your-host>:18080/api/slots/slot-V1StGXR8-Z5jdHi6B-myT'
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
  driver forces loopback through the proxy). The end-to-end setup is covered
  by the chrome tunnel guide in the Guides chapter.
- **Client-side proxy injection is blocked**: the relay intercepts
  `Target.createBrowserContext` coming from your client, so a per-context
  proxy can only enter through the spec field — not by asking chrome
  directly.
- **Disabled by default**: the product ships chrome disabled
  (`kailash.plugin.chrome.enabled` defaults to `false`); the repository's
  reference Compose stack explicitly enables it. For your own deployment,
  enable it at deploy time (`kailash.plugin.chrome.enabled=true`) or
  hot-switch it with `POST /api/categories/chrome/enable` (ROOT — see
  [Auth & Ownership](../concepts/auth-ownership.md)); acquiring while
  disabled fails with `400 SLOT-1008` (`CATEGORY_DISABLED`).
- **Capacity**: the per-instance concurrent-context ceiling defaults to 50
  (driver guardrail `kailash.plugin.chrome.max-capacity`); the bundled stack
  declares `chrome-1` with capacity 20. Chrome instances are declared
  without admin credentials — the CDP discovery endpoint is anonymous.
