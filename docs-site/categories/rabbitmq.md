---
tags: [category]
---

# RabbitMQ

A `rabbitmq` slot is a private virtual host (vhost) on a shared RabbitMQ
instance, backed by a credential-group AMQP user: acquire creates a vhost
named `kg-<8hex>[-<suffix>]` (the `<8hex>` part is 8 random hexadecimal characters, derived by kailash), creates (or reuses) the slot's group user, and
grants that user full `.*` permissions on the vhost — and nothing anywhere
else. This page is the reference for the category — spec fields, seed shape,
what the acquire response carries, and the behaviors specific to this plugin.

## Spec fields

Category-specific fields of `RabbitmqSlotSpec` (all JSON names as sent in the
acquire `spec` object):

| Field | Type | Required | Default | Meaning |
| --- | --- | --- | --- | --- |
| `vhostName` | string | no | `null` | vhost name suffix; the full name is `kg-<8hex>-<suffix>`. **`null`/empty means a purely random name** `kg-<8hex>` — the driver picks it for you. Non-empty values are whitelist-validated (`^[a-z][a-z0-9_-]{0,50}$`: lowercase start, then lowercase/digits/`_`/`-`, ≤51 chars — the `kg-<8hex>-` prefix already takes 12 characters); an invalid suffix is rejected with `400`. |
| `seed` | object | no | empty | Declarative topology (exchanges/queues/bindings) declared at provision; see [Seed fields](#seed-fields). |

The base spec fields apply as well: `callerApp`, `callerRun` and
`timeoutSeconds` are required everywhere; the optional engine-wide fields
`requestedCredentials`, `precreateResource` and `version` behave as described
in [Specs & Credentials](../concepts/specs-credentials.md). RabbitMQ notes on
those three:

- `requestedCredentials` — supported. Slots in one credential group share a
  single AMQP user (the group username you pass, or `ku_<8hex>` for a fresh
  group) and are pinned to one instance. The group user gets full `.*` on
  **every** vhost of the group — the permission boundary is the vhost, the
  credential boundary is the group.
- `precreateResource` — `null` and `true` both create the vhost shell (the
  vhost is what your application consumes directly; there is no "don't
  create" form). Explicit `false` is rejected with `400`.
- `version` — the driver declares no version patterns (a single 4.x line, no
  version routing), so `version` must be `null`; any value is a `400`.

## Seed fields

`RabbitmqSeedSpec` — the `seed` object — is a declarative topology manifest.
It declares structure only: **no messages are published** — producing and
consuming is your client's job.

| Field | Type | Required | Default | Meaning |
| --- | --- | --- | --- | --- |
| `exchanges` | object[] | no | `[]` | Exchange declarations — declared first. |
| `queues` | object[] | no | `[]` | Queue declarations — declared second. |
| `bindings` | object[] | no | `[]` | Binding declarations (queue destinations only) — declared last, after the exchanges and queues they reference. |

Entry shapes:

`ExchangeDecl`:

| Field | Type | Required | Default | Meaning |
| --- | --- | --- | --- | --- |
| `name` | string | yes | — | Exchange name; blank is rejected with `400`. |
| `type` | string | yes | — | Exchange type: `direct`, `topic`, `fanout` or `headers`. Blank is rejected with `400`. |
| `durable` | boolean | yes — JSON required; the DTO currently uses primitive `boolean`, so omitting it returns `400` | — | Survive a broker restart. |
| `arguments` | object | no | `{}` | Optional extension arguments (e.g. `alternate-exchange` and other `x-` arguments). A `null` value is rejected with a key-bearing error. |

`QueueDecl`:

| Field | Type | Required | Default | Meaning |
| --- | --- | --- | --- | --- |
| `name` | string | yes | — | Queue name; blank is rejected with `400`. |
| `durable` | boolean | yes — JSON required; the DTO currently uses primitive `boolean`, so omitting it returns `400` | — | Survive a broker restart. |
| `exclusive` | boolean | yes — JSON required; the DTO currently uses primitive `boolean`, so omitting it returns `400` | — | Restrict to the declaring connection. |
| `autoDelete` | boolean | yes — JSON required; the DTO currently uses primitive `boolean`, so omitting it returns `400` | — | Delete when the last consumer unsubscribes. |
| `arguments` | object | no | `{}` | Optional extension arguments (e.g. `x-max-length`, `x-message-ttl`). A `null` value is rejected with a key-bearing error. |

`BindingDecl`:

| Field | Type | Required | Default | Meaning |
| --- | --- | --- | --- | --- |
| `source` | string | yes | — | Source exchange name; blank is rejected with `400`. |
| `destination` | string | yes | — | Destination **queue** name; blank is rejected with `400`. Exchange-to-exchange bindings are not supported. |
| `routingKey` | string | no | `""` | Routing key; `null` normalizes to the empty string (the fanout/headers semantics). |
| `arguments` | object | no | `{}` | Optional extension arguments (e.g. `x-match` for a headers exchange). A `null` value is rejected with a key-bearing error. |

Two behavior notes:

- Declarations are **idempotent** — re-declaring with identical parameters is
  a RabbitMQ no-op (the broker only errors when the parameters differ), so
  the driver adds no de-duplication of its own.
- Declarations run one at a time in the fixed `exchanges → queues → bindings`
  order. If one fails, the half-built slot is torn down (the vhost goes away with all
  its topology) before the slot is marked `FAILED` — cleanup is orchestrated by
  the engine (the driver holds no admin credentials in provision scope), so
  nothing half-made is left behind.

## Credentials and connecting

The acquire response carries:

- `resourceName` — the vhost actually created, e.g. `kg-a1b2c3d4-demo`.
- `connection` — the structured connection: `scheme: amqp`, `host`/`port`,
  `vhost` (your vhost) and `managementUrl` (the instance's management API/UI
  base URL, e.g. `http://<your-host>:49672`). Read fields from here when
  your client cannot use a ready-made URL.
- `urls` — ready-made AMQP connection strings, computed fresh on every
  response, your vhost already carried as the path segment: `amqp` (no
  credentials) and `amqpAuth` (credentials in the URL userinfo):

  ```text
  amqp://ku_a1b2c3d4:<password>@<your-host>:45672/kg-a1b2c3d4-demo
  ```
- `credentials` — `username` + `password` of the group AMQP user
  (`ku_<8hex>` for a standalone slot, or your group username). This is never
  the instance admin account, and it carries **no user tags** — it cannot log
  into the management UI; `connection.managementUrl` is for browsing the
  topology as an administrator.
- `status`, `expiresAt` — the usual slot bookkeeping.

## Minimal example

Acquire with an inline seed — one call lands you at `PROVISIONED` with the
topology in place:

```bash
curl -sS -u <user>:<password> -X POST http://<your-host>:48080/api/slots \
  -H 'Content-Type: application/json' \
  --data @- <<'JSON'
{"spec":{"category":"rabbitmq","vhostName":"demo","callerApp":"my-suite","callerRun":"run-001","timeoutSeconds":900,
 "seed":{
   "exchanges":[{"name":"orders","type":"topic","durable":true}],
   "queues":[{"name":"orders-q","durable":true,"exclusive":false,"autoDelete":false}],
   "bindings":[{"source":"orders","destination":"orders-q","routingKey":"orders.#"}]}}}
JSON
```

Response `200` (values abbreviated):

```json
{
  "slotId": "slot-V1StGXR8-Z5jdHi6B-myT",
  "category": "rabbitmq",
  "resourceName": "kg-a1b2c3d4-demo",
  "connection": {
    "category": "rabbitmq", "scheme": "amqp",
    "host": "<your-host>", "port": 45672,
    "vhost": "kg-a1b2c3d4-demo", "managementUrl": "http://<your-host>:49672"
  },
  "urls": {
    "amqp": "amqp://<your-host>:45672/kg-a1b2c3d4-demo",
    "amqpAuth": "amqp://ku_a1b2c3d4:<password>@<your-host>:45672/kg-a1b2c3d4-demo"
  },
  "credentials": { "username": "ku_a1b2c3d4", "password": "..." },
  "status": "PROVISIONED",
  "expiresAt": "2027-01-01T12:15:00Z"
}
```

Point any AMQP 0-9-1 client at `urls.amqpAuth` — publish
to the `orders` exchange with a routing key under `orders.#` and it lands in
`orders-q`.

Release when done — the vhost (with all its topology and messages) is
deleted, and the last slot of a group also deletes the group user:

```bash
curl -sS -u <user>:<password> -X DELETE \
  'http://<your-host>:48080/api/slots/slot-V1StGXR8-Z5jdHi6B-myT'
```

## Notes

- **Snapshots capture structure, not data**: the custom exchanges, queues and
  bindings of the vhost with their arguments (built-in `amq.*` exchanges and
  the default exchange are excluded) — no message bodies, no users, no
  permissions. Restore first wipes the slot's current custom topology (queues
  first, then exchanges; bindings vanish with them, and queued messages are
  dropped), then replays the snapshot. Template distribution
  (acquire-with-snapshot) replays the same topology into a fresh vhost.
  Payloads are file-backed and survive kailash restarts. See
  [Snapshots](../concepts/snapshots.md).
- **Credential-group pinning**: a group physically exists on one instance, so
  all its slots land there; group capacity is one instance's capacity. The
  grant is per (vhost, user) pair, so a reused group accumulates each
  member's vhost into the shared user's permissions.
- **The logs probe returns an empty page** — the RabbitMQ Management API has
  no log endpoint; check the container logs instead. The stats probe reports
  the vhost's queue count and the total message count across them.
- **Capacity**: the per-instance vhost ceiling defaults to 50 (driver
  guardrail `kailash.plugin.rabbitmq.max-capacity`).
