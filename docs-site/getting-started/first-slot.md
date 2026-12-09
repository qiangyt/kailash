# Your First Slot

This page walks through the complete slot lifecycle — acquire, seed, use,
snapshot, re-acquire from the snapshot, release — using PostgreSQL, the
category that exercises every stage. It is for readers who want to understand
what is actually happening behind the [Quickstart](quickstart.md) calls. All
examples assume the full stack from [Deploy Your Own](deploy-your-own.md) at
`http://<your-host>:48080` and HTTP Basic auth (`-u <user>:<password>`). The
standard and embedded stacks expose the same API on `12080` and `14080`.

## 1. Acquire

```bash
curl -sS -u <user>:<password> -X POST http://<your-host>:48080/api/slots \
  -H 'Content-Type: application/json' \
  -d '{"spec":{"category":"postgresql","schemaSuffix":"demo","callerApp":"my-suite","callerRun":"run-001","timeoutSeconds":900}}'
```

The `spec` fields, line by line:

| Field | Meaning |
| --- | --- |
| `category` | Which resource type to allocate — `postgresql` here. The valid values are listed by `GET /api/categories`. |
| `callerApp` | Required audit attribution: which suite is using the slot (max 64 chars). |
| `callerRun` | Required audit attribution: which run of that suite (max 64 chars). |
| `timeoutSeconds` | Required TTL in seconds. On expiry the slot is reclaimed automatically. Omitting it is a 400; the cap is the server-side `kailash.slot.max-timeout` (default 1h). |
| `schemaSuffix` | PostgreSQL-specific: a suffix for the schema name. The driver derives the real name — `kg_<8hex>_<suffix>` — so parallel slots never collide. |
| `seed` | Optional (omitted above): initial data, applied at provision. |

Response `200` (values abbreviated):

```json
{
  "slotId": "slot-V1StGXR8-Z5jdHi6B-myT",
  "category": "postgresql",
  "resourceName": "kg_a1b2c3d4_demo",
  "connection": {
    "category": "postgresql", "scheme": "postgresql",
    "host": "<your-host>", "port": 45432, "database": "kailash",
    "searchPath": "kg_a1b2c3d4_demo,public", "parameters": null
  },
  "urls": {
    "jdbc": "jdbc:postgresql://<your-host>:45432/kailash?options=-c%20search_path%3Dkg_a1b2c3d4_demo%2Cpublic",
    "libpqAuth": "postgresql://ku_a1b2c3d4:<password>@<your-host>:45432/kailash?options=-c%20search_path%3Dkg_a1b2c3d4_demo%2Cpublic"
  },
  "credentials": { "username": "ku_a1b2c3d4", "password": "..." },
  "status": "ALLOCATED",
  "expiresAt": "2027-01-01T12:15:00Z"
}
```

- `resourceName` — the schema actually created for you.
- `connection` — the structured connection facts (here: host, port,
  database, and the schema's `searchPath`). Read fields from here when your
  client cannot use a ready-made URL.
- `urls` — ready-made connection strings; the `jdbc` key shown above pins
  `search_path` to your schema already, and `libpqAuth` is the same URL in
  libpq shape with the credentials in it (plain keys like `libpq` carry no
  credentials — pass them separately). The full key set is on the
  [category page](../categories/postgresql.md).
- `credentials` — a per-slot database role, not the instance admin.
- `status: ALLOCATED` — the shell exists but nothing has been seeded.
- `expiresAt` — the hard deadline (acquire time + `timeoutSeconds`).

## 2. Seed (provision)

```bash
curl -sS -u <user>:<password> -X POST http://<your-host>:48080/api/slots/slot-V1StGXR8-Z5jdHi6B-myT/provision \
  -H 'Content-Type: application/json' \
  --data @- <<'JSON'
{"spec":{"category":"postgresql","seedSql":[
  "CREATE TABLE t (id INT PRIMARY KEY, name VARCHAR(50))",
  "INSERT INTO t VALUES (1, 'alpha'), (2, 'beta')"
]}}
JSON
```

The statements run in order, inside your schema, as your slot role — each
statement commits independently (arbitrary SQL cannot be wrapped in one
transaction), so a failing statement leaves the earlier ones in place and the
slot marked `FAILED`; clean up with `release`. The slot is now `PROVISIONED`.

Shortcut: passing the same `seed` object inline in the acquire `spec` lands you
at `PROVISIONED` in one step. Two paths, same destination.

## 3. Use it

`urls.libpqAuth` is exactly the `psql` invocation below — the URL pins
`search_path` to your schema, so unqualified SQL lands there by default; the
example still qualifies the table with your schema (`resourceName`), which
works the same:

```bash
psql "postgresql://ku_a1b2c3d4:<password>@<your-host>:45432/kailash?options=-c%20search_path%3Dkg_a1b2c3d4_demo%2Cpublic" \
  -c 'SELECT * FROM kg_a1b2c3d4_demo.t;'
```

```text
 id | name
----+-------
  1 | alpha
  2 | beta
(2 rows)
```

## 4. Snapshot

```bash
curl -sS -u <user>:<password> -X POST \
  http://<your-host>:48080/api/slots/slot-V1StGXR8-Z5jdHi6B-myT/snapshot \
  -H 'Content-Type: application/json' \
  -d '{"autoDeleteOnRelease": false}'
```

Response `200`:

```json
{ "snapshotId": "snap-k7Fj3KcYx0mQ9pL2wN8aB", "slotId": "slot-V1StGXR8-Z5jdHi6B-myT", "createdAt": "2027-01-01T12:10:00Z", "autoDeleteOnRelease": false }
```

A PostgreSQL snapshot captures the schema's table definitions and row data
into a server-side store. The `autoDeleteOnRelease: false` flag makes it an
independent, long-lived template that survives the release of its source slot
— this walkthrough depends on that in step 6. (The default is `true`: a
snapshot created without the flag is a release-scoped baseline, deleted
automatically when the slot is released — handy for per-test reset baselines,
useless as a template. Templates are opt-in.) Snapshots are also private —
only the owner (or ROOT) can see or use them.

## 5. Release the source slot

```bash
curl -sS -u <user>:<password> -X DELETE \
  'http://<your-host>:48080/api/slots/slot-V1StGXR8-Z5jdHi6B-myT'
```

The schema `kg_a1b2c3d4_demo` is dropped with the slot; the snapshot is
untouched — because it was created with `autoDeleteOnRelease: false`.

## 6. Acquire from the snapshot

Add the top-level `snapshotId` to a normal acquire:

```bash
curl -sS -u <user>:<password> -X POST http://<your-host>:48080/api/slots \
  -H 'Content-Type: application/json' \
  --data @- <<'JSON'
{"spec":{"category":"postgresql","schemaSuffix":"replay","callerApp":"my-suite","callerRun":"run-002","timeoutSeconds":900},
 "snapshotId":"snap-k7Fj3KcYx0mQ9pL2wN8aB"}
JSON
```

The response is a **new** slot — new `slotId`, new schema `kg_<8hex>_replay` —
already at `status: PROVISIONED`, with the snapshot's tables and rows in it:

```bash
psql "postgresql://ku_e5f6a7b8:<password>@<your-host>:45432/kailash?options=-c%20search_path%3Dkg_e5f6a7b8_replay%2Cpublic" \
  -c 'SELECT * FROM kg_e5f6a7b8_replay.t;'
```

Same two rows as step 3. This is the standard way to give every test run an
identical, pre-seeded database in one call. (You can also roll a slot back to
its own snapshot in place via `POST /api/snapshots/{snapshotId}/restore`.)

## 7. Clean up

Release the second slot — this also deletes any default baseline snapshots
attached to it — then delete the template snapshot created in step 4. Templates
do not cascade-delete with their source slot, so they require explicit deletion:

```bash
curl -sS -u <user>:<password> -X DELETE \
  'http://<your-host>:48080/api/slots/<secondSlotId>'
curl -sS -u <user>:<password> -X DELETE \
  'http://<your-host>:48080/api/snapshots/snap-k7Fj3KcYx0mQ9pL2wN8aB'
```

## What's next

The mechanics behind each stage: [Slots & lifecycle](../concepts/slots-lifecycle.md)
(the eight slot states and the sweeper), [Specs & credentials](../concepts/specs-credentials.md)
(credential groups), [Snapshots](../concepts/snapshots.md) (quotas and
visibility). The full PostgreSQL spec field table is on its [category
page](../categories/postgresql.md); every other category has one too.
