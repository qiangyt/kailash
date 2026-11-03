---
tags: [category]
---

# Hatchet

A `hatchet` slot is a tenant on a shared Hatchet workflow-engine instance,
with its own API token: acquire creates a tenant, mints a tenant-scoped
token, and hands you the gRPC endpoint, the REST management URL, and the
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
- `endpoint` — the consumer gRPC address, `host:port` with no scheme — where
  workers and clients connect.
- `managementUrl` — the REST address, e.g. `http://<your-host>:18888`. This
  field is non-null only for hatchet. The REST port is independent of the
  gRPC port — don't try to derive one from the other.
- `credentials` — `token` only (`username`/`password` are `null`): a
  tenant-scoped token minted at acquire.
- `status`, `expiresAt` — the usual slot bookkeeping.

Two ways in:

- **Workers and SDK clients** connect to `endpoint` (gRPC) with the token —
  the standard Hatchet env vars `HATCHET_CLIENT_HOST_PORT` and
  `HATCHET_CLIENT_TOKEN` are all they need.
- **REST calls** go to `managementUrl` with
  `Authorization: Bearer <token>`. Tenant-scoped endpoints carry the tenant
  id in the path (`/api/v1/tenants/{tenant}/...`) — the tenant id is
  `resourceName`.

## Minimal example

```bash
curl -sS -u <user>:<password> -X POST http://<your-host>:18080/api/slots \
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
  "endpoint": "<your-host>:17077",
  "managementUrl": "http://<your-host>:18888",
  "credentials": { "token": "..." },
  "status": "PROVISIONED",
  "expiresAt": "2026-01-01T12:15:00Z"
}
```

Use it with any Hatchet SDK:

```bash
export HATCHET_CLIENT_HOST_PORT='<your-host>:17077'
export HATCHET_CLIENT_TOKEN='<token>'
# register workers and trigger workflows as usual — everything lands in your tenant
```

Release when done — all tokens are revoked and the tenant is deleted:

```bash
curl -sS -u <user>:<password> -X DELETE \
  'http://<your-host>:18080/api/slots/slot-V1StGXR8-Z5jdHi6B-myT?forceDrop=true'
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

- **Deprovision is a single path**: release revokes every token minted for
  the tenant, then soft-deletes the tenant through the engine's
  `DELETE /api/v1/tenants/{tenant}` API — the engine marks it `deletedAt`
  and frees the slug, and removes the rows after a grace
  period. The token you held stops working immediately.
- **First-task latency is pre-paid**: right after creating the tenant,
  acquire assigns it a scheduler partition directly, so the first workflow
  typically starts in seconds, not tens of seconds.
- **Capacity**: the per-instance tenant ceiling defaults to 20 (driver
  guardrail `kailash.plugin.hatchet.max-capacity`).
