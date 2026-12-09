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
  the container (`KAILASH_META_DB_PATH` overrides the path). The embedded demo
  stack (`deploy/embedded/`) bind-mounts `./data/kailash` to `/data`, so the file
  lands at `./data/kailash/kailash.db` on the host and survives container
  recreation. Zero configuration — the out-of-box choice.
- **`mysql`** — point kailash at a dedicated MySQL instance by setting
  `KAILASH_META_STORE: mysql` plus the three `SPRING_DATASOURCE_URL` /
  `SPRING_DATASOURCE_USERNAME` / `SPRING_DATASOURCE_PASSWORD` keys in the compose
  service environment. The full and standard stacks already do this: their
  `mysql-meta` service is kailash's metadata database, not a slot resource.
  Run kailash's state database on its own instance — meta traffic never competes
  with slot workloads. Choose this once several machines acquire concurrently:
  SQLite's single-writer tuning is built for one writer at a time.

## Snapshot payloads: the agent's file store

Snapshot payloads are **not** in the meta database, and no longer on the
control plane at all. They are files — one `<snapshot-ref>.snap` per snapshot
under the **owning agent's** `agent.snapshot.dir` (the agent's own
configuration; the control plane keeps only the metadata row and reconciles
each agent's payload directory against its ref list), with a per-file cap of
`agent.snapshot.max-bytes` (default **512 MB**, enforced where the file is
written — on the agent). The data-plane
categories store payloads this way, so snapshots survive restarts wherever
the agent's directory persists — bind-mount it in your deployment if it must
survive container recreation. All three deployment stacks mount
`./data/agent-snapshots` at the in-container `/data/agent-snapshots`:
`kailash-agent` in full/standard, and the embedded agent host in embedded. Two
category exceptions:
`demo` snapshots live in driver memory and do not survive, and `chrome` has
no snapshot semantics at all.

Template snapshots (`autoDeleteOnRelease: false`) are long-lived objects with no
TTL; timeout reclamation never touches them, and the only reclaim path is an
explicit `DELETE /api/snapshots/{id}` by the owner (or ROOT). Default baseline
snapshots (`autoDeleteOnRelease: true`) instead cascade-delete when their source
slot is released, whether release is explicit or performed by the TTL sweeper.
Lifecycle, template quotas and the seed→snapshot workflow are in
[Seeds & Snapshots](../guides/seeds-and-snapshots.md).

## Backup and restore: full-stop

kailash's own state and the managed resources' data all live under the stack's
`./data` directory (the meta database file and every infra service's data
tree), plus the agent's snapshot directory wherever you mounted it. Every
deployment stack places snapshots at `./data/agent-snapshots` — inside
`./data`, so one copy covers it. The embedded stack's SQLite file is under
`./data/kailash`; full/standard keep metadata in `./data/mysql-meta` instead.
The stacks also provide full-stop backup/restore commands that read their own
directory list from `stack.json` (not from the directory name):

```bash
python3 backup.py state    # configuration, users and kailash state files
python3 backup.py infra    # resource data, metadata database and agent snapshots
python3 restore.py state backups/state/...tar.gz
python3 restore.py infra backups/infra/...tar.gz
python3 check.py --smoke-slot
```

The manual equivalent remains: stop the stack, copy the data somewhere safe,
then start it — but `./data` alone is **not** the whole state. A complete
manual backup needs three things:

1. `./data` — the meta store, resource data trees and `./data/agent-snapshots`;
2. `.env.local` — the deployment credentials, **including
   `KAILASH_META_ENCRYPTION_KEY`**: meta rows are encrypted with it, and a
   restored meta database without the same key does not decrypt;
3. the rendered tunnel-user file under `configs/` — `init.py` seeds it from
   the `.example` template on first deploy (it is part of the `state` archive
   the stack's own `backup.py` produces).

```bash
docker compose --env-file .env --env-file .env.local down
cp -a data /path/to/backup-$(date +%Y%m%d-%H%M%S)
cp -a .env.local /path/to/backup-$(date +%Y%m%d-%H%M%S)/
cp -a configs /path/to/backup-$(date +%Y%m%d-%H%M%S)/configs
docker compose --env-file .env --env-file .env.local up -d
```

`backup.py state` and `backup.py infra` produce two separate archives. Each
command stops the stack for its own copy, but the two archives are taken at
different moments — they are **not** a mutually consistent point-in-time
snapshot. To get a consistent pair, run them back to back during the same
stopped window (or make your own single copy of everything per the list above
while the stack is down). Plan for downtime; there is no online backup.

Verify after a restore: `curl -fsS http://<your-host>:48080/actuator/health`,
then acquire, use and release a real slot end to end.

## Upgrade caution: never hand-edit the meta schema

Flyway guards the **migration history**: on startup it re-computes each
applied migration's checksum from the script inside the image and compares it
with `flyway_schema_history` — a mismatch refuses the start. What that check
cannot see is out-of-band DDL on the tables themselves: a hand-`ALTER` (say,
widening a column in a hurry) leaves no trace in the migration history, so
kailash may well still start — the drift surfaces later, when a shipped
migration assumes the canonical shape of a column you changed, or when the
schema no longer matches what the entities validate against. Hand-editing the
meta schema buys a limp today and a wedge tomorrow. The clean recovery when
the meta data is disposable — it usually is, slots being ephemeral — is to
rebuild the meta store from scratch, per stack:

```bash
docker compose --env-file .env --env-file .env.local down

# embedded (SQLite): delete the meta file
rm -f data/kailash/kailash.db

# full / standard (MySQL): delete the dedicated meta instance's data directory
rm -rf data/mysql-meta

docker compose --env-file .env --env-file .env.local up -d
# Flyway recreates the schema from zero; the agent re-registers its instances on reconnect
```

The agent's snapshot payloads survive both rebuilds. Engine-internal
databases are untouched by this — hatchet's meta PostgreSQL has its own data
directory and its own lifecycle. The rule of thumb: fix the meta schema
forward through releases, never by hand; if it is already wedged, rebuild it.

## What's next

Switching who can log in at all — the built-in accounts versus an external
IAM: [External Auth (IAM)](external-auth.md).
