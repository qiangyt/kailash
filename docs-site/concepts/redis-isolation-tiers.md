# Redis Isolation Tiers

There are three redis categories, one per isolation model: `redis` (the
original direct connection), `redis-pinned` (db pinned through a proxy) and
`redis-ns` (key-prefix namespace through a proxy). They coexist — existing
consumers are never forced to migrate — and they differ in exactly one
question: **what stops a slot credential from touching someone else's
data?** This page compares the three answers side by side and describes what
moving between tiers involves. The per-category references:
[Redis](../categories/redis.md) ·
[Redis (Pinned)](../categories/redis-pinned.md) ·
[Redis (Namespace)](../categories/redis-ns.md).

## The three answers to one question

- **`redis` — discipline.** The slot is a db index guarded by an ACL user.
  The ACL narrows the *command* surface, but the *key space* is every db on
  the instance: a credential holder who sends `SELECT <other-db>` lands
  there. Isolation holds because well-behaved clients connect to their own
  db — not because the server enforces it.
- **`redis-pinned` — a pinned route.** You connect to a proxy that carries
  each slot's connections to one fixed db on the backend. `SELECT` is
  answered locally by the proxy and never reaches the backend; the backend
  ACL denies it regardless. Keys cross the proxy **unchanged** — only
  channels are rewritten. A credential physically cannot reach another db.
- **`redis-ns` — a rewritten prefix.** You connect to a proxy that stores
  everything you touch under `1|<slotId>|` on a shared keyspace and hides
  the prefix from you. The converter covers keys and channels, in commands,
  in replies, and inside transactions. A credential can only ever address
  its own prefix — with one documented leak (script-side key-*name*
  enumeration, below).

All three tiers share the same credential model (per-slot ACL user,
server-generated password, username + password AUTH) and the same
lifecycle (acquire wipes, release cleans everything). The threat model is
identical too: the tiers defend against a **malicious slot-credential
holder** reaching other tenants' data. They do not defend the instance
against its own host operator, the kailash administrator, or anything that
can reach the backend network directly; and none of them provides usage
isolation (per-slot CPU, memory, connections or QPS are unlimited).

## Side by side

| | `redis` | `redis-pinned` | `redis-ns` |
| --- | --- | --- | --- |
| You connect to | the Redis instance | a proxy's data port | a proxy's data port |
| Key isolation | db index — enforced by client discipline | db pinned in the route; `SELECT` answered locally, backend denies it | physical prefix `1|<slotId>|`, rewritten both ways |
| Key names on the wire | yours | yours (unchanged) | prefixed (hidden from you) |
| Channel isolation | you concatenate the `channelPrefix` the response gives you | proxy rewrites channels | proxy rewrites channels |
| `channelPrefix` in responses | `kg_<8hex>` | `null` | `null` |
| `resourceName` | db index, e.g. `"3"` | db index, e.g. `"3"` | the slotId |
| db in client URL | required (`/3`) | ignored | ignored |
| `EVAL` / `EVALSHA` | available | **registered Lua rules only** — Redisson's script families are pre-registered; anything else is rejected | available — scripts can enumerate other slots' key *names* and counts, never their values |
| `PUBSUB` management queries | available | denied (direct and inside Lua) | denied (direct and inside Lua) |
| `MULTI` / `EXEC` | available | available | available |
| Capacity per instance | 16 (db indexes 0–15) | 16 (db indexes 0–15) | operator-declared (no db-index ceiling) |
| `forceDrop=false` release | allowed (row-only delete) | rejected — `400 SLOT-1024` | rejected — `400 SLOT-1024` |
| BYOC (agent-registered instances) | supported | not offered | not offered |

## Choosing a tier

- **Stay on `redis`** when your consumers are trusted code doing normal
  test work and the 16-per-instance ceiling is fine. It is the only tier
  with zero proxy in the path and zero restrictions on scripts; it is also
  the only tier whose isolation is not server-enforced.
- **Move to `redis-pinned`** when slot credentials may be held by
  untrusted code and data confidentiality must be enforced server-side,
  *and* your Lua usage is Redisson-shaped (locks and friends) or
  script-free. The registered-rules-only EVAL is the price of "keys are
  never rewritten": the proxy cannot tell a script's `KEYS[2]` from a
  channel, so it refuses to guess.
- **Move to `redis-ns`** when you need server-enforced isolation *and*
  arbitrary scripts or more than 16 slots per instance, and your
  co-tenants seeing your key *names* (never values) is acceptable. The
  script boundary is the honest cost of running Lua inside a shared
  keyspace: Redis ACLs do not filter script return values.
- If neither trade is acceptable, run separate instances — isolation by
  deployment is always the fourth option.

## What migration involves

Moving a consumer from `redis` to `redis-pinned` or `redis-ns` touches
connection setup and a few habits — the acquire/release calls themselves
are unchanged:

1. **Change the `category`** in the acquire spec. Field shape is the same:
   a `seed.entries` list of `key`/`value`/`ttlSeconds` (ns expects logical
   keys — no prefix).
2. **Point the client at the response's `endpoint`** — it is now the proxy
   (`redis://<host>:<proxy-port>`). Drop the `/db` suffix from the URL and
   any `SELECT` logic: both proxy tiers answer `SELECT` locally (`+OK`) and
   it never reaches the backend (the pinned tier routes to one fixed db; the
   ns tier keeps everything in db0 — an in-script `SELECT` is additionally
   denied there by the backend ACL).
3. **Delete the channel-prefix plumbing.** On `redis` you concatenate the
   response's `channelPrefix` into your channel names; on both proxy tiers
   `channelPrefix` is `null` and you use bare channel names — the proxy
   namespaces them.
4. **Re-check every Lua script** if moving to `redis-pinned`: anything
   outside the pre-registered Redisson families fails with
   `ERR lua script is not registered` until an operator registers a rule
   for it. On `redis-ns` scripts run, but audit them for the key-name
   boundary.
5. **Always release with `forceDrop=true`.** Both proxy tiers reject
   `forceDrop=false` with `400 SLOT-1024`.
6. **Snapshots do not cross tiers.** A snapshot taken on one tier restores
   into slots of that tier (same-category rollback and distribution); plan
   a data reload if you need to move a dataset across tiers.

Nothing about ownership, TTLs, the sweeper or the probe endpoints changes —
those are category-independent ([Slots & Lifecycle](slots-lifecycle.md)).
