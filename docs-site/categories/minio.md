---
tags: [category]
---

# MinIO

A `minio` slot is exactly one bucket on a shared MinIO instance, guarded by
credential-group isolation: acquire hands you the group's access/secret key
pair, whose canned policy explicitly enumerates the ARNs of every bucket in
the group — no wildcards, so the permission boundary is the group boundary.
This plugin is the reference implementation of the `requestedCredentials` /
`precreateResource` contract. This page is the reference for the category.

## Spec fields

Category-specific fields of `MinioSlotSpec`:

| Field | Type | Required | Default | Meaning |
| --- | --- | --- | --- | --- |
| `bucket` | string | yes | — | Bucket name suffix; the full bucket name is `kg-<grouphex>-<bucket>` (`<grouphex>` = the group's 8 random hexadecimal characters, derived by kailash). Validated at construction: lowercase letters/digits/hyphens only, 1–51 chars (the `kg-<8hex>-` prefix takes 12 of S3's 63-char limit), not starting or ending with a hyphen. |
| `seed` | object | no | `null` | Objects put into this slot's bucket at provision; see [Seed fields](#seed-fields). |

The base spec fields apply as well: `callerApp`, `callerRun` and
`timeoutSeconds` are required everywhere; the optional engine-wide fields
`requestedCredentials`, `precreateResource` and `version` behave as described
in [Specs & Credentials](../concepts/specs-credentials.md). MinIO notes on
those three:

- `requestedCredentials` — supported. Slots in one credential group share a
  single AK/SK pair (the group username you pass, or `ku-<8hex>` for a fresh
  group), one canned policy (`kp-<8hex>`) and one bucket prefix
  (`kg-<8hex>-`). The policy is rewritten on every acquire/release to
  enumerate the group's current buckets. **Multi-bucket topologies = several
  acquires with the same `requestedCredentials`.** A group username that
  already exists on the instance as a foreign account is rejected with `400`.
- `precreateResource` — with the default (`null`) the bucket is **not** created: acquire
  delivers credentials only, and your application creates the bucket itself.
  Explicit `true` creates the bucket at
  acquire; explicit `false` behaves like the default. A seed applied at
  provision re-creates a missing bucket idempotently first.
- `version` — the driver declares no version patterns, so `version` must be
  `null`; any value is a `400`.

## Seed fields

`MinioSeedSpec` — the `seed` object. All entries go into this slot's one
bucket, so entries carry no bucket field:

| Field | Type | Required | Default | Meaning |
| --- | --- | --- | --- | --- |
| `entries` | object[] | no | `[]` | Objects put into the bucket at provision, in order. |

Entry shape:

| Field | Type | Required | Default | Meaning |
| --- | --- | --- | --- | --- |
| `objectKey` | string | yes | — | The object key. Null or empty is rejected with `400`. |
| `content` | string (base64) | yes | — | The object bytes. In JSON this is a **base64 string** (the DTO field is a byte array); e.g. `aGVsbG8=` for `hello`. Null is rejected with `400`. |
| `contentType` | string | no | `null` | Object content type; `null` lets the client library default apply (`application/octet-stream`). |

Seeding runs **as the slot's group credentials** — the policy already allows
`s3:*` on the group's buckets, and admin credentials never touch your
objects. A failing entry aborts the provision and marks the slot `FAILED`;
clean up with `release`.

## Credentials and connecting

The acquire response carries:

- `resourceName` — the full bucket name, e.g. `kg-a1b2c3d4-main`.
- `connection` — the structured connection: `scheme: http` and `host`/`port`
  (the S3 API address). minio-py/minio-js take no full URL — read host and
  port from here and pass the bucket (`resourceName`) separately.
- `urls` — `http`: the instance base URL — the category's only key, and
  there is no `Auth` variant (S3 clients take the AK/SK as options):

  ```text
  http://<your-host>:49000
  ```
- `credentials` — `username` + `password` are the group's access key and
  secret key (`ku-<8hex>` for a standalone slot, or your group username).
  This is never the instance root account.
- `status`, `expiresAt` — the usual slot bookkeeping.

Talk to the instance with any S3 client, using the AK/SK pair. **Use path-style
addressing** (`forcePathStyle: true` — otherwise the bucket name is folded into
the hostname) — e.g. `mc`:

```bash
mc alias set slot http://<your-host>:49000 <accessKey> <secretKey>
mc ls slot/kg-a1b2c3d4-main
```

## Minimal example

Acquire with an inline seed — one call lands you at `PROVISIONED`:

```bash
curl -sS -u <user>:<password> -X POST http://<your-host>:48080/api/slots \
  -H 'Content-Type: application/json' \
  --data @- <<'JSON'
{"spec":{"category":"minio","bucket":"main","callerApp":"my-suite","callerRun":"run-001","timeoutSeconds":900,
 "precreateResource":true,
 "seed":{"entries":[{"objectKey":"seed/hello.txt","content":"aGVsbG8=","contentType":"text/plain"}]}}}
JSON
```

Response `200` (values abbreviated):

```json
{
  "slotId": "slot-V1StGXR8-Z5jdHi6B-myT",
  "category": "minio",
  "resourceName": "kg-a1b2c3d4-main",
  "connection": {
    "category": "minio", "scheme": "http",
    "host": "<your-host>", "port": 49000
  },
  "urls": { "http": "http://<your-host>:49000" },
  "credentials": { "username": "ku-a1b2c3d4", "password": "..." },
  "status": "PROVISIONED",
  "expiresAt": "2027-01-01T12:15:00Z"
}
```

Release when done:

```bash
curl -sS -u <user>:<password> -X DELETE \
  'http://<your-host>:48080/api/slots/slot-V1StGXR8-Z5jdHi6B-myT'
```

## Notes

- **Strictly one bucket per slot.** Need five buckets with one login? Acquire
  five slots with the same `requestedCredentials` — the shared policy's ARN
  list grows with each acquire and shrinks on each release.
- **Bucket never created? Snapshots still work**: with the default
  `precreateResource`, a slot whose bucket was never created snapshots as an
  **empty snapshot** (a valid reference, zero objects, no error).
- **Snapshots** capture every object's current version — bytes, content type,
  user metadata (`x-amz-meta-*`) and object tags — and restore re-creates a
  missing bucket, empties it, and re-puts the objects with metadata and tags
  intact. The snapshot surface is the objects only: non-current versions of a
  versioned bucket are not captured, and bucket configuration (versioning,
  lifecycle, quota) is not part of a snapshot — it belongs to the acquire/spec
  side. A snapshot also works as a **template**: acquiring with `snapshotId`
  stamps out a new bucket with the objects restored as they were (rollback and
  cross-bucket distribution share one implementation; the target bucket is
  fresh, so the clear-out step is a no-op there). The payload is capped at
  `kailash.plugin.minio.snapshot-max-bytes` (default 512 MB; metadata and tags
  count toward the cap) — exceeding it fails the snapshot outright rather than
  truncating. See [Snapshots](../concepts/snapshots.md).
- **Release** empties and deletes the bucket, then rewrites the group policy
  without it; the last slot of a group also deletes the group user and
  policy — nothing is left behind on the instance.
- **Capacity**: the per-instance bucket ceiling defaults to 100 (driver
  guardrail `kailash.plugin.minio.max-capacity`).
