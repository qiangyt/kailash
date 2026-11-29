# Snapshots

This page explains snapshots — capturing a slot's data into a long-lived
template, stamping out new slots from it in one call, and the ownership and
quota rules around both. It is for users who want every test run to start
from the same prepared dataset. The hands-on walk-through is steps 4–6 of
[Your First Slot](../getting-started/first-slot.md).

## A snapshot is a template

`POST /api/slots/{slotId}/snapshot` captures the slot's data — for PostgreSQL,
the table definitions and row data of the slot's schema — into a payload file
stored by the **agent that owns the slot's instance** (one file per snapshot
under the agent's `agent.snapshot.dir`; the engine keeps only the metadata
row). Snapshot ownership follows the instance: every snapshot records its
owning `agentId`, and the payload never leaves that agent's host.

One flag decides what kind of snapshot you get, and it is part of the request
body: **`autoDeleteOnRelease` (default `true`)**. With the default, the
snapshot is a *release-scoped baseline* — it is deleted automatically when the
slot is released, whether by an explicit `DELETE /api/slots/{slotId}` or by
the slot-TTL sweeper reaping an expired slot. That is the right choice for
per-test reset baselines (the common case): nothing leaks even if the test
runner is killed mid-run. Pass **`"autoDeleteOnRelease": false`** and the
snapshot becomes a *template*: the payload survives restarts and,
crucially, the **release of its source slot** — an independent object, not a
sidecar of the slot it came from.

To use one as a template, add `snapshotId` to a normal acquire:

```json
{"spec": {"category": "postgresql", "schemaSuffix": "replay",
          "callerApp": "my-suite", "callerRun": "run-002", "timeoutSeconds": 900},
 "snapshotId": "snap-k7Fj3KcYx0mQ9pL2wN8aB"}
```

The response is a brand-new slot — new `slotId`, new random resource name,
new per-slot credentials — already at `PROVISIONED`, with the snapshot's
contents inside. One call replaces the acquire → provision sequence. (Drivers
get this as a standard composition — create the shell, then restore into it; if
the restore fails the shell is torn down again, so nothing half-made leaks.)

The guard rails, all checked before anything is created: the snapshot must
exist and be yours (or be ROOT-visible) — anything else gets the same
`404 SLOT-1018` — be finished — a still-creating snapshot is `409 SLOT_TRANSITIONAL`, retry later
— and its category must match your spec's category (`400`). One more
per-category rule: categories without template-distribution support (chrome,
hatchet) reject the request with `501 SLOT-1020`.

## Snapshot + seed: fixed order

You can pass both a `snapshotId` and an inline `seed` in the same acquire. The
order is fixed: **snapshot first, seed after** — the snapshot lays the base,
your seed applies increments on top. The result is still a single slot at
`PROVISIONED`.

## Lifecycle: release-scoped by default, explicit opt-in for templates

The two kinds of snapshot have opposite lifecycles:

- **Baseline (`autoDeleteOnRelease: true`, the default)** — deleted together
  with its source slot, on every slot-teardown path: an explicit `release`
  and the sweeper's TTL reap of an expired slot. Leak-proof by construction:
  even a killed test runner leaves nothing behind beyond the slot's own TTL
  (capped, default 1h). To keep a snapshot's data after the slot is gone, take
  it as a template instead.
- **Template (`autoDeleteOnRelease: false`)** — deliberately decoupled from
  slot housekeeping: `release` does **not** cascade, the snapshot itself has
  **no TTL**, and the only reclaim path is an explicit
  `DELETE /api/snapshots/{snapshotId}` by the owner (or ROOT).

Because templates never auto-delete, their creation is guarded by **per-owner
quotas** instead of expiry: `kailash.snapshot.max-per-owner` (count, default
**20**), `kailash.snapshot.max-bytes-per-owner` (bytes, unlimited by default),
and the global backstop `kailash.snapshot.max-total-bytes` (default **20 GB**).
Leaving all three keys unconfigured does not mean "no limit": the count and
global-bytes defaults still apply, so an authenticated user cannot fill the
disk by taking snapshots over and over. Raise a limit by configuring a larger
value explicitly. When a limit is hit, creation is rejected with `400 SLOT-1019`
and the error message points you at `DELETE` — quotas only ever refuse new
snapshots, they never evict existing ones.

## Visibility: strictly private

Every snapshot records its owner (the slot's owner at creation time). Only the
owner — or ROOT — can see it, restore it, acquire from it, or delete it; a
snapshot whose owner row is gone is ROOT-only. Existence itself is private:
an unknown id and someone else's snapshot both get the identical `404
SLOT-1018` — there is no way to tell "exists but not yours" from "does not
exist" (anti-enumeration).

## The payload carries full structure

A snapshot is restorable onto a fresh, empty resource, so it must carry
structure, not just rows. Each driver captures it with the database's own
native dump tooling, so what you snapshotted is what a new slot gets —
constraints, indexes, views, types, defaults and all:

- **PostgreSQL** runs `pg_dump --schema-only` on the slot's schema, so identity
  columns, primary/foreign/unique/check constraints, indexes, views, custom
  types (enum/domain/composite), generated columns and comments all round-trip;
  the data itself is streamed via COPY. Template distribution rewrites the
  source schema name to the new slot's, so references never point back at the
  template.
- **MySQL** runs `mysqldump --single-transaction` (schema + routines +
  triggers + events) with an online consistent read, and rewrites the source
  database name everywhere it appears — including inside foreign-key
  REFERENCES clauses and view/routine bodies.
- **MinIO** snapshots object content, contentType, user metadata
  (`x-amz-meta-*`) and object tags (current object versions only; bucket
  configuration stays on the acquire/spec side).
- **RabbitMQ** snapshots topology (exchanges/queues/bindings with their
  arguments), not messages.
- **Redis** snapshots every key with its serialized value and remaining TTL.
- **Elasticsearch** snapshots documents plus index structure (aliases are
  consumer-owned and are not recreated).

Distribution (acquire-with-snapshot) is supported for every category except
Chrome and Hatchet, which answer `501 SLOT-1020`. Snapshots taken by older
versions (payload without schema DDL) still restore into a slot
that already has the tables; they cannot be used as templates.

PostgreSQL snapshots support schemas with **bidirectional foreign-key
cycles** — table A referencing B while B references A back. This is a legal,
common shape (ORM frameworks such as Django and Rails generate it), not a
data problem. At export time, the tables of each cycle are captured together
as one batch (the order inside a batch does not matter), while the batches
themselves still follow the parents-before-children order of the foreign-key
dependencies. At restore time, a cycle batch whose foreign keys are all
deferrable is loaded with constraint checking deferred until the batch
completes; a batch containing non-deferrable foreign keys has its cycle
constraints dropped before loading and re-created from the definitions
stored in the snapshot once the rows are in. Schemas without cycles behave
exactly as before.

## restore vs acquire-with-snapshot: which one do I want?

`POST /api/snapshots/{id}/restore` always rolls **the snapshot's own source
slot** back to the snapshot's data — it is a slot-level checkpoint (undo this
slot's changes since the snapshot). It cannot target a different slot, by
design: cross-slot stamping is the job of **acquire-with-snapshot** (pass
`snapshotId` on acquire), which creates a brand-new slot from the template and
goes through the full acquire path (capacity, placement, ownership).

Because the payload lives on the owning agent's disk, ownership also steers
placement: an acquire carrying a `snapshotId` only considers instances of the
snapshot's owning agent (the agent reads the file locally when restoring); if
that agent has no healthy, compatible instance the acquire fails with `409
SLOT-1021` rather than re-homing the snapshot to another agent. Restore
likewise requires the slot and the snapshot to share the same owning agent
(`400` otherwise). The engine keeps the agent's payload directory reconciled —
it pushes the authoritative snapshot-ref list to each agent, and files no
longer in it are treated as orphans and cleaned up.

A common mistake: calling restore expecting it to fill a *new* slot. If your
slot is not the snapshot's source slot, restore is not your tool — acquire
with the `snapshotId` instead. (Drivers that need the distinction in their own
APIs: `SlotDriver.restore` targets whatever slot the engine passes it — the
source slot on the restore endpoint, the fresh slot on
acquire-with-snapshot.)

### Restore is data-level, not a clean reset

Restore reloads **data**, not structure. For each table that existed at snapshot
time the engine truncates it (structure kept) and reloads the snapshot's rows,
then resets sequences — it never executes CREATE/DROP TABLE DDL. (One narrow
exception: a foreign-key cycle batch containing non-deferrable constraints has
those constraints dropped and re-added around the row load.) Two consequences
follow:

- **Objects created after the snapshot stay.** A table, view or anything else
  you added to the schema after taking the snapshot is not in the snapshot's
  payload, so restore neither drops it nor touches it.
- **Structural drift fails loudly.** If you `ALTER`ed a snapshotted table after
  the snapshot (added, dropped or retyped columns), the reload's column list no
  longer matches the table and the restore fails (`500 SLOT-1007`) instead of
  guessing. Need a truly clean slate? Release and acquire again (optionally
  from a snapshot template).

## Restore timeout budget

Restore is dispatched as **two ordered instructions to the agent, split by
credential channel**: an admin step (shell parameters, instance admin
credentials) followed by a slot step (the slot's own credentials). Each
instruction gets its own wait budget — the per-operation default is **1800
seconds** (`kailash.agent.operation-timeouts.restore` overrides it) — the
nominal wait budgets of the two instructions total 3600 seconds (not a strict
wall-clock bound: each step's wait adds a 1-second result-fetch margin and
journal-write overhead on top of the budget). In practice every driver
concentrates the actual re-load in one step and uses the other for clearing
or no-ops — PostgreSQL/MySQL/Redis restore in the admin step;
Elasticsearch/MinIO re-load and RabbitMQ topology replay in the slot step —
so the real total stays close to a
single step's budget. Under that instruction budget, drivers apply two
finer-grained IO limits of their own (whichever fires first): a per-HTTP-request
timeout (for Elasticsearch: 10 seconds for light requests, 120 seconds for bulk
and paged search, fixed in driver code) and a driver-level wait for the whole step
(300 seconds). Both are far below the instruction budget, so a large restore does
not wait the full 1800 seconds to fail — the request-level or step-level limit
fires first and the step fails through its normal path. Acquire-with-snapshot is one instruction (the agent
chains the two restore phases internally) and therefore one 1800s budget,
timed as a restore.
>>>>>>> 58ff74f20faba084c964f768bc24c3e5793a1fa3

## What's next

Who may call these endpoints and how identity is established is covered in
[Auth & Ownership](auth-ownership.md); the slot states a snapshot operation
moves through are in [Slots & Lifecycle](slots-lifecycle.md).
