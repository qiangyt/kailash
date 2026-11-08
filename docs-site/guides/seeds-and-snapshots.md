---
tags: [guide]
---

# Seeds & Snapshots

This page is the practical workflow for giving every test run the same
prepared dataset in one call: **seed once, snapshot the seeded slot, then
acquire from that snapshot forever after**. The concepts behind it —
visibility rules, the DDL payload, why snapshots outlive their slots — are in
[Snapshots](../concepts/snapshots.md); this page is the recipe.

## The main line: seed → snapshot → stamp out

**Step 1 — acquire with an inline seed.** The seed rides in the spec, so the
slot lands at `PROVISIONED` already loaded:

```bash
curl -sS -u <user>:<password> -X POST http://<your-host>:18080/api/slots \
  -H 'Content-Type: application/json' \
  --data @- <<'JSON'
{"spec":{"category":"postgresql","schemaSuffix":"base","callerApp":"my-suite","callerRun":"run-001","timeoutSeconds":900,
 "seed":{"seedSql":[
   "CREATE TABLE t (id INT PRIMARY KEY, name VARCHAR(50))",
   "INSERT INTO t VALUES (1, 'alpha'), (2, 'beta')"]}}}
JSON
```

**Step 2 — snapshot it as a template.** `POST /api/slots/{slotId}/snapshot`
with `autoDeleteOnRelease: false` captures the slot's data (for PostgreSQL:
table definitions plus rows) into the server-side snapshot store as a
long-lived template. (Without the flag the default is `true`: the snapshot
would be deleted together with the slot in step 3 — release-scoped baselines
are the default, templates are opt-in.)

```bash
curl -sS -u <user>:<password> -X POST \
  http://<your-host>:18080/api/slots/slot-V1StGXR8-Z5jdHi6B-myT/snapshot \
  -H 'Content-Type: application/json' \
  -d '{"autoDeleteOnRelease": false}'
```

```json
{ "snapshotId": "snap-k7Fj3KcYx0mQ9pL2wN8aB", "slotId": "slot-V1StGXR8-Z5jdHi6B-myT", "createdAt": "2027-01-01T12:10:00Z", "autoDeleteOnRelease": false }
```

**Step 3 — release the source slot.** Snapshots created with
`autoDeleteOnRelease: false` are independent objects: the release does not
cascade, the snapshot stays.

**Step 4 — from now on, acquire from the snapshot.** Add the top-level
`snapshotId` to an ordinary acquire:

```bash
curl -sS -u <user>:<password> -X POST http://<your-host>:18080/api/slots \
  -H 'Content-Type: application/json' \
  --data @- <<'JSON'
{"spec":{"category":"postgresql","schemaSuffix":"run","callerApp":"my-suite","callerRun":"run-002","timeoutSeconds":900},
 "snapshotId":"snap-k7Fj3KcYx0mQ9pL2wN8aB"}
JSON
```

The response is a brand-new slot — new `slotId`, new random schema, new
credentials — already at `PROVISIONED` with the snapshot's contents inside.
One call replaces acquire → provision → seed, which is why this is the fast
path for "every run starts from the same dataset".

## Snapshot + seed in one acquire

You can pass both `snapshotId` and an inline `seed` together. The order is
fixed: **snapshot first, seed after** — the snapshot lays the base, your seed
applies increments on top. Still one call, still `PROVISIONED`.

## Guardrails you will meet

All checked before anything is created:

- unknown snapshot id, or one owned by someone else → the identical `404
  SLOT-1018` (existence itself is private — anti-enumeration);
- snapshot still being created → `409 SLOT_TRANSITIONAL`, retry shortly;
- snapshot's category ≠ your spec's category → `400`;
- creation would exceed a configured quota → `400 SLOT-1019`, with the error
  message pointing at `DELETE`.

## Quotas and the only way out

Snapshots have **no TTL** and the sweeper never touches them — the only
reclaim path is an explicit delete by the owner (or ROOT):

```bash
curl -sS -u <user>:<password> -X DELETE \
  http://<your-host>:18080/api/snapshots/snap-k7Fj3KcYx0mQ9pL2wN8aB
```

Because nothing auto-deletes them, creation is guarded by per-owner quotas
instead of expiry: `kailash.snapshot.max-per-owner` (count, default **20**),
`kailash.snapshot.max-bytes-per-owner` (bytes, unlimited by default) and the
global backstop `kailash.snapshot.max-total-bytes` (default **20 GB**). All
three unset does not mean "no limit" — the count and global-bytes defaults
still apply; configure a larger value explicitly to raise one. Quotas only
ever refuse new snapshots; they never evict existing ones.

So the housekeeping discipline is yours: treat snapshots like container image
tags — keep the few you stamp out from, delete the rest.

## Category notes

Every category except `chrome` supports snapshots (a browser context has no
snapshot semantics — by design). One qualifier: `hatchet` supports snapshot
and in-place rollback, but **not** stamping new slots from a snapshot —
`acquire` with a hatchet `snapshotId` answers `501 SLOT-1020` by design. And
`demo` snapshots live in driver memory, so
they do not survive a kailash restart; the data-plane categories store their
payloads server-side and do. Per-category details are on the
[Categories](../categories/postgresql.md) pages.

## What's next

Rolling a slot back to its own snapshot between tests (the pytest / JUnit
reset pattern) is shown in [pytest Fixtures](pytest-fixtures.md) and
[JUnit Integration Tests](junit-it.md).
