---
tags: [category]
---

# Demo

A `demo` slot is a few strings in kailash's own memory — no container, no
network resource, no credentials. It exists for two reasons: it is the
engine's **zero-container regression driver** (the full slot lifecycle —
acquire, provision, snapshot, restore, release — exercised against an
in-memory state machine), and it is the **reference template for writing your
own plugin**: every `SlotDriver` SPI method has its minimal correct
implementation here. If you are learning plugin development, read this
plugin's source first; the Plugin Development chapter walks through it.

## Spec fields

Category-specific fields of `DemoSlotSpec`:

| Field | Type | Required | Default | Meaning |
| --- | --- | --- | --- | --- |
| `label` | string | no | `null` | A free-form label carried in the spec. The driver does not act on it — it exists to demonstrate what a category-specific pass-through field looks like. |
| `seed` | object | no | empty | String entries appended to the slot's in-memory list at provision; see [Seed fields](#seed-fields). |

The base spec fields apply as well: `callerApp`, `callerRun` and
`timeoutSeconds` are required everywhere — see
[Specs & Credentials](../concepts/specs-credentials.md). The three optional
engine-wide fields are deliberately restricted here:

- `requestedCredentials` — **not supported**: any non-null value is a
  fail-fast `400`. An in-memory list has no credentials, so there is no
  sharing model.
- `precreateResource` — **not supported**: there is no resource entity to
  create (the "resource" is a few in-memory entries), so *any* non-null value
  (`true` or `false`) is a `400`. The default (`null`) is the only accepted
  value.
- `version` — the driver declares no version patterns, so `version` must be
  `null`; any value is a `400`.

## Seed fields

`DemoSeedSpec` — the `seed` object:

| Field | Type | Required | Default | Meaning |
| --- | --- | --- | --- | --- |
| `entries` | string[] | no | `[]` | String entries appended to the slot's in-memory list at provision, in order. A `null` element is rejected with an index-bearing error. |

## Credentials and connecting

The acquire response carries:

- `resourceName` — `demo-<slotId>` — a placeholder; there is no real resource
  to name.
- `endpoint` — the fixed string `demo://in-memory`.
- `credentials` — `null`.
- `status`, `expiresAt` — the usual slot bookkeeping; TTL and timeout
  reclamation work exactly like any other category.

There is nothing to connect to — the point of demo is the lifecycle API
itself: acquire, seed, snapshot, restore, probe, release.

## Minimal example

Acquire with a label and an inline seed — one call lands you at
`PROVISIONED`:

```bash
curl -sS -u <user>:<password> -X POST http://<your-host>:18080/api/slots \
  -H 'Content-Type: application/json' \
  --data @- <<'JSON'
{"spec":{"category":"demo","label":"hello","callerApp":"my-suite","callerRun":"run-001","timeoutSeconds":900,
 "seed":{"entries":["alpha","beta"]}}}
JSON
```

Response `200` (values abbreviated):

```json
{
  "slotId": "slot-V1StGXR8-Z5jdHi6B-myT",
  "category": "demo",
  "resourceName": "demo-slot-V1StGXR8-Z5jdHi6B-myT",
  "endpoint": "demo://in-memory",
  "credentials": null,
  "status": "PROVISIONED",
  "expiresAt": "2027-01-01T12:15:00Z"
}
```

Exercise the lifecycle — snapshot, restore, delete, release:

```bash
# capture the current entries
curl -sS -u <user>:<password> -X POST \
  http://<your-host>:18080/api/slots/slot-V1StGXR8-Z5jdHi6B-myT/snapshot

# roll the entries back to the snapshot
curl -sS -u <user>:<password> -X POST \
  http://<your-host>:18080/api/snapshots/snap-k7Fj3KcYx0mQ9pL2wN8aB/restore

# delete the snapshot (snapshots outlive their source slot — explicit delete is the only way out)
curl -sS -u <user>:<password> -X DELETE \
  http://<your-host>:18080/api/snapshots/snap-k7Fj3KcYx0mQ9pL2wN8aB

# release the slot
curl -sS -u <user>:<password> -X DELETE \
  'http://<your-host>:18080/api/slots/slot-V1StGXR8-Z5jdHi6B-myT?forceDrop=true'
```

## Notes

- **Instanceless by default**: acquire works with zero registered instances —
  the driver is exempt from instance placement. Setting
  `kailash.plugin.demo.instance-mode=true` flips it to instance-pool-backed
  (placement and capacity checks apply; with the driver's `maxCapacity()=1`,
  one registered demo instance means exclusive-mode semantics). This switch
  exists so the engine's capacity control can be verified without any
  container.
- **Disabled by default**: the product ships demo disabled
  (`kailash.plugin.demo.enabled` defaults to `false`); the repository's
  reference Compose stack explicitly enables it. For your own deployment,
  enable it at deploy time (`kailash.plugin.demo.enabled=true`) or
  hot-switch it with `POST /api/categories/demo/enable` (ROOT — see
  [Auth & Ownership](../concepts/auth-ownership.md)); acquiring while
  disabled fails with `400 SLOT-1008` (`CATEGORY_DISABLED`).
- **Snapshots are in-memory too**: snapshot deep-copies the slot's entries
  into a driver-side in-memory map. Unlike the data
  plugins, whose payloads are file-backed, demo snapshots **do not survive a
  kailash restart** — restoring a ref the driver no longer holds fails with
  `400` (`snapshot does not exist`). See [Snapshots](../concepts/snapshots.md)
  for the general model.
- **Probes are constant**: health is always `UP` (there is nothing to
  fail), logs return an empty page, and stats report the current entry count.
- **Release clears the entries** — the in-memory shell is idempotent to
  clean, so TTL sweeping and `forceDrop` behave exactly like on a real
  category.
