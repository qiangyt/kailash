---
tags: [administration]
---

# Compose Stack Reference

This page is the operator's anatomy of the reference Compose stack: every
service and why it exists, the full default port map, how configuration is
layered across the two env files, and the manual image-upgrade procedure. The
first-deploy sequence is in
[Deploy Your Own](../getting-started/deploy-your-own.md) — this page goes
deeper instead of repeating it.

## Service inventory

One Compose project, five groups of services:

| Service | Group | Role |
| --- | --- | --- |
| `kailash` | core | The kailash control plane — REST API + embedded web UI |
| `kailash-cdp-relay` | data plane | Standalone CDP relay on port 18081; enabled by default and healthy-gated before the stack is declared ready |
| `kailash-agent` | data plane | BYOC (bring-your-own-compute) data-plane agent on port 18082 (host) — behind the `byoc` profile, **not started by default**; for local bring-up and demos only |
| `kailash-init` | core | One-shot container: seeds the client user, registers instances, verifies readiness, exits |
| `pg-1` | slot resource | PostgreSQL |
| `es-1` | slot resource | Elasticsearch |
| `redis-1` | slot resource | Redis |
| `minio-1` | slot resource | MinIO |
| `hatchet-1` | slot resource | Hatchet workflow engine |
| `mysql-8` / `mysql-9` | slot resource | MySQL 8.4 / 9.x (multi-version routing; behind the `mysql` profile) |
| `rabbitmq-1` | slot resource | RabbitMQ (AMQP + management UI) |
| `chrome-1` | slot resource | Headless Chrome — **no host port**, reached over the stack network |
| `hatchet-meta-pg` | internal infra | Hatchet's own meta database (the engine's, not kailash's) |
| `kailash-tunnel` | tunnel | chisel server for chrome-slot egress (control port only) |
| `kailash-tunnel-client` | tunnel | chisel client — exits cleanly and is skipped when its credentials are not configured |

Conventions worth knowing:

- **Instance name = service name.** `kailash-init` registers each slot
  resource under its compose service name, so `pg-1` the container is `pg-1`
  the instance.
- **State databases are separate from slot resources.** `hatchet-meta-pg`
  (hatchet's state) is a dedicated instance, so meta traffic never competes
  with slot workloads. kailash's own meta database defaults to SQLite under
  the stack's `./data` directory — see
  [Meta & Snapshot Stores](meta-and-snapshot-stores.md) to switch it to an
  external MySQL server.
- **Health checks are real checks, not TCP connects.** The kailash service
  health check is an HTTP `GET /actuator/health`; a docker-proxy listener
  answering TCP would report "healthy" long before the app is up.
- **One kailash replica, by design.** kailash is built for a single-instance
  deployment; do not scale the `kailash` service out.
- **The CDP relay is also single-replica and stateful.** Existing WebSocket
  bridges live in its memory. `KAILASH_CHROME_PUBLIC_BASE_URL` defaults to
  `http://kailash-cdp-relay:18081` inside the stack; set it to an address your
  consumers can dial (for example `http://127.0.0.1:18081` on the host). To
  roll back to the embedded relay, point it at `http://kailash:18080`, stop
  `kailash-cdp-relay`, and recreate `kailash`.

## Default port map

Defaults from `.env.example` — change them there if something collides. All
are host-published except where noted:

| Port | Serves |
| --- | --- |
| 18080 | kailash REST API + embedded web UI |
| 18081 | standalone CDP relay (Chrome WebSocket traffic) |
| 18082 | BYOC agent (embedded relay, `byoc` profile only) |
| 19100 | reverse tunnel (chisel) control port — bound on loopback |
| 15432 | PostgreSQL |
| 15433 | Hatchet's own meta PostgreSQL |
| 16379 | Redis |
| 19200 | Elasticsearch |
| 19000 / 19001 | MinIO API / console |
| 17077 / 18888 | Hatchet gRPC / REST |
| 13306 / 13307 | MySQL 8.4 / 9.x |
| 15672 / 19672 | RabbitMQ AMQP / management UI |

`chrome-1` publishes **no** host port — it is reachable only inside the stack
network. The tunnel client publishes none either: it dials out to the server's
loopback control port and reverse-registers its SOCKS port inside the stack
network.

## Env key layering

Two files drive every compose invocation (`--env-file .env --env-file
.env.secrets`). Neither ships in the repository: `.env.example` is the template
for the first, and the second you create yourself.

- **`.env`** — created from `.env.example`: all image tags, the port map
  above, and non-secret values (database usernames, the hatchet admin email).
  Changing a port or an image tag happens here.
- **`.env.secrets`** — created by you; the compose-required secrets. Compose
  fails fast with `missing <KEY>` at `up` when one is absent:

| Key | Meaning |
| --- | --- |
| `KAILASH_ROOT_PASSWORD` | ROOT account seed password (kailash refuses to start when it is missing OR shorter than 12 characters — the root account is the single highest-privilege account, so the floor is stricter than the 8 required for user-created accounts) |
| `KAILASH_CDP_RELAY_AGENT_PASSWORD` | Password of the relay AGENT account. In local mode, `kailash-init` creates this account and the relay logs in with the same credentials, caching the token and logging in again after a 401; no manual token is needed. In external mode during this phase, additionally set `KAILASH_CDP_RELAY_CONTROL_PLANE_TOKEN` to an IAM ROOT service token |
| `KAILASH_CLIENT_PASSWORD` | Password of the client user `kailash-init` seeds (`KAILASH_CLIENT_USER` overrides the default username) — use it for slot traffic and keep `root` for administration |
| `MINIO_ROOT_USER` / `RABBITMQ_DEFAULT_USER` / `MINIO_ROOT_PASSWORD` / `MYSQL_ROOT_PASSWORD` / `RABBITMQ_DEFAULT_PASSWORD` / `REDIS_ADMIN_PASSWORD` / `HATCHET_ADMIN_PASSWORD` | Infra admin usernames and credentials — the same values `kailash-init` registers as each instance's `adminCredentials`, so they must match the service configuration in `docker-compose.yml` |
| `HATCHET_META_PG_PASSWORD` | Password of hatchet's own meta database |
| `INFRA_HOST_ADDR` | The address consumers dial; registered verbatim in instance endpoints and used by the engine's health probes, so it must be reachable from both your machine and the stack's containers |

## Image upgrades (manual — compose never auto-pulls for you)

Image tags live in `.env`. Upgrading is a deliberate four-step procedure:

1. **Edit `.env`** — set the new tag on the relevant `*_IMAGE` key (pin a
   digest if you want reproducible pulls).
2. **Pull** — `docker pull <new image>`.
3. **Recreate** — `docker compose --env-file .env --env-file .env.secrets up -d`.
4. **Verify** — `curl -fsS http://<your-host>:18080/actuator/health`, then
   acquire, use and release a real slot end to end.

Upgrade the `KAILASH_INIT_IMAGE` together with `KAILASH_APP_IMAGE` — the
instance-registration and readiness logic ships in the init image, and the two
belong to the same release. `KAILASH_CDP_RELAY_IMAGE` shares that release and
must be upgraded with them so the control plane and relay pass the startup
SDK-major compatibility check. `KAILASH_AGENT_IMAGE` belongs to the same
release line — an agent must match the control plane's SDK major (the agent
fails fast at registration otherwise).

If the upgrade changes the meta database schema, read the Flyway caution in
[Meta & Snapshot Stores](meta-and-snapshot-stores.md) before switching images.

## BYOC agent (profile `byoc`) { #byoc-agent-profile-byoc }

`kailash-agent` is the BYOC data-plane executor: it holds your resource
credentials locally, declares the instance inventory to the control plane on
startup, executes slot driver operations delivered through the operation
queue, and reports health by heartbeat. In a real BYOC deployment the agent
runs **in your own environment** next to the resources it manages — it is not
part of this stack.

The stack ships an agent service section behind the `byoc` profile purely for
local bring-up and demos:

```bash
# 1. Copy the sample and declare the stack's infra as agent instances
cp kailash-agent/src/main/resources/agent-example.yml e2e/stack/agent/agent.yml
#    (point the endpoints at INFRA_HOST_ADDR; the directory is gitignored —
#    the file carries instance admin credentials)

# 2. Create the agent account (one account per agent; agentId = username)
curl -u root:<KAILASH_ROOT_PASSWORD> -X POST http://127.0.0.1:18080/api/users \
  -H 'Content-Type: application/json' \
  -d '{"username":"byoc-demo-agent","password":"<at-least-8-chars>","role":"AGENT"}'

# 3. Start it alongside the stack
docker compose --env-file .env --env-file .env.secrets --profile byoc up -d kailash-agent
```

The section mounts `./agent:/agent:ro` (the `agent.yml` above), resolves the
`KAILASH_AGENT_USERNAME` / `KAILASH_AGENT_PASSWORD` placeholders from the env
files (missing → compose fails fast at interpolation), and publishes host port
`18082` (18081 belongs to the standalone relay). Because the agent executes
driver IO, instances it declares appear with `origin: AGENT` and its
`agentId` in the instance list; acquire on them routes through the operation
queue instead of the control plane's in-process drivers.

## What's next

How instances get registered (and how to add ones outside the stack), plus the
category on/off switch: [Instances & Enablement](instances-and-enablement.md).
