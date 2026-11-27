---
tags: [category]
---

# MySQL

A `mysql` slot is a private database on a shared MySQL instance, with its own
user: acquire drops and recreates a database named `kg-<8hex>[-<suffix>]` (the `<8hex>` part is 8 random hexadecimal characters, derived by kailash),
creates (or reuses) the slot's user, and grants it `ALL` on that database and
nothing else. The headline feature is **dual-version routing**: declare an
8.4 and a 9.x instance side by side, and the `version` field decides which
line your slot lands on. This page is the reference for the category.

## Spec fields

Category-specific fields of `MysqlSlotSpec`:

| Field | Type | Required | Default | Meaning |
| --- | --- | --- | --- | --- |
| `databaseName` | string | no | `null` | Database name suffix; the full name is `kg-<8hex>-<suffix>`. **`null`/empty means a purely random name** `kg-<8hex>` — the driver picks it for you. Non-empty values are whitelist-validated (`^[a-z][a-z0-9_-]{0,50}$`: lowercase start, then lowercase/digits/`_`/`-`, ≤51 chars — the `kg-<8hex>-` prefix takes 12 of MySQL's 64-char identifier limit). |
| `seed` | object | no | empty | SQL executed inside the database at provision; see [Seed fields](#seed-fields). |
| `createSchemaPrivilege` | boolean | no | `null` (= not granted) | Tri-state. `true` grants the slot user wildcard `ALL PRIVILEGES` on `kg-<slot hex>%.*`, so it can **create and use its own databases** under that prefix — needed by suites that manage their own database sets (a bare `CREATE` grant can create a database but not create tables in it). MySQL supports database-name wildcard grants, so unlike PostgreSQL this stays scoped to the slot's prefix. Default not granted (least privilege). |

The base spec fields apply as well: `callerApp`, `callerRun` and
`timeoutSeconds` are required everywhere; the optional engine-wide fields
`requestedCredentials`, `precreateResource` and `version` behave as described
in [Specs & Credentials](../concepts/specs-credentials.md). MySQL notes on
those three:

- `requestedCredentials` — supported. Slots in one credential group share one
  user (the group username you pass, or `ku_<8hex>` for a fresh group);
  `GRANT ALL ON <database>.*` is incremental, so reusing a group accumulates
  each member's database into the shared user's grants. A group username that
  already exists on the instance as a foreign account is rejected with `400`.
- `precreateResource` — the database shell is always created at acquire
  (`null` and `true` are equivalent — the database is what your application
  consumes directly); explicit `false` is rejected with `400`.
- `version` — the driver declares `["8.*", "9.*"]`. `"8.4"` routes the slot
  to a healthy instance of the 8.4 line, `"9.x"` to the 9 line; `null` means
  no version filter. Matching is exact-or-`N.*`-prefix — note that a bare
  `"8"` does **not** match `8.*`.

## Seed fields

`MysqlSeedSpec` — the `seed` object:

| Field | Type | Required | Default | Meaning |
| --- | --- | --- | --- | --- |
| `seedSql` | string[] | no | `[]` | SQL statements executed in order, inside your database, as your slot user. Arbitrary SQL: create tables, load rows. A `null` element is rejected with an index-bearing error. |

Three things to know:

- The seed connection does `USE <your database>` first — unqualified table
  names always land in your slot's database, never in someone else's.
- Statements run **as the slot user** (least privilege: `ALL` on its own
  database, nothing anywhere else). Admin-level statements (`CREATE USER`,
  `GRANT`, cross-database writes) fail with a permission error.
- Each statement commits **independently** — DDL implies commits in MySQL and
  the statements are arbitrary SQL, so they are not wrapped in one
  transaction. A failing statement leaves the earlier ones in place and marks
  the slot `FAILED`; clean up with `release`.

## Credentials and connecting

The acquire response carries:

- `resourceName` — the database actually created, e.g. `kg-a1b2c3d4-demo`.
- `connection` — the structured connection: `scheme`/`host`/`port` and
  `database` (your database). Read fields from here when your client cannot
  use a ready-made URL.
- `urls` — ready-made connection strings, computed fresh on every response,
  every one already ending at your database. Plain keys carry no
  credentials: `jdbc`, `mysql`, `sqlalchemyPymysql`, `sqlalchemyMysqldb`,
  `sqlalchemyMysqlconnector`; `jdbcAuth`/`mysqlAuth` carry them in the URL
  userinfo (MySQL Connector/J reads credentials from JDBC userinfo — no
  query pair needed, unlike PostgreSQL).
- `credentials` — `username` + `password` of the slot user
  (`ku_<8hex>` for a standalone slot, or your group username). This is never
  the instance admin account.
- `status`, `expiresAt` — the usual slot bookkeeping.

One client caveat: Go's `database/sql` MySQL driver rejects `mysql://` URLs —
build the DSN from `connection.host`/`port`/`database` instead.

## Minimal example

Acquire with an inline seed, pinned to the 8.4 line — one call lands you at
`PROVISIONED`:

```bash
curl -sS -u <user>:<password> -X POST http://<your-host>:18080/api/slots \
  -H 'Content-Type: application/json' \
  --data @- <<'JSON'
{"spec":{"category":"mysql","databaseName":"demo","version":"8.4","callerApp":"my-suite","callerRun":"run-001","timeoutSeconds":900,
 "seed":{"seedSql":[
   "CREATE TABLE t (id INT PRIMARY KEY, name VARCHAR(50))",
   "INSERT INTO t VALUES (1, 'alpha'), (2, 'beta')"]}}}
JSON
```

Response `200` (values abbreviated):

```json
{
  "slotId": "slot-V1StGXR8-Z5jdHi6B-myT",
  "category": "mysql",
  "resourceName": "kg-a1b2c3d4-demo",
  "connection": {
    "category": "mysql", "scheme": "mysql",
    "host": "<your-host>", "port": 13306, "database": "kg-a1b2c3d4-demo"
  },
  "urls": {
    "jdbc": "jdbc:mysql://<your-host>:13306/kg-a1b2c3d4-demo",
    "jdbcAuth": "jdbc:mysql://ku_a1b2c3d4:<password>@<your-host>:13306/kg-a1b2c3d4-demo",
    "mysql": "mysql://<your-host>:13306/kg-a1b2c3d4-demo",
    "mysqlAuth": "mysql://ku_a1b2c3d4:<password>@<your-host>:13306/kg-a1b2c3d4-demo",
    "sqlalchemyPymysql": "mysql+pymysql://<your-host>:13306/kg-a1b2c3d4-demo",
    "sqlalchemyMysqldb": "mysql+mysqldb://<your-host>:13306/kg-a1b2c3d4-demo",
    "sqlalchemyMysqlconnector": "mysql+mysqlconnector://<your-host>:13306/kg-a1b2c3d4-demo"
  },
  "credentials": { "username": "ku_a1b2c3d4", "password": "..." },
  "status": "PROVISIONED",
  "expiresAt": "2027-01-01T12:15:00Z"
}
```

Use it:

```bash
mysql -h <your-host> -P 13306 -u ku_a1b2c3d4 -p'<password>' \
  kg-a1b2c3d4-demo -e 'SELECT * FROM t;'
```

Release when done:

```bash
curl -sS -u <user>:<password> -X DELETE \
  'http://<your-host>:18080/api/slots/slot-V1StGXR8-Z5jdHi6B-myT'
```

## Notes

- **Dual-version routing** is the whole point of declaring two instances:
  acquire with `"version": "8.4"` never lands on a 9.x instance and vice
  versa. With `null`, any healthy instance is eligible. Routing details are
  in [Instances & Placement](../concepts/instances-placement.md).
- **`createSchemaPrivilege` in a group**: the user is shared, so any one slot
  requesting the privilege grants it to the whole group (the grant is
  idempotent); it disappears with the user at deprovision. The wildcard
  prefix is the requesting **slot's own** hex (`kg-<slot hex>%`), not the
  group's.
- **Release cleans up self-made databases too**: after dropping the slot's
  own database, deprovision sweeps any remaining databases under the slot's
  `kg-<hex>%` prefix — databases you created via `createSchemaPrivilege`
  don't leak. The last slot of a group also drops the group user.
- **Snapshots** capture the database's full structure (`mysqldump
  --single-transaction`: tables, views, triggers, stored procedures, events —
  online consistent read, no locking) plus all rows; template distribution
  rewrites the source database name everywhere, including inside foreign-key
  REFERENCES clauses and view/routine bodies, so a distributed slot never
  references the template database. Payload capped at
  `kailash.plugin.mysql.snapshot-max-bytes` (default 512 MB). See
  [Snapshots](../concepts/snapshots.md).
- **Capacity**: the per-instance database ceiling defaults to 50 (driver
  guardrail `kailash.plugin.mysql.max-capacity`).
