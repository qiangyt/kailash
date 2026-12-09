---
tags: [category]
---

# PostgreSQL

A `postgresql` slot is a private schema on a shared PostgreSQL instance, with
its own database role: acquire returns a schema named `kg_<8hex>_<suffix>` (the `<8hex>` part is 8 random hexadecimal characters, derived by kailash),
plus a per-slot role that owns it. This page is the reference for the
category — spec fields, seed shape, what the acquire response carries, and
the behaviors specific to this plugin. The full lifecycle walk-through uses
this category: see [Your First Slot](../getting-started/first-slot.md).

## Spec fields

Category-specific fields of `PgSlotSpec` (all JSON names as sent in the
acquire `spec` object):

| Field | Type | Required | Default | Meaning |
| --- | --- | --- | --- | --- |
| `schemaSuffix` | string | yes | — | Suffix for the schema name. The driver derives the full name `kg_<8hex>_<suffix>`, so parallel slots never collide. Validated as a PostgreSQL identifier (`^[a-zA-Z_][a-zA-Z0-9_]{0,62}$`); the derived full name must stay within the 63-byte identifier limit, so keep suffixes short — the `kg_<8hex>_` prefix already takes 12 characters. |
| `seed` | object | no | empty | Initial data applied at provision; see [Seed fields](#seed-fields). |
| `createSchemaPrivilege` | boolean | no | `null` (= not granted) | Tri-state. `true` grants the slot role database-level `CREATE` (`GRANT CREATE ON DATABASE`), so it can create its own schemas — needed by test suites that manage their own schema sets. PostgreSQL has no schema-level wildcard grant, so the grant is database-wide. Default not granted (least privilege). |

The base spec fields apply as well: `callerApp`, `callerRun` and
`timeoutSeconds` are required everywhere; the optional engine-wide fields
`requestedCredentials`, `precreateResource` and `version` behave as described
in [Specs & Credentials](../concepts/specs-credentials.md). PostgreSQL notes
on those three:

- `requestedCredentials` — supported. Slots in one credential group share a
  single role (the group username you pass, or `ku_<8hex>` for a fresh group)
  and are pinned to one instance.
- `precreateResource` — `null` and `true` both create the schema shell (the
  schema is what your application consumes directly; there is no "don't
  create" form). Explicit `false` is rejected with `400`.
- `version` — the driver declares `["18"]`; `null` means no version filter.

## Seed fields

`PgSeedSpec` — the `seed` object:

| Field | Type | Required | Default | Meaning |
| --- | --- | --- | --- | --- |
| `seedSql` | string[] | no | `[]` | SQL statements executed in order, inside your schema, as your slot role. Arbitrary SQL: create tables, create extensions, load rows. |

Each statement commits **independently** — DDL implies commits in PostgreSQL
and the statements are arbitrary SQL, so they are not wrapped in one
transaction. A failing statement leaves the earlier ones in place and marks
the slot `FAILED`; clean up with `release`, which drops the
schema with `CASCADE`.

## Credentials and connecting

The acquire response carries:

- `resourceName` — the schema actually created, e.g. `kg_a1b2c3d4_demo`.
- `connection` — the structured connection: `scheme`/`host`/`port`,
  `database` (the instance database your schema lives in), `searchPath`
  (`kg_a1b2c3d4_demo,public`) and `parameters` (query parameters carried by
  the instance URL itself, e.g. `sslmode`; `null` when there are none, as the
  field is declared `nullable=none`). Read fields from here when your
  client cannot use a ready-made URL — never parse the URL strings.
- `urls` — ready-made connection strings, computed fresh on every response.
  Plain keys carry no credentials: `jdbc`, `libpq`, `sqlalchemyPsycopg2`,
  `sqlalchemyPsycopg`; the `Auth` keys (`jdbcAuth`, `libpqAuth`) carry them
  — `jdbcAuth` puts `user`/`password` in the query (pgjdbc ignores URL
  userinfo), `libpqAuth` uses userinfo. Every URL pins `search_path` to your
  schema, so unqualified SQL lands there by default.
- `credentials` — `username` + `password` of the slot role
  (`ku_<8hex>` for a standalone slot, or your group username). This is never
  the instance admin account.
- `status`, `expiresAt` — the usual slot bookkeeping.

Two client caveats: the SQLAlchemy keys are for the psycopg2/psycopg (3)
dialects — the asyncpg dialect rejects URL `options`, so use `libpqAuth` or
set `search_path` from `connection.searchPath` yourself; node-postgres may
ignore `user`/`password` options passed beside a credential-less
`connectionString` — use `libpqAuth`.

## Minimal example

Acquire with an inline seed — one call lands you at `PROVISIONED`:

```bash
curl -sS -u <user>:<password> -X POST http://<your-host>:48080/api/slots \
  -H 'Content-Type: application/json' \
  --data @- <<'JSON'
{"spec":{"category":"postgresql","schemaSuffix":"demo","callerApp":"my-suite","callerRun":"run-001","timeoutSeconds":900,
 "seed":{"seedSql":[
   "CREATE TABLE t (id INT PRIMARY KEY, name VARCHAR(50))",
   "INSERT INTO t VALUES (1, 'alpha'), (2, 'beta')"]}}}
JSON
```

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
    "jdbcAuth": "jdbc:postgresql://<your-host>:45432/kailash?user=ku_a1b2c3d4&password=<password>&options=-c%20search_path%3Dkg_a1b2c3d4_demo%2Cpublic",
    "libpq": "postgresql://<your-host>:45432/kailash?options=-c%20search_path%3Dkg_a1b2c3d4_demo%2Cpublic",
    "libpqAuth": "postgresql://ku_a1b2c3d4:<password>@<your-host>:45432/kailash?options=-c%20search_path%3Dkg_a1b2c3d4_demo%2Cpublic",
    "sqlalchemyPsycopg2": "postgresql+psycopg2://<your-host>:45432/kailash?options=-c%20search_path%3Dkg_a1b2c3d4_demo%2Cpublic",
    "sqlalchemyPsycopg": "postgresql+psycopg://<your-host>:45432/kailash?options=-c%20search_path%3Dkg_a1b2c3d4_demo%2Cpublic"
  },
  "credentials": { "username": "ku_a1b2c3d4", "password": "..." },
  "status": "PROVISIONED",
  "expiresAt": "2027-01-01T12:15:00Z"
}
```

Use it — `urls.libpqAuth` is exactly the `psql` invocation below (or take a
plain key and pass the credentials separately):

```bash
psql "postgresql://ku_a1b2c3d4:<password>@<your-host>:45432/kailash?options=-c%20search_path%3Dkg_a1b2c3d4_demo%2Cpublic" \
  -c 'SELECT * FROM kg_a1b2c3d4_demo.t;'
```

Release when done:

```bash
curl -sS -u <user>:<password> -X DELETE \
  'http://<your-host>:48080/api/slots/slot-V1StGXR8-Z5jdHi6B-myT'
```

## Instance gauges

The agent's heartbeat probe (default every 10s) collects two watermark
readings on the probe connection — right after its `SELECT 1` — and reports
them with the health result. They surface read-only in the instances list
(`GET /api/categories/postgresql/instances`, the `gauges` map), and this
category's `gaugeFields` (on the `GET /api/categories/postgresql` detail)
declares the same keys self-describingly:

| Key | Meaning |
| --- | --- |
| `connections` | `pg_stat_activity` connection count within the instance admin credential's visibility scope — a superuser sees all sessions; a non-superuser only sees its visible rows, so the reading skews low but is still a valid watermark. The probe connection itself counts. |
| `connections_limit` | The instance's `SHOW max_connections` value. |

Readings are a last-tick snapshot, not live state, and the two failure layers
behave differently: when the agent disconnects, the readings stay frozen at
its last heartbeat; when the instance resource itself goes offline, the
agent's next probe tick fails and the readings are cleared to null (the
entry's `lastProbeDetail` then carries the driver's real failure reason, e.g.
`agent report: SELECT 1 failed: Connection refused ...` — no need to dig
through agent logs for why the instance went down). In either case, pair
the readings with the entry's `lastProbedAt` timestamp. A tick whose
collection fails
reports the map as absent for that beat (logged on the agent, health verdict
unaffected) — the next successful tick refills it. Compare `connections`
against `connections_limit` to tell saturation from headroom at a glance.

## Notes

- **Snapshots** capture the schema's full structure (`pg_dump --schema-only`:
  identity columns, constraints, indexes, views, custom types, generated
  columns, comments) plus row data via COPY — not credentials or roles.
  Acquiring from a snapshot creates a fresh schema and a fresh role; the
  source schema name is rewritten to the new slot's, so nothing points back
  at the template. See [Snapshots](../concepts/snapshots.md).
- **Credential-group pinning**: a group physically exists on one instance, so
  all its slots land there; group capacity is one instance's capacity.
- **`createSchemaPrivilege` in a group**: the role is shared, so any one slot
  in the group requesting the privilege grants it to the whole group (the
  grant is idempotent); it disappears with the role at deprovision.
- Release drops the schema and, for the last slot of a group, the role —
  nothing is left behind on the instance.
