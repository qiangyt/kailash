---
tags: [guide]
---

# Credential Groups

This page shows when and how to put several slots into one **credential
group** — slots that share a single account on the infrastructure — by passing
`requestedCredentials` in the acquire spec. The underlying model (per-category,
per-instance, per-tenant keyspace; join/confirm/leave counting) is explained in
[Specs & Credentials](../concepts/specs-credentials.md); this page is the
hands-on recipe.

## When you need a group

The default gives every slot its own fresh account — perfect isolation, but
awkward when the application under test holds **one** login and uses it for
several resources. The classic case: an integration test boots an app that
talks to PostgreSQL and MinIO with a single configured username/password pair.
Without a group you would have to teach the app two credential sets; with a
group you acquire both slots into the same one and configure the app once.

## How to write it

Add `requestedCredentials` with `username` + `password` to each spec that
should share the login:

```bash
curl -sS -u <user>:<password> -X POST http://<your-host>:48080/api/slots \
  -H 'Content-Type: application/json' \
  --data @- <<'JSON'
{"spec":{"category":"postgresql","schemaSuffix":"app",
          "callerApp":"my-suite","callerRun":"run-001","timeoutSeconds":900,
          "requestedCredentials":{"username":"it-suite","password":"<group-password>"}}}
JSON

curl -sS -u <user>:<password> -X POST http://<your-host>:48080/api/slots \
  -H 'Content-Type: application/json' \
  --data @- <<'JSON'
{"spec":{"category":"minio","bucket":"uploads",
          "callerApp":"my-suite","callerRun":"run-001","timeoutSeconds":900,
          "requestedCredentials":{"username":"it-suite","password":"<group-password>"}}}
JSON
```

Both responses come back with `credentials.username == "it-suite"` and the
group password — one login, two resources. Point the app at each slot's
`urls` with that single pair — the PostgreSQL slot's URLs pin
`search_path` to their schema, and the MinIO slot is scoped to its own bucket,
so the shared login still keeps each connection in its own slot's data.

## Rules that matter

- **First writer sets the password.** The first acquire with a username
  creates the group with the password you passed; any later acquire with the
  same username must repeat the **same** password, or it is rejected with
  `400`. A group never has two passwords.
- **Groups are keyed per category, per instance, and per tenant.** `it-suite`
  on PostgreSQL and `it-suite` on MinIO are two groups that happen to share a
  username and password — which is exactly the "one login" effect you want.
  The same username on two instances or across different tenants (platform/ROOT
  uses its own namespace) are isolated groups: a tenant cannot join another
  tenant's group or probe its password.
- **On a shared physical instance, the underlying account name is unique.** The
  group ledger is tenant-isolated, but the account created on the instance is
  not — it is unique per physical instance. If a username is already held by
  another tenant (or by infrastructure) on the same shared instance (for
  example a provider-pool instance serving several tenants), an acquire with
  that username is rejected with `400 ... already exists on the instance`
  instead of overwriting the existing account. That message says only that the
  name is taken on that instance — it never reveals or depends on the other
  group's password, and each tenant on its own instance can use the same
  username freely.
- **Weak passwords and brute-force attempts are rejected.** Creating a new
  group rejects passwords on the built-in top-100 weak-password blacklist with
  `400`. Five password mismatches for the same `(tenant, category, instance,
  username)` within five minutes lock further join attempts for five minutes
  using the same `400` response.
- **Reserved names and internal prefixes are blocked.** `requestedCredentials.username`
  rejects reserved infrastructure account names (`root`, `admin`, `elastic`,
  `postgres`, `kailash`, `default`, etc., case-insensitive) and
  internal derived prefixes (`ku_`, `kr_`, `kg-`, `ku-`, `kp-`, `kg_`) with `400`.
- **A group pins its slots to one instance.** The shared account physically
  exists on one instance, so every slot of the group lands there; group
  capacity is that one instance's capacity. See
  [Instances & Placement](../concepts/instances-placement.md).
- **Not every category supports groups.** `postgresql`, `elasticsearch`,
  `minio`, `mysql` and `rabbitmq` do; `redis`, `hatchet`, `chrome` and `demo`
  answer any non-null `requestedCredentials` with a fail-fast `400` — never a
  silent ignore.
- **The group's lifetime is exactly the slots' lifetime.** The engine keeps a
  per-group counter — join at acquire, confirmed only after the driver has
  actually created the account, decremented at release — and when the last
  slot leaves, the account/role is dropped. No orphaned accounts, no premature
  deletion while a sibling slot still uses them.

## Cleaning up

Release each slot as usual (`DELETE /api/slots/{slotId}`, or
your client fixture's teardown) — group teardown is automatic once the count
returns to zero. There is nothing group-specific to delete.

## What's next

Resetting shared state between tests of a suite is covered in
[Seeds & Snapshots](seeds-and-snapshots.md); per-category privilege flags that
interact with groups (e.g. PostgreSQL's `createSchemaPrivilege`) are on the
[Categories](../categories/postgresql.md) pages.
