---
tags: [category]
---

# Hatchet

A `hatchet` slot is a tenant on a shared Hatchet workflow-engine instance,
with its own API token: acquire creates a tenant, mints a tenant-scoped
token, and hands you the gRPC address, the REST management URL, and the
token. Workflow definitions are not kailash's business — your workers
register them with the token, exactly as they would against any Hatchet
instance. This page is the reference for the category.

## Spec fields

`HatchetSlotSpec` has **no category-specific fields** — the whole spec is
`{"category": "hatchet"}` plus the base fields. There is no `seed` either:
structure (workflow definitions) is registered by client workers, not loaded
by kailash, and the tenant slug (`kailash-slot-<slotId>`) is derived
server-side, not client-specified.

The base spec fields apply: `callerApp`, `callerRun` and `timeoutSeconds` are
required everywhere — see
[Specs & Credentials](../concepts/specs-credentials.md). The three optional
engine-wide fields are restricted here:

- `requestedCredentials` — **not supported**: any non-null value is a
  fail-fast `400`. Every hatchet slot is its own tenant with its own token;
  there is no sharing model.
- `precreateResource` — the tenant is always created at acquire (`null` and
  `true` are equivalent — the tenant is what your application consumes
  directly); explicit `false` is rejected with `400`.
- `version` — the driver declares no version patterns, so `version` must be
  `null`; any value is a `400`.

## Credentials and connecting

The acquire response carries:

- `resourceName` — the tenant UUID (not the slug).
- `connection` — the structured connection: `host`/`port` with `scheme` left
  `null` — a bare gRPC address has no URL scheme — plus `managementUrl` (the
  REST address, e.g. `http://<your-host>:48888`; `null` when the instance
  registers none). The REST port is independent of the gRPC port — don't try
  to derive one from the other.
- `urls` — `grpc`: the bare `host:port` — the category's only key, and there
  is no `Auth` variant (the token is a credential option, not URL material):

  ```text
  <your-host>:47077
  ```
- `credentials` — `token` only (`username`/`password` are `null`): a
  tenant-scoped token minted at acquire.
- `status`, `expiresAt` — the usual slot bookkeeping.

Two ways in:

- **Workers and SDK clients** connect to `urls.grpc` (gRPC) with the token —
  the standard Hatchet env vars `HATCHET_CLIENT_HOST_PORT` and
  `HATCHET_CLIENT_TOKEN` are all they need.
- **REST calls** go to `connection.managementUrl` with
  `Authorization: Bearer <token>`. Tenant-scoped endpoints carry the tenant
  id in the path (`/api/v1/tenants/{tenant}/...`) — the tenant id is
  `resourceName`.

## Minimal example

```bash
curl -sS -u <user>:<password> -X POST http://<your-host>:48080/api/slots \
  -H 'Content-Type: application/json' \
  --data @- <<'JSON'
{"spec":{"category":"hatchet","callerApp":"my-suite","callerRun":"run-001","timeoutSeconds":900}}
JSON
```

Response `200` (values abbreviated):

```json
{
  "slotId": "slot-V1StGXR8-Z5jdHi6B-myT",
  "category": "hatchet",
  "resourceName": "7f3d9c2e-1a2b-4c5d-8e9f-0a1b2c3d4e5f",
  "connection": {
    "category": "hatchet", "scheme": null,
    "host": "<your-host>", "port": 47077,
    "managementUrl": "http://<your-host>:48888"
  },
  "urls": { "grpc": "<your-host>:47077" },
  "credentials": { "token": "..." },
  "status": "ALLOCATED",
  "expiresAt": "2027-01-01T12:15:00Z"
}
```

Use it with any Hatchet SDK:

```bash
export HATCHET_CLIENT_HOST_PORT='<your-host>:47077'
export HATCHET_CLIENT_TOKEN='<token>'
# register workers and trigger workflows as usual — everything lands in your tenant
```

Release when done — token records are revoked and the tenant is soft-deleted,
immediately freeing its slug:

```bash
curl -sS -u <user>:<password> -X DELETE \
  'http://<your-host>:48080/api/slots/slot-V1StGXR8-Z5jdHi6B-myT'
```

## Snapshots and restore

A hatchet snapshot is a **rollback reset**, not a data copy. `POST
/api/slots/{slotId}/snapshot` records the identifiers of the tenant's named
entities (crons, scheduled runs, rate limits); a restore cancels in-flight
runs and deletes the entities created after the snapshot, keeping the
baseline ones. Run history is append-only and never touched. The general
mechanics are covered in [Snapshots](../concepts/snapshots.md).

Because the baseline holds identifiers rather than content, a hatchet
snapshot cannot seed a new tenant — there is nothing to pour into it.
Template distribution is therefore **unsupported by design**: acquiring a
slot with a hatchet `snapshotId` fails with `501 SLOT-1020`
(`kailash.snapshot.template_distribution_unsupported`) instead of quietly
producing an empty tenant. A true tenant copy — capturing full entity
definitions and rebuilding them in a new tenant — is a possible future
direction, not a current capability.

## Notes

- **Deprovision is a single path**: release revokes the tenant's token records,
  then soft-deletes the tenant through the engine's
  `DELETE /api/v1/tenants/{tenant}` API — the slug is freed for reuse
  immediately. A reap job deletes the physical data after a grace period.
  Already-issued JWTs may still be accepted by individual read endpoints, so
  release must not be treated as immediate token invalidation.
- **First-task latency is pre-paid**: scheduling is already set up for the
  tenant at acquire time, so the first workflow
  typically starts in seconds, not tens of seconds.
- **Capacity**: the per-instance tenant ceiling defaults to 20 (driver
  guardrail `kailash.plugin.hatchet.max-capacity`).
