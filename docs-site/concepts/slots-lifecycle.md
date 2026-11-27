# Slots & Lifecycle

This page explains the slot state machine — the eight states every slot moves
through, the TTL rules, and the sweeper that reclaims expired or stuck slots.
It is for anyone who wants to predict what a slot will do, or understand why
an API call returned 409. The walk-through version of this material is
[Your First Slot](../getting-started/first-slot.md).

## The eight states

A slot is a row in the engine's meta database with a `status` column. Three
states are **steady** (the slot is sitting still, waiting for you) and five
are **transitional** (a driver operation is in flight on it):

| State | Kind | Meaning |
| --- | --- | --- |
| `ALLOCATED` | steady | The shell exists (e.g. the schema is created) but nothing has been seeded yet. |
| `PROVISIONED` | steady | Seeding finished; the slot is ready to use. |
| `FAILED` | steady | Seeding failed; terminal — clean up with `release`. |
| `ALLOCATING` | transitional | Acquire accepted; the driver is creating the resource shell. |
| `PROVISIONING` | transitional | Provision accepted; the driver is applying your seed. |
| `RELEASING` | transitional | Release accepted; the driver is tearing down the underlying resource. |
| `SNAPSHOTTING` | transitional | A snapshot is being captured; the slot's data plane is untouched. |
| `RESTORING` | transitional | A snapshot is being restored into the slot; the slot is temporarily unusable. |

The transitions:

- **acquire** → `ALLOCATING` → `ALLOCATED` (no seed given) or `PROVISIONED`
  (seed given inline)
- **provision** → `ALLOCATED` → `PROVISIONING` → `PROVISIONED`, or `FAILED`
  on driver error
- **release** → any steady state → `RELEASING` → the row
  is physically deleted, together with the underlying resource (schema,
  index, bucket, vhost, …) — there is no row-only path
- **snapshot / restore** are state-neutral detours: the engine records the
  previous status, flips to `SNAPSHOTTING` / `RESTORING`, and returns to the
  previous status when done — an `ALLOCATED` slot is never "promoted" by a
  failed restore.

## TTL: every slot has a deadline

`timeoutSeconds` is **required** in the acquire spec — there is no "never
expires":

- Omit it → `400 wxcount.validation.failed` (bean validation rejects the
  request before it reaches the engine).
- Pass 0, a negative number, or a value over the cap →
  `400 kailash.invalid_argument`. The cap is the server-side
  `kailash.slot.max-timeout` (default **1h**).

The engine computes `expiresAt` (visible in every slot response) as
acquire-acceptance time plus the TTL. TTL is a backstop, not a plan — release
slots proactively when your test is done, and size each acquire's TTL to what
that test actually needs.

## The sweeper

A background sweeper runs every `kailash.slot.scan-interval` (default **60s**)
and does two things:

1. **Expiry reclaim** — every slot whose `expiresAt` has passed is released
   automatically, with the same semantics as a manual
   release: the underlying resource (schema, index, bucket…) is deprovisioned
   and the audit event is recorded with trigger source `SWEEPER`. (A slot
   caught mid-transition when its deadline passes is skipped for that round
   and converged by the second leg instead.)
2. **Transition reconcile** — a row stuck in a transitional state longer than
   `kailash.slot.transition-reconcile` (default **10min**) means the engine
   crashed mid-IO. The sweeper converges it: `ALLOCATING`/`RELEASING` rows are
   deprovisioned and deleted, `PROVISIONING` becomes `FAILED`, and
   `SNAPSHOTTING`/`RESTORING` return to their recorded previous status.

Slot metadata lives in the meta database, not in memory — a kailash restart
loses nothing, and the sweeper simply resumes its rounds.

## Why you sometimes get 409 SLOT_TRANSITIONAL

Any non-read-only operation on a slot that is in a transitional state fails
with `409 SLOT_TRANSITIONAL` (SLOT-1017). The semantics are **retry later**:
the in-flight operation will finish and the slot will settle into a steady
state on its own. It is deliberately a different code from
`SLOT_STATE_CONFLICT` (SLOT-1002), which means the current state simply does
not allow the operation (e.g. provisioning an already-`PROVISIONED` slot) and
will *never* heal by waiting.

## Why a slow driver does not block the API

Each write runs in three steps: the slot is flipped into its transitional
state, the driver's IO runs (creating schemas, applying seeds, dropping
resources), then the final state is settled. The driver's IO holds no
database locks, so an acquire whose driver takes 20 seconds never blocks API
calls on other slots. The transitional states above are exactly the visible
trace of a step being in flight.

## Connecting: `connection` and `urls`

Every slot response (the acquire response and every list row) tells you how
to reach the resource with two fields:

- **`connection`** — the structured facts: common fields
  `scheme`/`host`/`port` plus per-category fields (`database`/`searchPath`
  on PostgreSQL, `db`/`channelPrefix` on redis, `vhost` on rabbitmq, ...).
  The shape is polymorphic, keyed by its own `category` discriminator. If
  your client cannot use a ready-made URL, build the connection from these
  fields — do not parse URL strings.
- **`urls`** — ready-made connection strings computed from `connection` +
  `credentials` on every response (never persisted). Pick the key matching
  your client (`jdbc` for a JDBC driver, `libpq`/`libpqAuth` for psql,
  `sqlalchemyPsycopg2` for SQLAlchemy, `ws` for a CDP client, ...) and use
  it as-is. Plain keys carry no credentials — pass
  `credentials.username`/`password` separately; the same key with an `Auth`
  suffix carries them inside the URL.

Which keys exist and which client each key fits is category-owned: the full
per-key table is on each [category page](../categories/postgresql.md), and
`describe_category` returns the same usage notes at runtime. A few keys have
client-specific caveats (asyncpg rejects PostgreSQL URL `options`; the Go
MySQL driver rejects `mysql://` URLs; MinIO needs path-style addressing;
CDP clients want the chrome `ws` key) — each category page names them.

## One command channel: the agent

Driver IO never runs in the engine process. Every slot operation — acquire,
provision, release, snapshot, restore, the slot-level probes — is dispatched
through a single resolver to the agent that owns the slot's instance, in one
of two hosting forms:

- **Separate agent** (split deployment): the engine serializes the typed
  parameters and sends the instruction over the agent's reverse JSON-RPC
  WebSocket; the agent executes it against the resource and returns the
  result on the same connection. Instructions are journaled server-side, so
  a crashed engine can reconcile in-flight operations on restart.
- **Embedded agent** (all-in-one deployment, `kailash.agent.embedded=true`):
  the agent kernel runs inside the engine's JVM and the dispatch is a direct
  in-process method call — zero serialization, zero network.

The observable lifecycle is identical in both forms; the embedded form simply
skips the wire. One operational consequence: if the owning agent is offline
(a split deployment whose WebSocket is down), any write on its slots fails
fast with `503 AGENT-1003` (`kailash.agent.disconnected`) — no buffering, no
waiting — and resolves itself when the agent reconnects.

## What's next

Where a slot lands is decided by the instance pool — see
[Instances & Placement](instances-placement.md); the fields you pass at
acquire are covered in [Specs & Credentials](specs-credentials.md).
