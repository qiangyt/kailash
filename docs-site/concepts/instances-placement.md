# Instances & Placement

This page explains the instance pool — how kailash knows which PostgreSQL,
Elasticsearch, MySQL… servers exist, how their health is tracked, and how the
engine picks one of them when you acquire a slot. It is for operators
registering capacity and for users debugging a `503` at acquire time. The
stack-side setup is covered in [Deploy Your Own](../getting-started/deploy-your-own.md).

## The instance pool

The kailash engine manages no containers itself. What it manages is a registry
of **instances** — actual database servers, brokers, browsers — stored as rows
in its meta database and loaded on startup. A slot is
always placed on one registered instance, and the slot row records which one.

In the bundled compose stack the convention is **instance name = compose
service name**: the PostgreSQL service `pg-1` is registered as the instance
`pg-1`, and so on (`es-1`, `redis-1`, `minio-1`,
`hatchet-1`, `mysql-8`, `mysql-9`, `rabbitmq-1`, `chrome-1`).

## Registration

Registering an instance is a `PUT /api/categories/{category}/instances/{name}`
call (ROOT-only) carrying the endpoint, version, capacity, admin credentials
and optional attributes. Registration is fail-fast: the engine validates the
category and version, then actually probes the endpoint with those
credentials — an unreachable instance is rejected (`400 SLOT-1012`) instead of
being parked in a broken state. Re-registering the same name is an upsert:
the row is overwritten and re-probed.

There are two ways registrations happen:

- **At stack startup** — the one-shot `kailash-init` container reads its
  environment and registers every bundled service, then exits; `docker wait
  kailash-init` checks its exit code. See [Deploy Your Own](../getting-started/deploy-your-own.md).
- **Manually, for external instances** — anything outside the compose stack
  (a MySQL on another host, a managed Elasticsearch) is registered through the
  registration API (`PUT /api/categories/{category}/instances/{name}`,
  ROOT-only), and removed with `DELETE` on the same endpoint.
  Deregistration is refused (`409 SLOT-1013`) while the instance still holds
  active slots.

`GET /api/categories` shows the pool state per category — how many instances
are registered (`instanceCount`) and how many are currently healthy
(`healthyCount`) — and `GET /api/categories/{category}/instances` lists the
instances themselves (readable by any authenticated user).

## Health probing

Every `kailash.pool.probe-interval` (default **10s**) the engine probes each
registered instance with the category driver's own check (for MySQL, a real
`SELECT 1`; the default is a TCP connect).

An instance is only flipped to DOWN after `kailash.pool.probe-failure-threshold`
**consecutive** failed probes (default 3) — a single blip (one 503 from the
management API, one GC pause) does not remove it from placement. The tolerance
window is about (threshold − 1) × probe-interval (≈ 20s by default). Setting the
threshold to `1` flips on the first failure.

A DOWN instance:

- is **removed from placement candidates** — no new slots land on it;
- is **not** deregistered — its existing slots are untouched and the row stays,
  because an instance blip is an operations event, not a reason to destroy
  accounting;
- flips back to UP **immediately** on the next successful probe, and the failure
  counter resets (recovery is not debounced; only removal is).

Only flips are logged (DOWN as WARN with the consecutive failure count, recovery
as INFO); each failure below the threshold logs one INFO line so
you can see an instance "wobbling", while a DOWN instance that keeps failing
stays silent (no log spam). The first probe runs immediately at startup rather
than after one interval.

During the strike window (before the instance is removed) an acquire can still
pick it and will see the driver-level real error (connection refused), not a
`503`; once the instance is truly down and the probe flips it, acquire reports
`503 SLOT-1010`.

## Placement: where your slot lands

At acquire time the engine runs one fixed pipeline. Tenants come first: a
USER's candidates are the healthy instances of **their own tenant** (ROOT is
the platform operator and sees the whole pool — its slots record no tenant).
What you can *read* follows the same rule: the instance list and the category
instance counts are scoped to requester-visible instances, and `totalUsed`
stays a global cross-tenant slot count. Single-tenant deployments (everything
in the built-in `default` tenant) behave exactly as before.

1. **Site sequence** — if the tenant's `sitePriority` is configured (ROOT-only
   `PUT /api/tenants`), each site forms a leg in order; unconfigured means "no
   site dimension, whole pool is one leg".
2. **Hard filters within a leg** — healthy, enabled, version match, spare
   capacity, a credential group pinned to its instance, snapshot routing
   pinned to the owning side — a candidate must pass all of them.
3. **Client affinity** — with a `clientId` on the request (see
   [Auth & Ownership](auth-ownership.md#the-clientid-placement-hint)), the
   instance that client last acquired on wins immediately if it is in the
   current leg's candidates.
4. **Weighted score** — otherwise the engine picks the smallest
   `(activeSlots + queued operations + 1) / weight`, ties go to the
   alphabetically first name. `weight` is declared by each agent for
   relative comparison *within its own pool only* — set it from your own
   load testing.
5. **Next leg, then the provider pool** — when a leg's candidates are
   exhausted (all full / unhealthy / filtered) the engine moves to the next
   site; when every leg is exhausted, a tenant with
   `providerFallback=ENABLED` falls back to the shared **provider pool** (the
   instances of PROVIDER-pool agents, no site concept) — bounded by the
   tenant's `providerSlotQuota` of active provider-pool slots. A slot served
   by the provider pool carries `provider: true` and `site: null`, so your
   tooling can tell it landed on fallback capacity. With fallback `DISABLED`
   (or the quota exhausted) the acquire fails with `409 SLOT-1022`.

Capacity is still re-checked under a row lock at the end, so two concurrent
acquires cannot oversell an instance's `capacity`.

Errors: no healthy candidate → `503 SLOT-1010`
(`NO_AVAILABLE_INSTANCE`); candidates exist but all full → `503 SLOT-1015`
(`NO_CAPACITY`); the placement pipeline refuses (fallback disabled, pinned
group unavailable, provider quota exhausted) → `409 SLOT-1022`, whose
`message` is the verbatim diagnostic sentence. Passing `whenFull: "WAIT"`
queues the request until capacity frees up instead of failing fast. Note that
every slot state — including `FAILED` — occupies capacity until the slot is
released.

## Multi-version routing

Drivers that have a version concept declare the patterns they support — the
MySQL driver declares `8.*` and `9.*` — and each registered instance carries
its concrete version. The bundled stack registers two MySQL instances,
`mysql-8` and `mysql-9`, so `version: "8.4"` in your spec routes only to
`mysql-8` and `version: "9.1"` only to `mysql-9`; omitting `version` lets
placement choose among all healthy instances of that category. A version
string the driver does not support is rejected at acquire with
`400 SLOT-1011`.

## What's next

The spec fields that steer placement (`requestedCredentials`, `version`,
`precreateResource`) are detailed in [Specs & Credentials](specs-credentials.md);
what happens to a slot after placement is in [Slots & Lifecycle](slots-lifecycle.md).
