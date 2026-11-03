---
tags: [administration]
---

# Meta & Snapshot Stores

This page covers where kailash keeps its own state — the meta database and the
snapshot payload store — and the operational procedures around them: switching
the meta store engine, backing up and restoring, and the Flyway caution when
upgrading across schema changes.

## What the meta database holds

Everything that must survive a restart lives in one small database: slot and
snapshot records, users, the instance registry, category enablement overrides,
credential groups, and the audit trail. Because it is all persisted, a restart
loses nothing — releasing a slot acquired before the restart still works, and
expired slots keep being reclaimed on schedule.

## Meta store: SQLite by default, MySQL by configuration

`kailash.meta.store` selects the engine; the schema is managed by Flyway on
startup either way (JPA runs in validate-only mode).

- **`sqlite` (default)** — a single embedded file at `/data/kailash.db` inside
  the container (`KAILASH_META_DB_PATH` overrides the path). The reference
  stack bind-mounts `./data` to `/data`, so the file lands on the host
  with the rest of the data tree. Zero configuration — the out-of-box choice.
- **`mysql`** — point kailash at an external MySQL server by editing the
  compose service environment: `KAILASH_META_STORE: mysql` plus the three
  `SPRING_DATASOURCE_URL` / `SPRING_DATASOURCE_USERNAME` /
  `SPRING_DATASOURCE_PASSWORD` keys (the reference compose ships them as
  commented lines). Run kailash's state database on its own instance — meta
  traffic never competes with slot workloads. Choose this
  once several machines acquire concurrently: SQLite's single-writer tuning is
  built for one writer at a time.

## Snapshot payloads: the file store

Snapshot payloads are **not** in the meta database. They are files — one
`<snapshot-ref>.snap` per snapshot under `kailash.snapshot.dir` (default
`/data/snapshots`, covered by the same `./data` bind mount), with a per-file
cap of `kailash.snapshot.max-bytes` (default **512 MB**). The data-plane
categories store payloads this way, so snapshots survive restarts; two
exceptions: `demo` snapshots live in driver memory and do not, and `chrome`
has no snapshot semantics at all.

Snapshots are long-lived objects owned by users: no TTL, and timeout
reclamation never
touches them — the only reclaim path is an explicit
`DELETE /api/snapshots/{id}`. Lifecycle, quotas and the seed→snapshot workflow
are in [Seeds & Snapshots](../guides/seeds-and-snapshots.md).

## Backup and restore: full-stop

kailash's own state and the managed resources' data all live under the stack's
`./data` directory (the meta database file, snapshot payloads, and every infra
service's data tree). A complete backup is therefore: stop the stack, copy
`./data` somewhere safe, start it again. Restore is the reverse — stop, replace
`./data` with the copy, start. Plan for the downtime; there is no online
backup.

```bash
docker compose --env-file .env --env-file .env.secrets down
cp -a data /path/to/backup-$(date +%Y%m%d-%H%M%S)
docker compose --env-file .env --env-file .env.secrets up -d
```

Verify after a restore: `curl -fsS http://<your-host>:18080/actuator/health`,
then acquire, use and release a real slot end to end.

## Upgrade caution: never hand-edit the meta schema

Flyway validates the schema on every startup. If you ever hand-`ALTER` a meta
table to limp through an incident (say, widening a column in a hurry), the
checksum recorded in `flyway_schema_history` no longer matches the next
image's migration — and kailash **refuses to start** with a checksum
mismatch. The clean recovery when the meta data is disposable — it usually is,
slots being ephemeral:

```bash
docker compose --env-file .env --env-file .env.secrets down
rm -f data/kailash.db          # the meta store; the snapshot payloads survive
docker compose --env-file .env --env-file .env.secrets up -d
# Flyway rebuilds the schema; kailash-init re-registers the instances
```

Engine-internal databases are untouched by this — hatchet's meta PostgreSQL
has its own data directory and its own lifecycle. The rule of thumb: fix the
meta schema forward through releases, never by hand; if it is already wedged,
rebuild it.

## What's next

Switching who can log in at all — the built-in accounts versus an external
IAM: [External Auth (IAM)](external-auth.md).
