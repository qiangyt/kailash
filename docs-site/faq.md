---
tags: [faq]
---

# FAQ

Symptom-first answers to the errors and surprises that come up in day-to-day
kailash use. Each entry is **what you see → why it happens → what to do**, with
a command you can copy. The concepts behind the answers live in
[Concepts](concepts/slots-lifecycle.md) and
[Administration](administration/compose-stack.md); the endpoint reference is
[API Reference](api-reference.md).

All examples assume the API at `http://<your-host>:18080` and Basic
authentication — swap in your instance's host/port and your credentials.

## Acquire fails with 400: validation failed

**You see:** `POST /api/slots` answers `400` with message key
`wxcount.validation.failed`, or `400` with `KAILASH-4001`
(`kailash.invalid_argument`).

**Why:** the spec failed bean validation or a bound check. The two field
rules people trip over most:

- `timeoutSeconds` is **required** on every category. Missing → `400 wxcount.validation.failed`. `0`, negative, or above the server cap (`kailash.slot.max-timeout`, default **1h**) → `400 kailash.invalid_argument`. There is no "never expires" value.
- `callerApp` and `callerRun` are required (max 64 chars each) — they are the audit attribution dimensions.

**What to do:** re-check the spec against the category's field list
([Categories](categories/postgresql.md) has one page per category, and every
field's constraints). The error message names the rejected field.

```bash
curl -sS -u <user>:<password> -X POST http://<your-host>:18080/api/slots \
  -H 'Content-Type: application/json' \
  -d '{"spec":{"category":"redis","callerApp":"my-app","callerRun":"run-1","timeoutSeconds":600}}'
```

## Acquire (or release/provision/snapshot) fails with 409 SLOT_TRANSITIONAL

**You see:** `409` with code `SLOT-1017` (`kailash.slot.transitional`) on an
operation against a slot you just touched.

**Why:** the slot is in a transitional state (`ALLOCATING`, `PROVISIONING`,
`RELEASING`, `SNAPSHOTTING` or `RESTORING`) — another operation's driver I/O
(resource creation, seed loading, teardown) is in flight. The API refuses to
interleave. The deliberately similar `409 SLOT-1002` is the opposite case: a
state conflict that will **not** go away on its own.

**What to do:** retry the same request after a short wait — the semantics of
`SLOT-1017` are *retry later* and it heals by itself when the in-flight
operation finishes. If you hit it in tests, back off and retry instead of
failing the test. Details: [Slots & Lifecycle](concepts/slots-lifecycle.md#why-you-sometimes-get-409-slot_transitional).

**release** already retries internally before giving up: a
force-drop release waits out a transitional window (up to
`kailash.slot.claim-retry-attempts` × `claim-retry-backoff`, 3 × 5s by
default) for the rival operation to commit, and only answers `409` when the
slot is still transitional after that. If you see `409` on release, the
window is genuinely stuck — check `GET /api/slots/{id}` and the server logs.

## Acquire fails with 400 SLOT-1008 CATEGORY_DISABLED

**You see:** `400` with code `SLOT-1008` (`kailash.slot.category_disabled`),
possibly for a category that `GET /api/categories` clearly lists.

**Why:** the category exists but is disabled. Every category ships disabled by
default; the common stack configuration enables most of them, but some (for
example `demo`, `mysql`, `chrome`) stay disabled unless switched on. Disabled
categories remain visible and their instances keep registering — only acquire
is gated.

**What to do:** enable it (requires ROOT), then acquire again:

```bash
curl -sS -u <user>:<password> -X POST \
  http://<your-host>:18080/api/categories/mysql/enable
```

Enablement semantics and the stack's out-of-the-box defaults:
[Instances & Enablement](administration/instances-and-enablement.md#category-enablement-the-hot-switch).

## Acquire fails with 503: instance DOWN or out of capacity

**You see:** `503` with code `SLOT-1010` (`no_available_instance`) or
`SLOT-1015` (`no_capacity`).

**Why:** placement found no candidate. `SLOT-1010` means no healthy registered
instance for the category (and version, when you requested one); `SLOT-1015`
means healthy instances exist but all are full. A common cause is an instance
marked **DOWN**: a background probe runs every `kailash.pool.probe-interval`
(default **10s**) and drops an instance from placement only after
`kailash.pool.probe-failure-threshold` **consecutive** failures (default 3) — a
single blip does not. A restarted or moved resource is DOWN once the probe has
failed that many times in a row (≈ 30s by default), and recovery back into the
pool is automatic (it flips back on the first successful probe).

**What to do:** look at the instances and their health:

```bash
curl -sS -u <user>:<password> http://<your-host>:18080/api/categories/redis/instances
```

- Instance `healthy: false` → check that the resource is actually reachable at
  its registered endpoint; it flips back to healthy on its own once the probe
  succeeds. If its address or credentials changed permanently, re-register it
  (PUT is an upsert).
- Healthy but at capacity → free slots (see [the next-but-one entry](#slots-left-over-after-a-crashed-or-killed-test-run))
  or register more instances.

Placement and health probing in depth:
[Instances & Placement](concepts/instances-placement.md#health-probing).

## Slots left over after a crashed or killed test run

**You see:** `GET /api/slots` shows slots from an old run that will never be
released by anyone — leaked until their TTL expires.

**Why:** the test process died before it could release. Slots survive process
death (that is the point of the TTL backstop), so the leftovers sit there with
their credentials until the sweeper reclaims them.

**What to do:** list by your run's attribution tags, then release each. Never
touch slots owned by a run that is still going — ownership isolation gives you
403 on other users' slots for a reason.

```bash
curl -sS -u <user>:<password> \
  'http://<your-host>:18080/api/slots?callerApp=my-app&callerRun=run-42&size=100'

curl -sS -u <user>:<password> -X DELETE \
  'http://<your-host>:18080/api/slots/slot-V1StGXR8-Z5jdHi6B-myT?forceDrop=true'
```

`forceDrop=true` deprovisions the underlying resource too, so nothing is left
behind on the infrastructure side. To reconstruct what a slot went through,
read its audit trail: `GET /api/slots/{slotId}/history`.

## Connection refused

**You see:** curl or a client fails immediately with `Connection refused`
(nothing answers on the port).

**Why:** the kailash stack is not running, or you are pointing at the wrong
host/port. This is a network-level refusal — the request never reached the API.

**What to do:**

1. Probe the anonymous health endpoint:

   ```bash
   curl -sS http://<your-host>:18080/actuator/health
   ```

   If this answers `{"status":"UP",...}`, the API is up and your client is
   configured wrong. If this also refuses, the stack is down.

2. Check your consumer configuration — `KAILASH_HOST` and `KAILASH_API_PORT`
   in your repo's `.env` / `.env.local` — against the values the operator of
   your instance published. The default port layout is in
   [Deploy Your Own](getting-started/deploy-your-own.md#ports).
3. Stack is down → whoever operates it must start it (compose up; see
   [Deploy Your Own](getting-started/deploy-your-own.md)). Nothing on the
   client side fixes a down server.

## Your slot vanished mid-test (TTL and the sweeper)

**You see:** a slot that worked minutes ago is gone: release answers `404`,
its resource no longer exists, or (on the Chrome relay) the handshake answers
`410 SLOT-1016`.

**Why:** every slot has a hard deadline — acquire-acceptance time plus its
`timeoutSeconds`. A background sweeper scans every
`kailash.slot.scan-interval` (default **60s**) and reclaims expired slots with
a full release (credentials revoked, resource deprovisioned, row removed).
From the server's point of view nothing went wrong: the slot outlived its TTL.

**What to do:** size `timeoutSeconds` to what the acquire actually needs —
not a uniform huge value, and not the 1h cap by default. Treat TTL as the
backstop it is: release proactively when your test is done, and re-acquire
with a fresh slot if a long-running scenario outgrows its deadline. If slots
keep dying early in your suite, look for acquires with copy-pasted TTLs that
do not match the phase they are used in.

The full TTL and sweeper model: [Slots & Lifecycle](concepts/slots-lifecycle.md#ttl-every-slot-has-a-deadline).

## Still stuck?

- [API Reference](api-reference.md) — every endpoint, permission and error code.
- [Guides](guides/pytest-fixtures.md) — task-specific walkthroughs (pytest, JUnit, credential groups, snapshots, Chrome tunnel, Web UI).
- [Deploy Your Own](getting-started/deploy-your-own.md) — run and operate a stack.
