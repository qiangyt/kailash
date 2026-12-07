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
| `kailash` | core | The kailash control plane — REST API + embedded web UI; driver-free (all driver IO is dispatched to agents) |
| `kailash-agent` | data plane | The stack's public data-plane agent — reads the rendered instance inventory (`agent-runtime.yml`), connects to the control plane over one reverse JSON-RPC WebSocket, registers the instances, executes every driver operation, and hosts an embedded CDP relay (host port 18082) |
| `kailash-cdp-relay` | data plane | Standalone CDP relay on port 18081; enabled by default and healthy-gated before the stack is declared ready — bridges survive control-plane restarts |
| `kailash-init-accounts` | core | One-shot container: seeds the accounts (client user, relay AGENT, public agent AGENT) and exits — lands before relay/agent first login |
| `kailash-init` | core | One-shot container: conditional ops account bootstrap, verifies readiness, exits |
| `pg-1` | slot resource | PostgreSQL |
| `es-1` | slot resource | Elasticsearch |
| `redis-1` | slot resource | Redis |
| `minio-1` | slot resource | MinIO |
| `hatchet-1` | slot resource | Hatchet workflow engine |
| `mysql-8` / `mysql-9` | slot resource | MySQL 8.4 / 9.x (multi-version routing; behind the `mysql` profile) |
| `rabbitmq-1` | slot resource | RabbitMQ (AMQP + management UI) |
| `chrome-1` | slot resource | Headless Chrome — **no host port**, reached over the stack network |
| `demo-1` | (declared) | The demo category's placement anchor — declared in `agent.yml` (no container; demo resources are in-memory) |
| `hatchet-meta-pg` | internal infra | Hatchet's own meta database (the engine's, not kailash's) |
| `kailash-tunnel` | tunnel | chisel server for chrome-slot egress (control port only) |
| `kailash-tunnel-client` | tunnel | chisel client — exits cleanly and is skipped when its credentials are not configured |

Conventions worth knowing:

- **Instance name = service name.** The agent's `agent.yml` declares each
  slot resource under its compose service name, so `pg-1` the container is
  `pg-1` the instance.
- **The agent's inventory is a template plus a render step.** `agent.yml`
  is a static template checked into the stack directory; endpoints contain a
  `${INFRA_HOST_ADDR}` placeholder that the launcher (`up.py`) replaces with
  the probed host address, writing `runtime/agent-runtime.yml` — that rendered
  file is what the agent container mounts. The manual equivalent
  (`runtime/` is gitignored — absent from a fresh clone, create it first):
  `mkdir -p runtime && sed "s/\${INFRA_HOST_ADDR}/$INFRA_HOST_ADDR/g"
  agent/agent.yml > runtime/agent-runtime.yml`. Chrome is the exception: it
  keeps the in-stack service name (`http://chrome-1:9222`) and is not rendered.
- **State databases are separate from slot resources.** `hatchet-meta-pg`
  (hatchet's state) is a dedicated instance, so meta traffic never competes
  with slot workloads. kailash's own meta database defaults to SQLite under
  the stack's `./data` directory — see
  [Meta & Snapshot Stores](meta-and-snapshot-stores.md) to switch it to an
  external MySQL server. The agent's snapshot payloads live under
  `./data/agent-snapshots` — a bind mount the `kailash-agent` service mounts
  at the agent's in-container `agent.snapshot.dir` (`/data/agent-snapshots`),
  created and ownership-aligned by the launcher before `up`; back it up
  together with `./data` (losing it leaves snapshot metadata in the meta
  database without payloads — unrecoverable).
- **Health checks are real checks, not TCP connects.** The kailash service
  health check is an HTTP `GET /actuator/health`; a docker-proxy listener
  answering TCP would report "healthy" long before the app is up.
- **One kailash replica, by design.** kailash is built for a single-instance
  deployment; do not scale the `kailash` service out. The same holds for the
  agent (its WebSocket identity and snapshot store are per-process).
- **The standalone relay is also single-replica and stateful.** Existing
  WebSocket bridges live in its memory. Chrome slot endpoints point at the
  **agent's embedded relay** by default (`KAILASH_AGENT_PUBLIC_BASE_URL`,
  host port `18082` in this stack); the standalone relay on `18081` is the
  bridge-survives-restart deployment option. To point chrome slots at the
  standalone relay instead, set the chrome instance's `public_base_url`
  attribute (per-instance override) or the agent-level base URL.

## Default port map

Defaults from `.env.example` — change them there if something collides. All
are host-published except where noted:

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

`chrome-1` publishes **no** host port — it is reachable only inside the stack
network. The tunnel client publishes none either: it dials out to the server's
loopback control port and reverse-registers its SOCKS port inside the stack
network.

## Env key layering

Two files drive every compose invocation (`--env-file .env --env-file
.env.local`). `.env` is created from `.env.example`; `.env.local` is the
git-tracked team-shared weak-credential file for the isolated test stack only.
Real deployments manage strong credentials independently and do not use
`e2e/stack/` for secret management.

- **`.env`** — created from `.env.example`: all image tags, the port map
  above, and non-secret values (database usernames, the hatchet admin email).
  Changing a port or an image tag happens here.
- **`.env.local`** — git-tracked shared weak credentials for the isolated test
  stack. Compose fails fast with `missing <KEY>` at `up` when one is absent:

| Key | Meaning |
| --- | --- |
| `KAILASH_ROOT_PASSWORD` | ROOT account seed password (kailash refuses to start when it is missing OR shorter than 12 characters — the root account is the single highest-privilege account, so the floor is stricter than the 8 required for user-created accounts) |
| `KAILASH_META_ENCRYPTION_KEY` | Required Base64-encoded 32-byte key for meta-database encryption. There is no default; the app and Flyway must receive the same value. The tracked e2e value is test-only |
| `KAILASH_CDP_RELAY_AGENT_PASSWORD` | Password of the relay AGENT account. In local mode, `kailash-init-accounts` seeds this account and the relay logs in with the same credentials, caching the token and logging in again after a 401; no manual token is needed. In external mode during this phase, additionally set `KAILASH_CDP_RELAY_CONTROL_PLANE_TOKEN` to the token of a dedicated IAM user that maps to AGENT (`sub` listed in `KAILASH_AUTH_EXTERNAL_AGENT_USERS`, or roles contain an `agent-roles` code) — not an admin token, not a machine token |
| `KAILASH_PUBLIC_AGENT_USERNAME` / `KAILASH_PUBLIC_AGENT_PASSWORD` | The stack agent's AGENT account — `kailash-init-accounts` seeds it and the agent logs in with the same credentials (`agentId` = username) |
| `KAILASH_CLIENT_PASSWORD` | Password of the client user `kailash-init-accounts` seeds (`KAILASH_CLIENT_USER` overrides the default username) — use it for slot traffic and keep `root` for administration |
| `MINIO_ROOT_USER` / `RABBITMQ_DEFAULT_USER` / `MINIO_ROOT_PASSWORD` / `MYSQL_ROOT_PASSWORD` / `RABBITMQ_DEFAULT_PASSWORD` / `REDIS_ADMIN_PASSWORD` / `HATCHET_ADMIN_PASSWORD` | Infra admin usernames and credentials — the same values the agent resolves into its `agent-runtime.yml` placeholders, so they must match the service configuration in `docker-compose.yml` |
| `HATCHET_META_PG_PASSWORD` | Password of hatchet's own meta database |

`INFRA_HOST_ADDR` is the address consumers dial. The launcher probes it (or
honors your export) and renders it into `runtime/agent-runtime.yml`, so it
lands verbatim in the endpoints the agent registers — it must be reachable
from both your machine and the stack's containers. Besides the render step it
still feeds four compose interpolations directly: the `hatchet-1` service's
`SERVER_URL` / `SERVER_AUTH_COOKIE_DOMAIN` / `SERVER_GRPC_BROADCAST_ADDRESS`
and the `kailash-agent` service's `HATCHET_META_PG_JDBC_URL` — the variable
must be exported (or passed through) for `up` to succeed.

## Meta encryption key and V027

Real deployments must generate and inject their own key; the value tracked in
`e2e/stack/.env` is deliberately public and test-only:

```bash
openssl rand -base64 32
```

The decoded value must be exactly 32 bytes. Store it in your deployment secret
manager and inject the same `KAILASH_META_ENCRYPTION_KEY` into the kailash app
container. Kailash uses AES-256-GCM for slot credentials, slot specs, operation
payloads/results and credential-group passwords. Usernames remain readable.
There is no default and no plaintext read fallback: a missing/invalid key,
corrupt ciphertext or unknown version prevents startup or fails the operation.

For an existing deployment, upgrade in this order:

1. Stop all writers and back up the meta database (and agent snapshot payloads).
2. Inject the key into the new app image's environment before starting it.
3. Start the new image; Flyway runs **V027** before the app accepts traffic.
   V027 encrypts legacy plaintext in batches of 500 rows and fails if the key is
   missing, ciphertext cannot be authenticated, or plaintext remains.
4. Verify the app is healthy and exercise acquire/use/release before reopening
   writers.

Do not rotate by changing only the environment variable: existing `v1` rows
were encrypted with the old key and will no longer decrypt. Rotation requires a
maintenance window, the old key to decrypt, the new key to re-encrypt, and a
verified backup/restore path.

## Image upgrades (manual — compose never auto-pulls for you)

Image tags live in `.env`. Upgrading is a deliberate four-step procedure:

1. **Edit `.env`** — set the new tag on the relevant `*_IMAGE` key (pin a
   digest if you want reproducible pulls).
2. **Pull** — `docker pull <new image>`.
3. **Recreate** — `docker compose --env-file .env --env-file .env.local up -d`.
4. **Verify** — `curl -fsS http://<your-host>:18080/actuator/health`, then
   acquire, use and release a real slot end to end.

Upgrade `KAILASH_INIT_IMAGE` and `KAILASH_AGENT_IMAGE` together with
`KAILASH_APP_IMAGE` — the account seeding and readiness logic ships in the
init image, and the agent's register/instruction channel ships with the
control plane. `KAILASH_CDP_RELAY_IMAGE` shares that release and must be
upgraded with them so the control plane and relay pass the startup
SDK-major compatibility check. The agent channel has no runtime version
handshake: stop the agent before upgrading the control plane and start the
new agent afterwards — matching releases is operations discipline. An
upgrade that changes the meta database schema runs its Flyway migration at
startup; read the Flyway caution in
[Meta & Snapshot Stores](meta-and-snapshot-stores.md) before switching
images.

## The kailash-agent service (public data-plane agent) { #byoc-agent-profile-byoc }

The stack's `kailash-agent` service is the **default** data-plane executor:
every slot operation the control plane accepts is executed by this process
(or by an agent you run elsewhere). It

- holds the infrastructure admin credentials **locally** (resolved from env
  into `agent-runtime.yml`; never sent to the control plane);
- keeps a single **outbound** reverse JSON-RPC WebSocket to the control plane
  (the engine dispatches driver operations over that connection and the agent
  returns results on it — no queue, no polling);
- declares the instance inventory on connect (full-replacement register) and
  reports per-instance health in heartbeat notifies;
- stores snapshot payloads under its own `agent.snapshot.dir`.

In this stack the agent runs beside the resources it manages — that is also
exactly the shape of a LAN or BYOC deployment, except the agent process (and
the credentials, and the snapshots) live on **your** side while pointing at
the same public control plane. See
[Instances & Enablement](instances-and-enablement.md) for writing an
`agent.yml` for external resources, and
[API Reference](../api-reference.md#data-plane-internal-endpoints) for the
channel's wire surface.

## What's next

How instances get declared (and how to add ones outside the stack), plus the
category on/off switch: [Instances & Enablement](instances-and-enablement.md).
