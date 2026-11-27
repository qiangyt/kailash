---
tags: [category]
---

# Redis (Namespace)

A `redis-ns` slot is a **key prefix** on a shared Redis keyspace — the
namespace tier of the three redis categories. You connect through a proxy,
and every key and channel you touch is physically stored with the prefix
`1|<slotId>|` on the backend; the proxy strips it on the way out and adds it
on the way in, so your code only ever sees logical keys. Unlike
[Redis (Pinned)](redis-pinned.md) there is no db index and no 16-slot
ceiling, and arbitrary Lua scripts are allowed — with the honest boundary
documented below. This page is the reference for the category; the tier
comparison lives in [Redis Isolation Tiers](../concepts/redis-isolation-tiers.md).

## Spec fields

`RedisNsSlotSpec` has exactly one category-specific field:

| Field | Type | Required | Default | Meaning |
| --- | --- | --- | --- | --- |
| `seed` | object | no | `null` | Logical key/value entries loaded through the proxy at provision; see [Seed fields](#seed-fields). |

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

`RedisNsSeedSpec` — the `seed` object:

| Field | Type | Required | Default | Meaning |
| --- | --- | --- | --- | --- |
| `entries` | object[] | no | `[]` | Logical key/value entries loaded at provision, in order. Per-entry shape: |

Entry shape (`SeedEntry`):

| Field | Type | Required | Default | Meaning |
| --- | --- | --- | --- | --- |
| `key` | string | yes | — | The **logical** key name — write it without any prefix; the proxy applies `1|<slotId>|` on the wire. Null or empty is rejected with `400`. |
| `value` | string (base64) | yes | — | The value bytes. In JSON this is a **base64 string**; e.g. `aGVsbG8=` for `hello`. Null is rejected with `400`. |
| `ttlSeconds` | integer | no | `null` | Expiry in seconds (`EXPIRE` after `SET`); `null` = no expiry. |

## Credentials and connecting

The acquire response carries:

- `resourceName` — **the slotId itself**. The slot's namespace *is* the
  slotId: the physical prefix `1|<slotId>|` is derived from it, and the
  prefix is not treated as a secret (see the honest boundary below — it
  doesn't need to be).
- `connection` — the structured connection: `scheme: redis`, `host`/`port`
  (the **proxy's** data-plane address). Connecting to a backend Redis
  directly is not part of the contract. There is no `db` field — the
  category has no db concept.
- `urls` — `redis` (no credentials, deliberately **no** `/db` segment) and
  `redisAuth` (credentials in the URL userinfo):

  ```text
  redis://slot-slot-V1StGXR8-Z5jdHi6B-myT:<password>@<your-host>:<proxy-port>
  ```
- `credentials` — `username` + `password` of the per-slot ACL user
  (`slot-<slotId>`, password from `ACL GENPASS`).
- `status`, `expiresAt` — the usual slot bookkeeping.

Connection rules:

1. **Always AUTH with both username and password** (three-argument `AUTH`,
   or `HELLO` with auth). Password-only AUTH is rejected outright — the
   proxy binds each connection's identity to the slot route and re-verifies
   it on re-authentication (`redisAuth` already carries the two-argument
   form).
2. **There is no db.** A `redis://.../3` suffix or a client-side database
   setting has no effect, and `SELECT` is answered locally with `+OK` — the
   proxy acknowledges it but it never reaches the backend (an in-script
   `SELECT` inside Lua is denied by the backend ACL); there is exactly one
   keyspace either way.
3. **Client handshake:** `CLIENT SETNAME` and `CLIENT KILL/LIST/INFO` are
   rejected; `CLIENT GETNAME` and `CLIENT SETINFO` work, so
   Lettuce/Jedis handshakes behave normally.

## Minimal example

```bash
curl -sS -u <user>:<password> -X POST http://<your-host>:18080/api/slots \
  -H 'Content-Type: application/json' \
  --data @- <<'JSON'
{"spec":{"category":"redis-ns","callerApp":"my-suite","callerRun":"run-001","timeoutSeconds":900,
 "seed":{"entries":[{"key":"greeting","value":"aGVsbG8=","ttlSeconds":300}]}}}
JSON
```

Response `200` (values abbreviated) — note `resourceName` is the slotId and
the urls carry no `/db` segment:

```json
{
  "slotId": "slot-V1StGXR8-Z5jdHi6B-myT",
  "category": "redis-ns",
  "resourceName": "slot-V1StGXR8-Z5jdHi6B-myT",
  "connection": {
    "category": "redis-ns", "scheme": "redis",
    "host": "<your-host>", "port": 16390
  },
  "urls": {
    "redis": "redis://<your-host>:<proxy-port>",
    "redisAuth": "redis://slot-slot-V1StGXR8-Z5jdHi6B-myT:<password>@<your-host>:<proxy-port>"
  },
  "credentials": { "username": "slot-slot-V1StGXR8-Z5jdHi6B-myT", "password": "..." },
  "status": "PROVISIONED",
  "expiresAt": "2027-01-01T12:15:00Z"
}
```

Use it — logical keys, no prefix anywhere in your code:

```bash
redis-cli -u 'redis://slot-slot-V1StGXR8-Z5jdHi6B-myT:<password>@<your-host>:<proxy-port>' GET greeting
"hello"
```

Release when done — the route, the ACL user and every key under the prefix are
torn down with the slot:

```bash
curl -sS -u <user>:<password> -X DELETE \
  'http://<your-host>:18080/api/slots/slot-V1StGXR8-Z5jdHi6B-myT'
```

## Command surface

| Command | Behavior |
| --- | --- |
| `AUTH` (password-only) | rejected — authenticate with username + password |
| `SELECT` | answered locally (`+OK`), never reaches the backend — this tier keeps everything in db0; an in-script `SELECT` is denied by the backend ACL (`-select`) |
| `MULTI` / `EXEC` / `DISCARD` | work; queued commands are converted item by item, including nested replies |
| `EVAL` / `EVALSHA` / `EVAL_RO` / `EVALSHA_RO` | allowed — explicit `KEYS` are prefixed by the converter; see the honest boundary below |
| `SCRIPT LOAD` / `SCRIPT EXISTS` | allowed |
| `SCRIPT FLUSH` / `SCRIPT KILL` / `SCRIPT DEBUG` | denied |
| `FUNCTION` / `FCALL` | denied |
| `TFUNCTION` / `TFCALL` / `TFCALLASYNC` | denied |
| `PUBSUB CHANNELS` / `NUMSUB` / `SHARDCHANNELS` / `SHARDNUMSUB` / `NUMPAT` | **denied** — management queries, both directly and from inside Lua |
| `PUBLISH` / `SUBSCRIBE` / `PSUBSCRIBE` / `SSUBSCRIBE` | work, with slot-isolated channels |
| `FLUSHDB` / `FLUSHALL` | denied (cleanup goes through kailash, not the slot) |
| `DBSIZE` | available through the proxy; counts the whole keyspace (every slot's keys in db0) — inside the honest boundary below; use the slot stats endpoint for a count scoped to your own prefix domain |
| `RANDOMKEY` | denied |
| `MOVE` / `COPY` / `SWAPDB` / `MIGRATE` | denied |
| `SORT` / `SORT_RO` | work — key patterns and `STORE` targets are rewritten, and special forms (`BY nosort`, `GET #`, `pattern->field`) keep their semantics |
| `XREAD` / `XREADGROUP` | work — stream names are de-prefixed in replies |
| `CLIENT KILL` / `LIST` / `INFO`, `INFO`, `CLIENT SETNAME` | denied |
| `CLIENT GETNAME` / `CLIENT SETINFO` | work |

Everything not listed behaves like the direct redis category: the converter
rewrites keys and channels transparently for every command it does not
special-case (`SORT`, `GEORADIUS` with `STORE`/`STOREDIST` included).

## The honest boundary: what scripts can still see

Full key/channel rewriting covers every key your commands name explicitly —
but a Lua script runs *inside* Redis, and Redis ACLs do not filter the
*results* a command returns. Be aware of exactly what that means:

- **Direct commands are fully isolated.** `KEYS`, `SCAN`, and every
  read/write through the proxy only ever see your own namespace — the
  converter scopes them to your prefix.
- **Inside a script, `KEYS` / `SCAN` / `RANDOMKEY` / `DBSIZE` can enumerate
  other slots' key *names* and the whole keyspace's counts.** They see the
  physical keyspace, and no ACL can rewrite a script's return values.
- **Values, however, stay sealed.** Another slot's `GET`, `DUMP`,
  `SORT`-indirect keys, streams, and channels are all rejected by the
  backend ACL — a script can learn that a key *exists* and what the
  keypace-wide counts are, never what anyone's data contains.
- **PUBSUB management queries are disabled entirely** (`CHANNELS`, `NUMSUB`,
  `SHARDCHANNELS`, `SHARDNUMSUB`, `NUMPAT`) — denied both as direct
  commands and inside Lua. Normal `PUBLISH`/`SUBSCRIBE` are unaffected.
- The prefix is the slotId, and it is **not treated as a secret**: guessing
  it gains nothing, because access control is the ACL, not the obscurity of
  the name.

If key-name visibility to co-tenants is unacceptable for your workload, use
the [pinned tier](redis-pinned.md), where scripts are restricted to
registered rules instead.

## Notes

- **Acquire starts from an empty namespace.** Any leftover data under the
  slot's prefix is removed at acquire; release deletes the proxy route, the
  ACL user, and every key under the prefix (in that order). Nothing carries
  over.
- **Release is always a full teardown**: the proxy route, the ACL user and
  every key under the prefix are deleted with the slot, in that order. A
  row-only delete is not a thing — it would leave an orphaned prefix domain no
  future acquire is allowed to assume.
- **Capacity is not capped at 16.** This tier has no db indexes to run out
  of: the ceiling is what the operator declares per instance (the driver's
  guard rail defaults to 100 slots and is configurable — the real limit is
  backend memory, and no per-slot resource usage is enforced).
- **Snapshots** are prefix-scoped and stored with **logical keys** (the
  prefix is stripped in the payload), so a snapshot restores cleanly into a
  same-namespace rollback *or* a cross-namespace distribution (the target
  slot's own prefix is applied). Payload capped at
  `kailash.plugin.redis-ns.snapshot-max-bytes` (default 512 MB) — over-limit
  snapshots fail fast. See [Snapshots](../concepts/snapshots.md).
- **Instance registration is proxy-shaped** (an operator concern, but it
  explains the errors): the registered endpoint is the proxy's data-plane
  port, and the registration carries the backend address and the proxy's
  admin API coordinates. A misconfigured registration fails the acquire
  probe with a `400`, not at first use of the slot.
- **BYOC is not offered**: instances of this category cannot be usefully
  delivered on a bare data-plane agent host (`supportsAgent()` returns
  `false` — declarative only; registration itself succeeds, but the driver
  fails fast at acquire time because a bare agent host has no Camellia
  admin-plane attributes to declare). The proxy and its admin plane must
  live in the kailash stack itself.
- Like every category, it ships disabled; a deployment enables it and
  registers at least one healthy instance before the first acquire can land
  ([Instances & Enablement](../administration/instances-and-enablement.md)).
