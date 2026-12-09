---
tags: [category]
---

# Redis

A `redis` slot is one database index (0–15) on a shared Redis instance,
hardened by a per-slot ACL user: acquire wipes that db and hands you a
dedicated `slot-<slotId>` user whose password is generated server-side — the
instance admin password is never given out. There is no resource entity to
name and no credential groups; isolation is the db index, and the ACL narrows
what the credentials can do. This page is the reference for the category.

## Spec fields

`RedisSlotSpec` has exactly one category-specific field:

| Field | Type | Required | Default | Meaning |
| --- | --- | --- | --- | --- |
| `seed` | object | no | `null` | Key/value entries loaded into the db at provision; see [Seed fields](#seed-fields). |

The base spec fields apply as well: `callerApp`, `callerRun` and
`timeoutSeconds` are required everywhere — see
[Specs & Credentials](../concepts/specs-credentials.md). The three optional
engine-wide fields are deliberately restricted here:

- `requestedCredentials` — **not supported**: any non-null value is a
  fail-fast `400`. Every redis slot gets its own fresh ACL user; there is no
  sharing model.
- `precreateResource` — **not supported**: the db index itself is the
  isolation unit and there is nothing to "pre-create", so *any* non-null
  value (`true` or `false`) is a `400`. The default (`null`) does nothing.
- `version` — the driver declares `["8"]`; `null` means no version filter.

## Seed fields

`RedisSeedSpec` — the `seed` object:

| Field | Type | Required | Default | Meaning |
| --- | --- | --- | --- | --- |
| `entries` | object[] | no | `[]` | Key/value entries loaded into the db at provision, in order. Per-entry shape: |

Entry shape (`SeedEntry`):

| Field | Type | Required | Default | Meaning |
| --- | --- | --- | --- | --- |
| `key` | string | yes | — | The key name (no db prefix — the slot's db is selected for you). Null or empty is rejected with `400`. |
| `value` | string (base64) | yes | — | The value bytes. In JSON this is a **base64 string** (the DTO field is a byte array); e.g. `aGVsbG8=` for `hello`. Null is rejected with `400`. |
| `ttlSeconds` | integer | no | `null` | Expiry in seconds (`EXPIRE` after `SET`); `null` = no expiry. |

## Credentials and connecting

The acquire response carries:

- `resourceName` — the db index as a decimal string, e.g. `"3"`.
- `connection` — the structured connection: `scheme: redis`, `host`/`port`,
  `db` (your db index) and `channelPrefix` (a random `kg_<8hex>` prefix — the
  `<8hex>` part is 8 random hexadecimal characters, derived by kailash; pub/sub
  channels are restricted server-side to patterns derived from it, see
  [Notes](#notes)).
- `urls` — ready-made connection strings, computed fresh on every response:
  `redis` (no credentials) carries the `/db` segment, `redisAuth` adds the
  credentials as URL userinfo:

  ```text
  redis://slot-slot-V1StGXR8-Z5jdHi6B-myT:<password>@<your-host>:46379/3
  ```
- `credentials` — `username` + `password` of the per-slot ACL user. The
  username is `slot-<slotId>` — with a slotId of
  `slot-V1StGXR8-Z5jdHi6B-myT` the username is
  `slot-slot-V1StGXR8-Z5jdHi6B-myT` (yes, doubled prefix). The password comes
  from Redis's own `ACL GENPASS`.
- `status`, `expiresAt` — the usual slot bookkeeping.

Two connection rules that bite if ignored:

1. **Always AUTH with both username and password.** The slot user is not the
   `default` user — a password-only AUTH (single-argument, or a
   `redis://:<password>@...` URL) authenticates against `default` and fails
   with `WRONGPASS` (`redisAuth` already carries the two-argument form).
2. **Select your db.** The `redis`/`redisAuth` urls already carry the `/db`
   segment; if your client ignores the URL db (e.g. Lettuce), `SELECT` the db
   number from `connection.db` after connecting — `SELECT` is deliberately
   allowed for slot users.

## Minimal example

Acquire with an inline seed — one call lands you at `PROVISIONED`:

```bash
curl -sS -u <user>:<password> -X POST http://<your-host>:48080/api/slots \
  -H 'Content-Type: application/json' \
  --data @- <<'JSON'
{"spec":{"category":"redis","callerApp":"my-suite","callerRun":"run-001","timeoutSeconds":900,
 "seed":{"entries":[{"key":"greeting","value":"aGVsbG8=","ttlSeconds":300}]}}}
JSON
```

Response `200` (values abbreviated):

```json
{
  "slotId": "slot-V1StGXR8-Z5jdHi6B-myT",
  "category": "redis",
  "resourceName": "3",
  "connection": {
    "category": "redis", "scheme": "redis",
    "host": "<your-host>", "port": 46379, "db": 3, "channelPrefix": "kg_a1b2c3d4"
  },
  "urls": {
    "redis": "redis://<your-host>:46379/3",
    "redisAuth": "redis://slot-slot-V1StGXR8-Z5jdHi6B-myT:<password>@<your-host>:46379/3"
  },
  "credentials": { "username": "slot-slot-V1StGXR8-Z5jdHi6B-myT", "password": "..." },
  "status": "PROVISIONED",
  "expiresAt": "2027-01-01T12:15:00Z"
}
```

Use it — `urls.redisAuth` is the `redis-cli -u` argument below:

```bash
redis-cli -u 'redis://slot-slot-V1StGXR8-Z5jdHi6B-myT:<password>@<your-host>:46379/3' GET greeting
"hello"
```

Release when done — the db is flushed and the ACL user deleted:

```bash
curl -sS -u <user>:<password> -X DELETE \
  'http://<your-host>:48080/api/slots/slot-V1StGXR8-Z5jdHi6B-myT'
```

## Notes

- **Acquire wipes the db.** The assigned db index is cleaned with `FLUSHDB`
  at acquire before anything is seeded — you always start from an empty db.
  Release flushes it again and deletes the ACL user, so nothing carries over
  to whoever gets that db index next.
- **What the ACL narrows.** The slot user starts from all commands
  (`+@all`, keys `~*`) minus a deny list: cross-db data movement (`SWAPDB` /
  `MOVE` / `MIGRATE` / `COPY`), sniffing/exfiltration/privilege escalation
  (`MONITOR` / `SYNC` / `PSYNC` / `ACL`), instance operations (`CONFIG` /
  `DEBUG` / `MODULE` / `SHUTDOWN` / `SLAVEOF` / `REPLICAOF` / `FUNCTION`),
  `FLUSHDB` / `FLUSHALL` (cleanup goes through kailash, not the slot), and
  the dangerous `CLIENT` subcommands (`KILL` / `PAUSE` / `UNPAUSE` /
  `NO-EVICT` / `NO-TOUCH`). Isolation between slots is the db index
  discipline; the ACL guards the command surface, not the key space.
- **Pub/sub channels** are restricted to the slot's own prefix: only channels
  matching `events:<channelPrefix>:*` or `t:*:events:<channelPrefix>:*` are
  permitted.
- **Capacity is 16 slots per instance** (db indexes 0–15, a protocol hard
  limit); a 17th concurrent acquire on a full instance fails with `503`.
- **Snapshots** capture every key in the db (serialized value bytes plus its
  remaining TTL) and restore re-loads them with TTLs intact. Payload capped at
  `kailash.plugin.redis.snapshot-max-bytes` (default 512 MB) — over-limit
  snapshots fail fast instead of being silently truncated. See
  [Snapshots](../concepts/snapshots.md).
