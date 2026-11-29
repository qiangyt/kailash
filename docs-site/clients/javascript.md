---
tags: [client]
---

# JavaScript

The JavaScript (ESM) client is for plain-Node scripts and bundler apps that do
not need TypeScript types: the package contains a generated layer
(openapi-generator `javascript` generator: superagent-based api classes +
models) plus a thin hand-written facade, `KailashClient`, which is the
recommended entry point.

## Installation

```bash
npm install kailash-client-js
```

The client version tracks the kailash release version — use the release that
matches your server. See the client README for where the current release is
published.

**Consuming from Node vs a bundler**: the generated api layer uses
extensionless ESM imports (designed for bundler resolution). From a bundler
(webpack/vite/…) the main entry works out of the box; from plain Node use the
deep wrapper import `kailash-client-js/wrapper` (shown below) and
register a resolve hook (Node module customization hooks) that maps the
extensionless imports to the corresponding `.js` files.

## Minimal example

Acquire a `redis` slot, print its connection URL, release in `finally` (the form that also deprovisions the underlying resource).
The generated api methods are callback-style; wrap them in a Promise for
`await`:

```js
import { KailashClient } from "kailash-client-js/wrapper";

const client = new KailashClient("http://<your-host>:18080", ["<user>", "<password>"]);

const slot = await new Promise((resolve, reject) => {
  client.slots.acquire(
    {
      spec: { category: "redis", callerApp: "my-app", callerRun: "run-1", timeoutSeconds: 600 },
      idempotencyKey: "run-1:redis-main",
    },
    (err, data) => (err ? reject(err) : resolve(data)),
  );
});
try {
  console.log(slot.slotId, slot.urls.redis);
} finally {
  await new Promise((resolve, reject) => {
    client.slots.release(slot.slotId, (err) => (err ? reject(err) : resolve()));
  });
}
```

The `spec` object is a polymorphic payload keyed by `category` — every
category has its own shape, documented under
[Categories](../categories/redis.md).

The acquire request also takes the optional `idempotencyKey`: while the slot
bound to your key is alive, resending the same key with an unchanged spec
returns the existing slot instead of creating a second one. One key per
logical acquisition; semantics and recipes:
[Idempotent acquire](../concepts/slots-lifecycle.md#idempotent-acquire).

## The `KailashClient` facade

The facade builds a generated `ApiClient`, sets its `basePath`, and exposes
every generated api as a property: `client.slots`, `client.snapshots`,
`client.categories`, `client.instances`, `client.users`, `client.auth`,
`client.slotList`, `client.probe`, `client.audit`, `client.cdp`,
`client.hatchetAdmin`. Omitting `baseUrl` defaults to
`http://localhost:18080`. `login` / `logout` are wrapped in Promises by the
facade.

## Authentication

All `/api/*` endpoints require authentication (Basic or Bearer):

- `new KailashClient(baseUrl, [username, password])` sends HTTP Basic on
  every request.
- `await client.login(username, password)` exchanges the credentials for a
  Bearer token (12h TTL on the server) and uses it for subsequent requests;
  `await client.logout()` revokes it and falls back to Basic (or clears the
  header if no Basic credentials were given).

The full model — ROOT/USER/AGENT roles, slot ownership, the external auth mode — is
in [Auth & Ownership](../concepts/auth-ownership.md).

## Errors and timeouts

Server errors normalize to the `status` / `message` / `messageKey` triple:

```js
import { KailashApiError } from "kailash-client-js/wrapper";

try {
  await client.login("<user>", "<wrong-password>");
} catch (e) {
  const err = KailashApiError.fromUnknown(e);
  console.log(err.status, err.message, err.messageKey);
}
```

The client imposes no timeouts or retries of its own — set
`apiClient.timeout` (superagent, default 60s) on the generated `ApiClient`
you pass to the facade.
