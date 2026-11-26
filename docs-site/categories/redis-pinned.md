---
tags: [category]
---

# Redis (Pinned)

A `redis-pinned` slot is one database index (0–15) on a shared Redis
instance — like the direct [Redis](redis.md) category, but you never connect
to the backend directly. The slot's endpoint is a **proxy**, and the proxy
pins every connection of the slot to the assigned db: the credentials
physically cannot reach another db, even by sending `SELECT`. Isolation is
enforced server-side (proxy routing + backend ACL) instead of db-index
discipline, and key names cross the proxy unchanged. This page is the
reference for the category; how it differs from the other two redis tiers is
covered in [Redis Isolation Tiers](../concepts/redis-isolation-tiers.md).

## Spec fields

`RedisPinnedSlotSpec` has exactly one category-specific field:

| Field | Type | Required | Default | Meaning |
| --- | --- | --- | --- | --- |
| `seed` | object | no | `null` | Key/value entries loaded through the proxy at provision; see [Seed fields](#seed-fields). |

The base spec fields apply as well: `callerApp`, `callerRun` and
`timeoutSeconds` are required everywhere — see
[Specs & Credentials](../concepts/specs-credentials.md). The three optional
engine-wide fields are deliberately restricted here:

- `requestedCredentials` — **not supported**: any non-null value is a
  fail-fast `400`. Every slot gets its own fresh ACL user; there is no
  sharing model.
- `precreateResource` — **not supported**: there is no resource entity to
  "pre-create", so *any* non-null value (`true` or `false`) is a `400`. The
  default (`null`) does nothing.
- `version` — the driver declares `["8"]`; `null` means no version filter.

## Seed fields

`RedisPinnedSeedSpec` — the `seed` object:

| Field | Type | Required | Default | Meaning |
| --- | --- | --- | --- | --- |
| `entries` | object[] | no | `[]` | Key/value entries loaded into the pinned db at provision, in order. Per-entry shape: |

Entry shape (`SeedEntry`) — identical to the direct redis category:

| Field | Type | Required | Default | Meaning |
| --- | --- | --- | --- | --- |
| `key` | string | yes | — | The key name (keys are **not** rewritten — only channels are). Null or empty is rejected with `400`. |
| `value` | string (base64) | yes | — | The value bytes. In JSON this is a **base64 string**; e.g. `aGVsbG8=` for `hello`. Null is rejected with `400`. |
| `ttlSeconds` | integer | no | `null` | Expiry in seconds (`EXPIRE` after `SET`); `null` = no expiry. |

## Credentials and connecting

The acquire response carries:

- `resourceName` — the pinned db index as a decimal string, e.g. `"3"`.
  Informational only: the db is already pinned in the proxy route, and you
  cannot switch it.
- `endpoint` — the **proxy's** data-plane URL, e.g.
  `redis://<your-host>:<proxy-port>`. Connecting to a backend Redis directly
  is not part of the contract.
- `credentials` — `username` + `password` of the per-slot ACL user
  (`slot-<slotId>`, password from `ACL GENPASS`).
- `channelPrefix` — **`null`**. Channels are not the consumer's concern: the
  proxy rewrites every channel to `1|<slotId>|<name>` on the wire and the
  backend ACL only admits that pattern. Publish and subscribe with your own
  channel names; other slots' channels are invisible.
- `status`, `expiresAt` — the usual slot bookkeeping.

Connection rules:

1. **Always AUTH with both username and password** (three-argument `AUTH`,
   or `HELLO` with auth). Password-only AUTH is rejected outright on this
   category — the proxy binds each connection's identity to the slot route
   and re-verifies it on re-authentication, so a connection can never change
   identity mid-flight.
2. **Ignore the db in your client URL.** A `redis://.../3` suffix or a
   client-side database setting has no effect: `SELECT` is answered locally
   by the proxy (`+OK`) and never switches the backend db. The route decides
   the db; you cannot.
3. **Client handshake:** `CLIENT SETNAME` and `CLIENT KILL/LIST/INFO` are
   rejected; `CLIENT GETNAME` and `CLIENT SETINFO` work (SETINFO is answered
   locally), so Lettuce/Jedis handshakes behave normally.

## Minimal example

```bash
curl -sS -u <user>:<password> -X POST http://<your-host>:18080/api/slots \
  -H 'Content-Type: application/json' \
  --data @- <<'JSON'
{"spec":{"category":"redis-pinned","callerApp":"my-suite","callerRun":"run-001","timeoutSeconds":900,
 "seed":{"entries":[{"key":"greeting","value":"aGVsbG8=","ttlSeconds":300}]}}}
JSON
```

Response `200` (values abbreviated):

```json
{
  "slotId": "slot-V1StGXR8-Z5jdHi6B-myT",
  "category": "redis-pinned",
  "resourceName": "3",
  "endpoint": "redis://<your-host>:<proxy-port>",
  "credentials": { "username": "slot-slot-V1StGXR8-Z5jdHi6B-myT", "password": "..." },
  "channelPrefix": null,
  "status": "PROVISIONED",
  "expiresAt": "2027-01-01T12:15:00Z"
}
```

Use it — note there is no `/3` db suffix and no channel prefix to apply:

```bash
redis-cli -u 'redis://slot-slot-V1StGXR8-Z5jdHi6B-myT:<password>@<your-host>:<proxy-port>' GET greeting
"hello"
```

Release when done — **`forceDrop=true` is mandatory on this category**
(`false` is rejected with `400 SLOT-1024`; see [Notes](#notes)):

```bash
curl -sS -u <user>:<password> -X DELETE \
  'http://<your-host>:18080/api/slots/slot-V1StGXR8-Z5jdHi6B-myT?forceDrop=true'
```

## Command surface

What the slot credentials can and cannot do, at a glance:

| Command | Behavior |
| --- | --- |
| `AUTH` (password-only) | rejected — authenticate with username + password |
| `SELECT` | answered locally (`+OK`), never switches the backend db |
| `MULTI` / `EXEC` / `DISCARD` | work; queued commands are converted item by item |
| `EVAL` / `EVALSHA` / `EVAL_RO` / `EVALSHA_RO` | **restricted** — only registered Lua rules run (see below) |
| `SCRIPT LOAD` / `SCRIPT EXISTS` | allowed |
| `SCRIPT FLUSH` / `SCRIPT KILL` / `SCRIPT DEBUG` | denied |
| `FUNCTION` / `FCALL` | denied |
| `TFUNCTION` / `TFCALL` / `TFCALLASYNC` | denied |
| `PUBSUB CHANNELS` / `NUMSUB` / `SHARDCHANNELS` / `SHARDNUMSUB` / `NUMPAT` | **denied** — management queries, both directly and from inside Lua |
| `PUBLISH` / `SUBSCRIBE` / `PSUBSCRIBE` / `SSUBSCRIBE` | work, with slot-isolated channels |
| `FLUSHDB` / `FLUSHALL` | denied (cleanup goes through kailash, not the slot) |
| `DBSIZE` | available through the proxy; counts the keys of the db this slot is pinned to (slots sharing that db see the sum — isolation here is per-db); use the slot stats endpoint for a per-slot count |
| `RANDOMKEY` | denied |
| `MOVE` / `COPY` / `SWAPDB` / `MIGRATE` | denied |
| `CLIENT KILL` / `LIST` / `INFO`, plain `INFO`, `CLIENT SETNAME` | denied |
| `CLIENT GETNAME` / `CLIENT SETINFO` | work |

Everything not listed behaves like the direct redis category: the ACL starts
from all commands minus the deny list (cross-db movement, sniffing,
replication, instance operations, dangerous `CLIENT` subcommands).

## Eval is registered-scripts-only

The proxy cannot know whether a `KEYS[n]` inside an arbitrary Lua script is
a key or a channel, so instead of guessing it runs scripts through a
**registered-rule engine**: each script is parsed to an AST (never
regex-matched), matched structurally against versioned rules, and only the
allowed `redis.call` sequences pass — with the channel argument rewritten to
the slot's prefix. **A script that matches no rule is rejected** with
`ERR lua script is not registered`.

What this means in practice:

- **Redisson works out of the box** — the lock/unlock script families are
  pre-registered as rules, covering **Redisson 3.1.0 through 3.52.0** (the
  surveyed structural-family range; `EVAL` and `EVALSHA` forms included):

  | Script family | Covered versions |
  | --- | --- |
  | `tryLockInnerAsync` | 3.1.0 – 3.12.2 · 3.12.3 – 3.18.1 · 3.19.0 – 3.52.0 |
  | `unlockInnerAsync` | 3.2.0 – 3.10.5 · 3.10.6 – 3.21.3 · 3.22.0 – 3.23.5 · 3.24.0 – 3.52.0 |
  | `forceUnlockAsync` | 3.1.0 – 3.21.3 · 3.22.0 – 3.52.0 |

  Redisson releases newer than 3.52.0 are fail-closed
  (`ERR lua script is not registered`) until their script structures are
  surveyed and rules registered by the operator.
- **Your own Lua scripts will be rejected** on this category unless a rule
  for their exact structure has been registered by the kailash operator —
  the rule set is a server-side, versioned configuration, not something a
  slot consumer can extend. If you need arbitrary scripts, use the
  [namespace tier](redis-ns.md) or the direct [redis](redis.md) category.
- Upgrading a client library that changes script structure may surface as
  `ERR lua script is not registered` — that is the fail-closed design: a
  changed script is rejected until a matching rule is registered, never
  silently misrouted.

## Notes

- **Acquire wipes the db.** The pinned db index is flushed at acquire before
  anything is seeded; release deletes the proxy route, the ACL user and the
  db contents in that order. Nothing carries over to the next slot on that
  db index.
- **`forceDrop=false` is not supported**: releasing with `forceDrop=false`
  answers `400 SLOT-1024` (`kailash.slot.force_drop_required`) and changes
  nothing — the row, the route and the credentials all stay. A dropped row
  without teardown would leave data that no slot owns and no future acquire
  is allowed to assume, so every valid release is a full one.
- **Capacity is 16 slots per instance** (db indexes 0–15, a protocol hard
  limit); a 17th concurrent acquire on a full instance fails with `503`.
- **Snapshots** capture every key in the pinned db (value bytes plus
  remaining TTL) and restore re-loads them with TTLs intact. Payload capped
  at `kailash.plugin.redis-pinned.snapshot-max-bytes` (default 512 MB) —
  over-limit snapshots fail fast instead of being silently truncated. See
  [Snapshots](../concepts/snapshots.md).
- **Instance registration is proxy-shaped** (an operator concern, but it
  explains the errors): the registered endpoint is the proxy's data-plane
  port, not the backend; the registration also carries the backend address,
  the proxy's admin API coordinates, and the two-phase helper credential.
  A misconfigured registration fails the acquire probe with a `400`, not at
  first use of the slot.
- **BYOC is not offered**: instances of this category cannot be usefully
  delivered on a bare data-plane agent host (`supportsAgent()` returns
  `false` — declarative only; registration itself succeeds, but the driver
  fails fast at acquire time because a bare agent host has no Camellia
  admin-plane attributes to declare). The proxy and its admin plane must
  live in the kailash stack itself.
- Like every category, it ships disabled; a deployment enables it and
  registers at least one healthy instance before the first acquire can land
  ([Instances & Enablement](../administration/instances-and-enablement.md)).
