---
tags: [administration]
---

# Instances & Enablement

This page is the operator side of the instance pool: how the bundled instances
get registered at stack startup, how to register resources that live outside
the Compose stack, and how the per-category enable/disable hot switch behaves.
The pool concepts — health probing, placement, version routing — are in
[Instances & Placement](../concepts/instances-placement.md).

## Stack-startup registration: the init container

`kailash-init` is a one-shot container: it runs to completion during `up` and
exits. It does three jobs, in order:

1. **Seed the client user** — only when `KAILASH_CLIENT_PASSWORD` is set
   (`KAILASH_CLIENT_USER` overrides the default username). The reference stack
   sets both, so slot traffic can use the client account while `root` stays
   reserved for administration.
2. **Register every instance** listed in its `INSTANCES` env var. Each
   instance's settings arrive as prefixed env keys — the prefix is the
   uppercased instance name with `-` becoming `_` — for example
   `PG_1_CATEGORY`, `PG_1_ENDPOINT`, plus the management credential pair
   (`PG_1_ADMIN_USERNAME` / `PG_1_ADMIN_PASSWORD`), which map to the
   registration API's `adminCredentials`. Extra driver attributes ride as
   `..._ATTR_<key>` pairs. The endpoint host is the address consumers dial
   (`INFRA_HOST_ADDR`): the engine's health probes and the consumers must both
   be able to reach that address, so it has to be picked accordingly.
3. **Verify readiness** — every category is present and its expected instances
   are registered (registration itself probes connectivity), then the container exits 0.

Operational semantics:

- **Exit code 0 = the whole stack is ready.** Anything else means a specific
  instance failed — inspect with `docker logs kailash-init`.
- **Re-running `up` re-runs init** — every init step is idempotent, so a
  re-run is safe and takes seconds; registration is an upsert that overwrites
  and re-probes the row. A full `down` / `up` cycle works too and matches the
  operations convention.
- The init image carries this registration/readiness logic — upgrade it
  together with the app image (see
  [Compose Stack Reference](compose-stack.md)).

## External instances: resources outside the stack

Anything that is not a compose service — a database on another host, a managed
Elasticsearch — joins the pool through the same registration API
(`PUT` / `DELETE /api/categories/{category}/instances/{name}`, ROOT-only):

```bash
curl -sS -u root:<password> -X PUT \
  http://<your-host>:18080/api/categories/postgresql/instances/pg-remote-1 \
  -H 'Content-Type: application/json' \
  -d '{
    "version": "18",
    "endpoint": "jdbc:postgresql://<your-host>:15432/kailash",
    "adminCredentials": {"username": "kailash", "password": "<password>"},
    "capacity": 50,
    "attributes": {}
  }'

curl -sS -u root:<password> -X DELETE \
  http://<your-host>:18080/api/categories/postgresql/instances/pg-remote-1
```

Facts to know:

- **Server-side validation is the source of truth**: the engine probes the
  endpoint with the given credentials and rejects unreachable instances
  (`400 SLOT-1012`) instead of parking them broken.
- Deregistration is refused while the instance still holds active slots
  (`409 SLOT-1013`).
- Each instance's declared `capacity` is capped by the plugin's built-in
  ceiling (`maxCapacity`: pg / es / mysql / rabbitmq / chrome default **50**,
  hatchet **20**, minio **100** — configurable per plugin via
  `KAILASH_PLUGIN_<PREFIX>_MAX_CAPACITY` — `<PREFIX>` is the plugin's
  properties prefix, not always the category name: PostgreSQL's is `PG`
  (`KAILASH_PLUGIN_PG_MAX_CAPACITY`); Elasticsearch's happens to match its
  category name (`ELASTICSEARCH`); redis is fixed at 16 (the database
  count, not configurable) and demo at 1). Declaring more is refused at
  registration with `400 KAILASH-4001`.

## Category enablement: the hot switch

Every category has an enabled flag. The env keys
(`KAILASH_PLUGIN_<NAME>_ENABLED`) are only the **baseline** — runtime toggles
persist in the meta database and survive restarts; the env value applies only
where no override exists:

```bash
curl -sS -u root:<password> -X POST \
  http://<your-host>:18080/api/categories/mysql/disable
curl -sS -u root:<password> -X POST \
  http://<your-host>:18080/api/categories/mysql/enable
```

The switch is deliberately narrow — enabled gates **acquire only**:

- acquiring from a disabled category → `400 SLOT-1008` (`CATEGORY_DISABLED`);
- everything else stays on: the driver stays assembled, the spec stays
  registered, instances stay registered and keep being probed, and the
  category stays visible in `GET /api/categories`. Disabling is "stop handing
  out new slots", not "uninstall".

Two guardrails:

- disabling a category that still has active slots → `409 SLOT-1002` —
  release those slots (or let their TTL expire) first;
- enable/disable on an unknown category name → `404 SLOT-1009`.

The same toggle exists in the web UI's Categories page — see
[Web UI](../guides/web-ui.md).

## What's next

Where kailash persists these registrations and overrides — and how to back
them up: [Meta & Snapshot Stores](meta-and-snapshot-stores.md).
