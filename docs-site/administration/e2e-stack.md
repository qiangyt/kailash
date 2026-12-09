# E2E Test Stack

This page runs the repository's `e2e/stack/` Compose project as an isolated **automated-test**
stack. It is not a real-server deployment guide; for real deployments use
[Deploy Your Own](../getting-started/deploy-your-own.md). The commands below deliberately
load a local `.env.local`, copied from `.env.local.example`; the example contains
team-shared weak credentials that you must replace before using the stack. Never
run these commands against a shared or production environment.

**`e2e/stack/` exists only in the internal development repository — it is not part of the
public open-source export** (the export engine excludes the whole `e2e/` directory; see the
guard comment in `export-github.py`). Everything on this page — the commands, the env files,
the ports — is for developers working inside the source repository only. If you cloned the
public repository, none of this applies to you; use
[Deploy Your Own](../getting-started/deploy-your-own.md) instead.

For a real deployment, do not load `e2e/stack/.env.local` and do not reuse any
credential from the test stack. Create a deployment-specific Compose and agent
configuration outside `e2e/stack/`, and supply strong passwords and tokens through
independently managed deployment configuration such as environment injection or a
secret manager. At minimum, provide `KAILASH_ROOT_PASSWORD`,
`KAILASH_CLIENT_PASSWORD`, the infrastructure administrator passwords,
`KAILASH_CDP_RELAY_AGENT_PASSWORD`, `KAILASH_PUBLIC_AGENT_PASSWORD`, and any
external-auth or tunnel credentials your deployment uses. This page does not
provide that real-deployment procedure.

The test stack lives in the `e2e/stack/` directory of the repository and runs as
one Docker Compose project. Two env files drive the test commands: `.env` (created
from `.env.example` — image tags, ports, non-secret defaults) and `.env.local`
(created from `.env.local.example` only when absent — credentials for this
isolated test stack, with weak example values that must be replaced).

## Real deployments

Use a separate deployment configuration outside `e2e/stack/`. Manage strong
credentials independently, rotate them without changing the repository, and never
point the test-stack commands at a real server. The test-stack sections below are
only for local or CI isolation.

## Test-stack topology

The isolated test stack uses the split form:

- **Split (this page)** — the kailash control-plane container plus one or
  more standalone `kailash-agent` data-plane containers. The agent holds
  every driver and instance credential and connects to the control plane over
  a reverse WebSocket RPC. Public, LAN, and BYOC agents all use this form.
- **Embedded (single JVM)** — set `kailash.agent.embedded=true` and point
  `kailash.agent.embedded-config` at an `agent.yml`; the agent kernel is
  wired into the engine's JVM and commands are direct method calls (no
  WebSocket). Suited to single-machine deployments and local development; the
  repository's own integration tests run this form. The embedded agent is
  system-provided and registers in the PROVIDER pool: its `agent.yml` must not
  declare `site` (startup fails with `400 site must not be declared …` if it
  does), and tenants use its instances through provider fallback — the
  built-in `default` tenant ships with it enabled.

Both forms share one `agent.yml` schema — the same structure and keys, one
inventory file for either host.

## Start the isolated test stack

Run from `e2e/stack/`:

1. **Create the env files** — run the following, then adjust `.env` if needed:
   image tags, the port map below, non-secret identifiers. Ports only need
   changing if something on your machine collides.

   ```bash
   cp .env.example .env
   if [ ! -f .env.local ]; then cp .env.local.example .env.local; fi
   ```

   **Replace every weak password and token in `.env.local` before starting the
   stack.** The example values are shared test credentials, not safe defaults.
2. **Review `.env.local`** — the required keys are
   `KAILASH_ROOT_PASSWORD`, `KAILASH_CLIENT_PASSWORD`,
   `MINIO_ROOT_PASSWORD`, `MYSQL_ROOT_PASSWORD`, `RABBITMQ_DEFAULT_PASSWORD`,
   `REDIS_ADMIN_PASSWORD`, `HATCHET_ADMIN_PASSWORD`, `HATCHET_META_PG_PASSWORD`,
   `KAILASH_CDP_RELAY_AGENT_PASSWORD`, `KAILASH_PUBLIC_AGENT_PASSWORD`,
   `CAMELLIA_ADMIN_API_KEY`, and `CAMELLIA_HELPER_PASSWORD` (the two Camellia
   keys feed the redis-pinned/redis-ns proxy services — compose interpolates
   them with `:?missing` and refuses to start without them).
   `KAILASH_PUBLIC_AGENT_USERNAME` has a working default (`kailash-public-agent`)
   in `.env`; rename it there if you want a different isolated-test account name.
   Compose fails fast with `missing <KEY>` when one is absent. Do not reuse these
   weak values beyond the isolated test stack; real deployments manage their own
   credentials independently. In local mode, `kailash-init-accounts` creates the
   client user and both AGENT accounts, and the relay and agent log in with their
   respective credentials; no manual token is needed. In this phase's external
   mode, also set `KAILASH_CDP_RELAY_CONTROL_PLANE_TOKEN` to the token of a
   dedicated IAM user that maps to AGENT (its `sub` listed in
   `KAILASH_AUTH_EXTERNAL_AGENT_USERS`, or its roles contain an `agent-roles`
   code) — not an admin token, not a machine token.
3. **Export the dial address** — the host consumers will reach the stack at.
   It must be dialable both from your machine and from inside the stack's
   containers; the next step renders it into the endpoints the agent
   registers:

   ```bash
   export INFRA_HOST_ADDR=<an address both sides can reach, e.g. your LAN IP>
   ```

4. **Render the agent inventory and start** — the stack's data-plane agent
   reads a rendered copy of its instance inventory (`agent.yml` is a template
   with `${INFRA_HOST_ADDR}` placeholders; `runtime/` is gitignored, so create
   it first — the launcher does this for you, the manual path must not skip
   it or the redirect below fails):

   ```bash
   mkdir -p runtime
   sed "s/\${INFRA_HOST_ADDR}/$INFRA_HOST_ADDR/g" agent/agent.yml \
     > runtime/agent-runtime.yml
   docker compose --env-file .env --env-file .env.local --profile mysql up -d
   ```

   (`--profile mysql` brings up the two MySQL instances. Dropping the flag
   does **not** give you a MySQL-free stack: `kailash-init` and
   `kailash-init-accounts` declare `depends_on` on `mysql-8`/`mysql-9`, so
   compose keeps the MySQL services in the dependency chain, and the readiness
   gate hard-expects `mysql=2` instances (`KAILASH_EXPECTED_INSTANCES`) whose
   inventory entries live in `agent/agent.yml`. Running this stack without
   MySQL requires coordinated edits in three places — the compose profile /
   `depends_on` chain, the `agent.yml` instance list, and the
   `KAILASH_EXPECTED_INSTANCES` count — not just a dropped flag. Repository
   developers with the repo venv can run `venv/bin/python e2e/stack/up.py`
   from the repo root instead — probe, render, and start in one step.)

5. **Wait for readiness** —

   ```bash
   docker wait kailash-init
   ```

   `kailash-init-accounts` is the one-shot container that creates the local
   accounts (client user, relay AGENT, public agent AGENT). `kailash-init` is a
   separate one-shot container: it runs the conditional ops bootstrap and verifies
   readiness — every category's instance count reaching what the agent declared,
   and the relay healthy — then exits. Exit code 0 from `docker wait` means the
   whole stack is ready; anything else means a specific step failed — inspect
   with `docker logs kailash-init`. Account-creation failures are reported by
   `docker logs kailash-init-accounts`.

## Test-stack ports { #ports }

Defaults from `.env.example` — change them there if something collides. All are
host-published except where noted:

| Port | Serves |
| --- | --- |
| 18080 | kailash REST API + embedded web UI |
| 18081 | standalone CDP relay (Chrome WebSocket traffic) |
| 18082 | the stack agent's embedded CDP relay (default endpoint base for chrome slots) |
| 19100 | reverse tunnel (chisel) control port — bound on loopback |
| 15432 | PostgreSQL |
| 15433 | Hatchet's own meta PostgreSQL |
| 16379 | Redis |
| 19200 | Elasticsearch |
| 19000 / 19001 | MinIO API / console |
| 17077 / 18888 | Hatchet gRPC / REST |
| 13306 / 13307 | MySQL 8.4 / 9.x |
| 15672 / 19672 | RabbitMQ AMQP / management UI |
| 16400 / 16401 | redis-pinned / redis-ns proxy data plane (the dial-in ports for those categories) |

Chrome publishes no host port — kailash reaches it over the stack's internal
network.

## Day-to-day test-stack start/stop

These commands are for the isolated test stack only:

```bash
docker compose --env-file .env --env-file .env.local up -d
docker compose --env-file .env --env-file .env.local down
docker compose --env-file .env --env-file .env.local ps
docker compose --env-file .env --env-file .env.local logs -f <service>
```

Two behaviors worth knowing:

- Re-running `up` (with unchanged config) re-runs the exited `kailash-init`
  one-shot container — compose recreates it, every init step is idempotent,
  and the re-run finishes in seconds. It is safe to `up` again at any time.
- Inventory changes go through the agent: edit `agent.yml`, re-render
  `agent-runtime.yml` (same sed), and restart the agent — its register is a
  full-replacement upsert. After moving an instance or rotating credentials,
  cycling `down` / `up` does the same and matches the operations convention.

## Connect test consumers

- The API is `http://<your-host>:18080`. Sign in as `root` with the
  `KAILASH_ROOT_PASSWORD` you set; create per-person accounts from the web
  UI's user management (or the user endpoints) — no shared accounts; slot
  ownership follows the account.
- Slot endpoints are handed out with the host the instances were declared
  with (`INFRA_HOST_ADDR`, rendered into the agent's inventory) — set it to
  an address your consumers can actually dial.
- Chrome slot endpoints point at the stack agent's embedded relay by default:
  `KAILASH_AGENT_PUBLIC_BASE_URL` (default `http://127.0.0.1:18082` — host
  port `18082` in the default port map; the per-instance
  `public_base_url` attribute overrides it). Point it wherever your
  consumers actually dial the relay.
- The slot TTL cap defaults to 1h; the reference compose explicitly pins it
  to the same 1h via `KAILASH_SLOT_MAX_TIMEOUT` in `docker-compose.yml` —
  change that value if you want a different cap.

## Back up the test stack

kailash keeps all of its own state — slot records, users, the instance
registry — in a meta database (SQLite by default, under the stack's `./data`
directory). Snapshot payloads are the owning agent's files: for this stack's
`kailash-agent` service they live under `./data/agent-snapshots` (the bind
mount of the agent's in-container snapshot dir). So `./data` covers **the
kailash meta database and snapshot payloads only** — it is *not* a backup of
the infrastructure resources themselves:

- The infra containers (PostgreSQL, Elasticsearch, Redis, MySQL, MinIO,
  Hatchet and its meta PostgreSQL) declare no persistent volumes in this
  compose project — their data lives in the container writable layer and is
  gone once the container is recreated (`compose down` / `up`), so there is
  nothing to back up from them anyway; recreate and reseed test data instead.
- The two Camellia proxies (redis-pinned / redis-ns) persist their route
  stores in the compose named volumes `camellia-pinned-data` /
  `camellia-ns-data` — `./data` does not contain them; back those volumes up
  separately if you need the proxy routes.

With the stack stopped, copying `./data` (including `./data/agent-snapshots`)
is a complete backup of the kailash meta state and snapshot payloads; skipping
the snapshot subdirectory leaves snapshot metadata in the meta database
pointing at payloads you no longer have, which does not restore.
The storage layout, the engine switch to an external MySQL meta database, and
upgrade cautions are in
[Meta & Snapshot Stores](meta-and-snapshot-stores.md), and
the rest of the operations surface in the Administration chapter.

## Test-stack image upgrades (manual — compose never auto-pulls for you)

Image tags live in `.env`. Upgrading is a deliberate four-step procedure:

1. **Edit `.env`** — set the new tag on the relevant `*_IMAGE` key (pin a
   digest if you want reproducible pulls).
2. **Pull** — `docker pull <new image>`.
3. **Recreate** — `docker compose --env-file .env --env-file .env.local up -d`.
4. **Verify** — `curl -fsS http://<your-host>:18080/actuator/health`, then
   acquire, use and release a real slot end to end.

Upgrade the `KAILASH_INIT_IMAGE` and `KAILASH_AGENT_IMAGE` together with
`KAILASH_APP_IMAGE` — the account seeding and readiness logic ships in the
init image, and the agent's register/instruction channel ships with the
control plane. Upgrade `KAILASH_CDP_RELAY_IMAGE` in the same step;
the relay refuses to start on an SDK-major mismatch with the control plane.

If the upgrade changes the meta database schema, read the Flyway caution in
[Meta & Snapshot Stores](meta-and-snapshot-stores.md) before
switching images.

## What's next

How instances get declared (and how to add ones outside the stack), plus the
category on/off switch:
[Instances & Enablement](instances-and-enablement.md).
