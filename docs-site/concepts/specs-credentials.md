# Specs & Credentials

This page explains the acquire spec — the polymorphic `SlotSpec` you send at
acquire, its three optional engine-wide fields, and the credential-group
model behind `requestedCredentials`. It is for users writing acquire calls and
for anyone reading a plugin's spec DTO. Concrete per-category fields (like
PostgreSQL's `schemaSuffix`) live in the Categories chapter; the base fields
`callerApp`, `callerRun` and `timeoutSeconds` are introduced in
[Your First Slot](../getting-started/first-slot.md) and
[Slots & Lifecycle](slots-lifecycle.md).

## One spec, many categories

`SlotSpec` is a polymorphic type: the JSON `category` discriminator decides
which plugin DTO your spec is parsed as (`"category": "postgresql"` → the pg
plugin's spec, and so on). The engine knows no concrete spec class itself —
each plugin registers its DTOs at startup — which is why adding a category
never touches the engine. Every spec carries the common base fields
(`callerApp`, `callerRun`, `timeoutSeconds`) plus its category-specific ones,
and three **optional** engine-wide fields described below.

## `requestedCredentials` — join a credential group

By default every slot gets its own fresh account. Passing
`requestedCredentials` with a `username` + `password` instead puts the slot
into a **credential group** identified by that username: all slots in the
group share one account on the infrastructure (one database role, one
namespace) — which is exactly what you want when a test suite needs several
resources reachable with the same login.

Rules that matter:

- The first acquire with a given username **creates** the group with the
  password you passed; later acquires with the same username must present the
  **same** password, or the request is rejected with `400` — a group can never
  have two passwords.
- Groups are per category, per instance **and per tenant** (`tenantId`;
  platform/ROOT runs in its own namespace): the same username on two instances
  or in two tenants is two different groups. A tenant can never join another
  tenant's group, and no request ever exposes another tenant's
  password-verification signal. One boundary lives below the ledger: the
  underlying account is unique per physical instance — on a shared instance
  (for example a provider-pool instance) a name already held by another tenant
  is rejected with `400 ... already exists on the instance` (anti-overwrite),
  never silently shared. Because the group's account physically exists on one
  instance, all group slots are pinned there (see
  [Instances & Placement](instances-placement.md)).
- Creating a new group rejects passwords on the built-in top-100 weak-password
  blacklist with `400`. Five password mismatches for the same
  `(tenant, category, instance, username)` within five minutes lock further
  join attempts for five minutes, answered with the same `400` as a mismatch.
- Reserved infrastructure account names (`root`, `admin`, `elastic`,
  `postgres`, `kailash`, `default`, …) and internal derived prefixes (`ku_`,
  `kr_`, `kg-`, `ku-`, `kp-`, `kg_`) are rejected as
  `requestedCredentials.username` with `400`.
- Support matrix: `minio`, `postgresql`, `elasticsearch`, `mysql` and
  `rabbitmq` support groups. `redis`, `hatchet`, `chrome` and `demo` do not —
  a non-null `requestedCredentials` there is a fail-fast `400`, never silently
  ignored.

## `precreateResource` — when the resource is materialized

A tri-state Boolean controlling whether the driver creates the primary
resource (schema, bucket, index…) at acquire time:

- `null` (omitted) — the driver default. For Elasticsearch that is "create the
  index only if `indexConfig` is given"; for MinIO "do not create the bucket";
  for PostgreSQL/MySQL/hatchet/RabbitMQ the resource is always created because
  the application consumes it directly.
- explicit `true` / `false` — consumer override.
- Drivers that cannot honor an override fail fast with `400` rather than
  ignoring it: `redis` has no resource entity at all, `chrome` and `demo` have
  no primary-resource semantics, and the always-created categories reject
  `false`.

## `version` — pick a resource version

An optional version string (e.g. `"8.4"` for MySQL). The engine validates it
against the category's registered version list (each agent reports its local
driver's `supportedVersions()` with every instance it declares) and uses it as
a placement filter — your slot lands only on a healthy instance running a
matching version. The routing story is in
[Instances & Placement](instances-placement.md); `null` means "the plugin's
default version", i.e. no filter.

## How a credential group lives and dies

Group bookkeeping is a counter, maintained by the engine together with the
driver:

1. **join** — at acquire, the engine looks up the username on the target
   instance: found → verify password, reuse; absent → create the group row
   with count 0 (the driver then creates the real account/role in the
   infrastructure).
2. **confirm** — only after all infrastructure operations succeed is the
   counter incremented; a failure in between abandons the half-made group.
3. **leave** — at release, the counter is decremented; when it returns to
   zero the group row is removed and the driver drops the account/role.

So group credentials exist exactly as long as some live slot needs them — no
orphaned accounts, no premature deletion while a sibling slot is still using
them.

## The "random name + per-slot credential" paradigm

Across the data-plane plugins the same isolation pattern repeats:

- the driver derives a **random resource name** — `kg_<8hex>` plus your
  optional suffix for PostgreSQL schemas, for example — so parallel slots
  never collide even within one instance;
- the slot gets **its own credentials** (a dedicated database role, an ACL
  user, a token), never the instance admin account;
- extra privileges are **not granted by default** — drivers expose explicit
  request flags (PostgreSQL's and MySQL's `createSchemaPrivilege`) that stay
  off unless you ask, so a slot can do exactly what the test needs and no
  more. Elasticsearch no longer has such a flag: its template capability is
  declarative (`templates` installed by kailash, the slot user gets no cluster
  privileges) — see the [Elasticsearch category](../categories/elasticsearch.md).

The admin side of the channel is locked down the same way. What an instance
declaration in the owning agent's `agent.yml` calls
`admin-username`/`admin-password` should be a **least-privilege account** —
just enough to manage the slot resources under its prefix and create/drop slot
accounts (for example PostgreSQL gets `CREATEROLE` + database-level `CREATE`,
not `SUPERUSER`). Declaring a true superuser works, but it hands the
long-running agent far more power than slot lifecycle needs. hatchet and
rabbitmq are the documented exceptions — neither upstream
offers a finer permission model.

## What's next

What a snapshot preserves of all this — data, DDL, but not credentials — is
covered in [Snapshots](snapshots.md).
