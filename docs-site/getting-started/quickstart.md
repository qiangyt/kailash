# Quickstart

This page is for first-time kailash users: it brings up the full stack with
Docker Compose and walks you to your first slot — about five minutes.

## Prerequisites

- Docker with Docker Compose v2
- `curl`, and `redis-cli`
  (`apt install redis-tools` / `brew install redis`)

## 1. Get the stack assets

```bash
git clone https://github.com/qiangyt/kailash.git
cd kailash/e2e/stack
```

`e2e/stack/` ships the whole stack as one Compose project: the kailash server,
instances for every resource category (PostgreSQL, Elasticsearch, Redis,
MinIO, Hatchet, MySQL 8.4 + 9.x, RabbitMQ, headless Chrome), the standalone
CDP (Chrome DevTools Protocol) relay, the reverse tunnel server for chrome slots, and a one-shot
`kailash-init` container that creates the local
accounts, registers those instances and checks relay readiness.

## 2. Configure

```bash
cp .env.example .env
```

`.env` holds image tags, ports and non-secret defaults — adjust it if a port
collides. The stack also needs a `.env.secrets` with the required passwords
(compose fails fast on a missing one; `.env.example` lists every key). Create
it before starting:

```bash
cat > .env.secrets <<'EOF'
KAILASH_ROOT_PASSWORD=<pick a password, 12+ characters>
KAILASH_CLIENT_PASSWORD=<pick a password>
MINIO_ROOT_PASSWORD=<pick a password>
MYSQL_ROOT_PASSWORD=<pick a password>
RABBITMQ_DEFAULT_PASSWORD=<pick a password>
REDIS_ADMIN_PASSWORD=<pick a password>
HATCHET_ADMIN_PASSWORD=<pick a password>
HATCHET_META_PG_PASSWORD=<pick a password>
KAILASH_CDP_RELAY_AGENT_PASSWORD=<pick a password>
EOF
```

In local mode, `kailash-init` creates the relay AGENT account and the relay
logs in with the same credentials; you do not need to create a token yourself.

Finally export the address consumers will dial — it has to be reachable both
from your machine and from inside the stack's containers:

```bash
export INFRA_HOST_ADDR=<an address both sides can reach, e.g. your LAN IP>
```

## 3. Start the stack

```bash
docker compose --env-file .env --env-file .env.secrets --profile mysql up -d
docker wait kailash-init
```

`kailash-init` is a one-shot container: it seeds the client user, registers the
instances and verifies readiness, then exits. **Exit code 0 means the stack is
ready.** If `docker wait` prints anything else, `docker logs kailash-init`
shows which instance failed.

## 4. Acquire your first slot (Redis)

Every `/api/*` call is authenticated — anonymous requests get 401. The `root`
password you set in `.env.secrets` works for everything:

```bash
curl -sS -u root:<password> -X POST http://<your-host>:18080/api/slots \
  -H 'Content-Type: application/json' \
  -d '{"spec":{"category":"redis","callerApp":"quickstart","callerRun":"first-try","timeoutSeconds":300}}'
```

Response `200` (values abbreviated):

```json
{
  "slotId": "slot-V1StGXR8-Z5jdHi6B-myT",
  "category": "redis",
  "resourceName": "3",
  "endpoint": "redis://<your-host>:16379",
  "credentials": { "username": "slot-slot-V1StGXR8-Z5jdHi6B-myT", "password": "..." },
  "status": "ALLOCATED",
  "expiresAt": "2027-01-01T12:05:00Z"
}
```

- `endpoint` + `credentials` are your connection parameters. A Redis slot is one
  logical database on a shared instance plus a per-slot ACL (Access Control
  List) user;
  `resourceName` carries the database index (`0`-`15`).
- `expiresAt` is the hard deadline: acquire time plus `timeoutSeconds`. When it
  passes, the slot is reclaimed automatically.
- `timeoutSeconds` is **required** — omitting it is a 400. The cap is the
  server-side `kailash.slot.max-timeout` (default 1h).

## 5. Use it

`redis-cli` takes a URI built from `endpoint`, `credentials` and the database
index from `resourceName`:

```bash
redis-cli -u redis://slot-slot-V1StGXR8-Z5jdHi6B-myT:<password>@<your-host>:16379/3 ping
# PONG
```

## 6. Release it

```bash
curl -sS -u root:<password> -X DELETE \
  'http://<your-host>:18080/api/slots/slot-V1StGXR8-Z5jdHi6B-myT?forceDrop=true'
```

`forceDrop=true` (the default) destroys the underlying resource together with
the slot. The TTL is only the safety net for crashed callers — releasing
explicitly as soon as you are done is the expected hygiene.

## What's next

- [Deploy Your Own](deploy-your-own.md) — the full deployment reference: first
  deploy steps, port map, day-to-day operations.
- [Your First Slot](first-slot.md) — the complete slot lifecycle with
  PostgreSQL: seed data, snapshots, and acquiring a new slot from a snapshot.
- [Auth & Ownership](../concepts/auth-ownership.md) — how users, roles and
  slot ownership work.
