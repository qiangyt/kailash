---
tags: [administration]
---

# Instances & Enablement

This page is the operator side of the instance pool: how the bundled instances
get declared at stack startup, how to add resources that live outside the
Compose stack, and how the per-category enable/disable hot switch behaves.
The pool concepts — health reporting, placement, version routing — are in
[Instances & Placement](../concepts/instances-placement.md).

## Stack-startup declaration: agent.yml + the init container

This section describes the **split form** — the `full` and `standard`
reference stacks and the (internal) e2e test stack, where the data plane is a
standalone `kailash-agent` container. Three components split the work, and
none of them is optional in that form:

- **`kailash-agent`** (data plane) reads its `agent.yml` — the declarative,
  full list of instances the agent owns (name, category, endpoint, capacity,
  site, admin credentials) — connects to the control plane with its AGENT
  account, and reports the whole list with full-replacement semantics. This
  is the *only* registration channel: there is no instance-registration REST
  API and no CLI. Editing the inventory means editing `agent.yml` and
  restarting the agent.
- **`kailash-init-accounts`** (one-shot) only seeds the accounts and exits:
  the client user (when `KAILASH_CLIENT_PASSWORD` is set; `KAILASH_CLIENT_USER`
  overrides the default username), the relay AGENT account, and the stack
  agent's AGENT account (`KAILASH_PUBLIC_AGENT_USERNAME` /
  `KAILASH_PUBLIC_AGENT_PASSWORD`) — all idempotent. It only waits for the
  control plane to be healthy, so the accounts land within seconds — before
  the relay/agent first login (a late login would hit the control plane's
  login rate limiter lockout window).
- **`kailash-init`** (one-shot) runs the conditional ops bootstrap and the
  readiness gate. It runs to completion during `up` and exits:

  1. **Ops bootstrap** (conditional) — for instances declaring
     `<PREFIX>_OPS_USERNAME`, seed the low-privilege ops account declared
     for that instance with superuser credentials (idempotent); the whole
     step is skipped when no instance declares it.
  2. **Verify readiness** — poll `GET /api/categories` until the per-category
     instance counts reach `KAILASH_EXPECTED_INSTANCES` (the same inventory
     `agent.yml` declares; the agent's register is what produces those
     counts), and wait for the standalone relay's health. Then exit 0.

Operational semantics:

- **Exit code 0 = the whole stack is ready.** Anything else means a specific
  step failed — inspect with `docker logs kailash-init` (account-seeding
  failures live in `docker logs kailash-init-accounts`).
- The agent and init start in parallel once the control plane is healthy
  (the accounts container has already seeded the credentials; the agent
  retries its login if it ever hits a missing account); init's readiness
  gate is what serializes "everything registered" for
  `docker wait kailash-init`.
- **Re-running `up` re-runs init** — every init step is idempotent, so a
  re-run is safe and takes seconds. The agent re-registers on every
  (re)connect; re-registration is an upsert plus retirement of anything no
  longer declared.
- After moving an instance or rotating credentials, edit `agent.yml` and
  cycle the agent (a full `down` / `up` also works and matches the
  operations convention).
- The init image carries this account/readiness logic — upgrade it
  together with the app and agent images (see
  [Compose Stack Reference](compose-stack.md)).

## The embedded stack: in-process registration

`deploy/embedded/` runs no standalone data-plane container. The agent kernel
is wired into the engine's JVM (`KAILASH_AGENT_EMBEDDED=true` with
`KAILASH_AGENT_EMBEDDED_CONFIG=/agent/agent.yml`) and registers its instances
in-process right after application startup — the declarative `agent.yml`
schema and the full-replacement upsert are the same, but there is no separate
agent process, no standalone CDP relay, no reverse tunnel and no public agent
account. Consequently:

- both init containers run with `--no-relay` (`kailash-init-accounts` also
  with `--accounts-only`): no relay AGENT account is seeded and the readiness
  gate polls only the per-category instance counts
  (`KAILASH_EXPECTED_INSTANCES: "postgresql=1"`) — no relay health check;
- the embedded agent belongs to the system PROVIDER pool with the fixed
  identity `agent-embedded`; its `configs/agent.yml` declares no `site`, and
  tenants reach its instances through provider fallback;
- there is no ops bootstrap in this stack (no instance declares ops
  credentials).

Everything else on this page — editing the inventory, the enable/disable hot
switch, retirement semantics — behaves identically; only the host of the
agent kernel differs.

## External instances: resources outside the stack

Anything that is not a compose service — a database on another host, a managed
Elasticsearch — joins the pool the same declarative way: run a
`kailash-agent` next to the resource (one agent per environment is the
natural unit; the agent must be able to reach the instance's endpoint), write
its `agent.yml` declaring that inventory, and point it at your control plane:

```yaml
# agent.yml (excerpt) — see kailash-agent/src/main/resources/agent-example.yml
agent:
  control-plane-url: http://<your-host>:48080
  username: <agent-account>        # role=AGENT; agentId = username
  password: <agent-account-password>
  snapshot:
    dir: /data/agent-snapshots
  instances:
    - name: pg-remote-1
      category: postgresql
      version: "18"
      endpoint: jdbc:postgresql://<your-host>:45432/kailash
      capacity: 50
      site: site-a                # TENANT-pool agents must declare one site
      admin-username: kailash
      admin-password: <password>

    - name: minio-remote-1
      category: minio
      # Bare http(s)://host:port only: lowercase scheme, explicit port 1-65535,
      # no userinfo, no path/query/fragment.
      endpoint: http://<your-minio-host>:9000
      capacity: 100
      site: site-a                # TENANT-pool agents must declare one site
      admin-username: <minio-admin-user>
      admin-password: <password>
```

Facts to know:

- Create the agent account first (ROOT, `POST /api/users`, `role=AGENT`); one
  account per agent process, `agentId` equals the username.
- Registration is **connectivity-free by design**: the engine validates the
  category, version list and capacity lower bound and runs the SSRF guard on
  the endpoint. MinIO endpoints must additionally be bare
  `http(s)://host:port` values with a lowercase scheme, an explicit port in
  1-65535, no user info, an empty path or only
  `/`, and no query or fragment; the agent rejects invalid declarations locally
  at startup, before the first register. Because `agent.register` is a
  WebSocket notify with no HTTP response, registration validation rejects the
  whole declaration with a 400-class `BadRequestException`; the agent sees the
  WebSocket disconnect with the truncated reason in the close reason. Other
  categories are unaffected. The engine never dials the instance — the
  credentials never leave
  the agent, and only the agent can reach them. An unreachable instance
  shows up as `healthy=false` in the agent's heartbeat reports instead of
  failing registration.
- The declared `capacity` is your own capacity discipline for that instance
  (`capacity ≥ 1`); the plugin ceilings that used to cap it are now agent-side
  configuration (`KAILASH_PLUGIN_<PREFIX>_MAX_CAPACITY` on the agent).
- Removing an instance from `agent.yml` retires it at the next registration —
  refused (`409 SLOT-1013`) while it still holds active slots.

## Viewing the pool: the web UI's Instances page

The web UI has a dedicated **Instances** page (`/instances`) as a read-only
window over this registry: every registered instance of a category with its
live `healthy` flag, active-slot count and capacity, plus the
latest probe's timestamp (`lastProbedAt`), detail text (`lastProbeDetail`)
and resource gauges. Visibility follows the list endpoint's multi-tenant
scope: USER accounts see their own tenant's instances; ROOT and tenant-less
AGENT accounts (platform infrastructure) see all; AGENT accounts with a
tenant see their own tenant's. It is view-only — changing the inventory
still means editing `agent.yml` and cycling the agent, as above. See
[Web UI](../guides/web-ui.md).

## Category enablement: the hot switch

Every category has an enabled flag. The env keys
(`KAILASH_PLUGIN_<NAME>_ENABLED`) are only the **baseline** — runtime toggles
persist in the meta database and survive restarts; the env value applies only
where no override exists:

```bash
curl -sS -u root:<password> -X POST \
  http://<your-host>:48080/api/categories/mysql/disable
curl -sS -u root:<password> -X POST \
  http://<your-host>:48080/api/categories/mysql/enable
```

The switch is deliberately narrow — enabled gates **acquire only**:

- acquiring from a disabled category → `400 SLOT-1008` (`CATEGORY_DISABLED`);
- everything else stays on: the category stays visible in
  `GET /api/categories` (with its spec introspection — the engine reads the
  spec report, not the drivers), instances stay registered and keep being
  health-reported. Disabling is "stop handing out new slots", not
  "uninstall".

Two guardrails:

- disabling a category that still has active slots → `409 SLOT-1002` —
  release those slots (or let their TTL expire) first;
- enable/disable on an unknown category name → `404 SLOT-1009`.

The same toggle exists in the web UI's Categories page — see
[Web UI](../guides/web-ui.md).

## What's next

Where kailash persists the instance registry and category overrides — and how
to back them up: [Meta & Snapshot Stores](meta-and-snapshot-stores.md).
