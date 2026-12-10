# Auth & Ownership

This page explains how callers authenticate to kailash, what the three roles
can do, and how slot/snapshot ownership isolates one user from another. It is
for anyone connecting a test suite to a shared kailash, and for operators
choosing between the built-in account system and an external IAM.

## Two authentication modes

`kailash.auth.mode` selects the mode; switching modes is a config change plus
a restart.

**`local` (default)** — kailash manages its own accounts. There is one seeded
`root` user (its password comes from the `KAILASH_ROOT_PASSWORD` environment
variable; kailash refuses to start without it), and ROOT creates further USER
accounts for people and AGENT accounts for data-plane processes via the API.
Every `/api/*` request is authenticated; the login endpoint itself,
`/actuator/health`, and `/v3/api-docs` are anonymous. `/actuator/metrics` and
`/actuator/prometheus` require ROOT. Authentication uses two channels:

- **Basic** — `Authorization: Basic ...` on every request. Convenient for
  scripts and CI; it can be turned off with `kailash.auth.basic-enabled=false`
  for hardened deployments, since it sends a reversible credential each time.
- **Login for a Bearer token** — `POST /api/auth/login` with username and
  password returns a token good for `kailash.auth.token-ttl` (default **12h**);
  send it as `Authorization: Bearer ...`. Only the token's SHA-256 is stored;
  `POST /api/auth/logout` revokes it early, and expired tokens are purged by a
  periodic sweep.

Both channels are enumeration-safe: a wrong password and a nonexistent user
return the identical `401 AUTH-1002` and take the same time; an expired,
revoked, or unknown Bearer token all return the identical
`401 AUTH-1003`.

There is also a narrow query fallback: `?token=<bearer>` is accepted **only on
the CDP (Chrome DevTools Protocol) paths** — the WebSocket upgrade `/api/slots/{slotId}/cdp` and the
`/cdp/json/version|list` discovery endpoints — because stock CDP clients
cannot attach headers to a WebSocket upgrade.
Every other REST endpoint requires the `Authorization` header and answers 401
without it, so the token never has to appear in a URL on the ordinary API
surface.

**`external`** — kailash trusts an external IAM provider (any OIDC /
JWKS-compatible identity provider) instead. Bearer
JWTs verified against the provider's JWKS endpoint are the **only** channel: Basic
and the login endpoint are off, and the local user-management write endpoints
answer `501 AUTH-1011` — user administration lives in the IAM, whose user
directory backs `GET /api/users` and `GET /api/users/me` instead. A token whose
roles include any configured
root-role code (`kailash.auth.external.root-roles`) is treated as ROOT, and
the same mapping decides the role shown for each user in that directory
listing. Token roles are the IAM's permission codes, so `root-roles` has to
name a real one — the `KAILASH_ROOT` default is only a placeholder (see
[External Auth (IAM)](../administration/external-auth.md)). The mode requires
its issuer/JWKS/directory settings to be present; kailash refuses to start on
a half-configured external mode rather than accepting unverifiable tokens.

## Observability endpoints

`/actuator/health` and `/v3/api-docs` stay anonymous so liveness probes and
OpenAPI client generation keep working without credentials.
`/actuator/metrics` and `/actuator/prometheus` are ROOT-only: a request without
credentials receives 401, while an authenticated USER or AGENT receives 403.
Prometheus collectors must send a ROOT Bearer token in the
`Authorization: Bearer ...` header; do not configure them with an ordinary
USER or AGENT token.

## Browser security headers

Every response carries `Referrer-Policy: no-referrer`,
`Permissions-Policy: camera=(), microphone=(), geolocation=()`, and
`Strict-Transport-Security: max-age=31536000`. HSTS only takes effect when
clients reach kailash over HTTPS; deployments must terminate TLS in front of
the service and continue to enforce HTTPS there.

The Content Security Policy includes `object-src 'none'; base-uri 'self';
frame-ancestors 'none'`. External authentication mode additionally allows the
configured IAM web origin in `connect-src`, without widening the script policy.
The SPA loads only external scripts and does not require `unsafe-eval`; the
brand SVG is loaded as an image rather than inserted as document HTML.

The management UI still stores its Bearer token in `localStorage`, so these
headers and text-rendering safeguards do not eliminate XSS risk. Any script
that executes in the management origin can read that token. Hostile slot names,
error messages, and URL values are covered by frontend regression tests, and
the dependency audit fails on known vulnerabilities. The Maven test phase and the
daily UT web task run both full and production dependency audits before lint and
unit tests, so an audit failure fails the build. Neither control makes
`localStorage` safe against arbitrary script execution.

`/api/*` and `/actuator/*` responses also carry `Cache-Control: no-store`.
Static SPA resources do not receive this header, so their normal caching
behavior is preserved.

## ROOT, USER and AGENT

There are three roles. AGENT is a machine account for a data-plane process —
the standalone CDP relay or a `kailash-agent` (one account per agent
process, never shared: the instance ownership, operation claim isolation and
heartbeat attribution all key on the username). Agents run wherever the
resources live — the same host as the engine (embedded), the LAN, or your own
machines in a BYOC (bring-your-own-compute) deployment; AGENT is not a third
kind of human slot user.

| API area | USER | AGENT | ROOT |
| --- | --- | --- | --- |
| Slot day-to-day: acquire, provision, release, snapshot, restore — **own** slots/snapshots only | yes | — | yes |
| Category discovery and read-only instance lists | yes | yes | yes |
| Other read-only views: slot lists (own), `/api/users/me` | yes | — | yes |
| Dataplane `authorize` | yes, subject to slot ownership | yes, subject to the same checks | yes |
| Dataplane `alive` | — | yes | yes |
| Agent WS channel (`agent-ws` handshake / notify / reverse RPC) | — | yes | yes |
| Login/logout and token self-management | yes | yes | yes |
| Actuator `/actuator/metrics` and `/actuator/prometheus` | — | — | yes |
| User management: create / list / delete users, reset passwords | — | — | yes |
| Category enable/disable (`POST /api/categories/{cat}/enable\|disable`) | — | — | yes |

In `local` mode the full reference stack's `kailash-init-accounts` creates the AGENT
accounts with `POST /api/users` using `role=AGENT` — one for the standalone
CDP relay, one for the stack's data-plane agent. Each uses its account's
username/password at `POST /api/auth/login`, caches the Bearer token, and logs
in again once after a 401 before retrying the original request. A fail-closed
allowlist rejects every other `/api/*` path for AGENT; it cannot acquire slots,
manage users, or administer instances.

In `external` mode, an IAM token maps to an AGENT service account when its
roles contain a dedicated permission code from
`kailash.auth.external.agent-roles` (default `KAILASH_AGENT` — a placeholder
unless the IAM issues that exact code), or when its exact `sub` is listed in
`kailash.auth.external.agent-users`. ROOT takes precedence. Shared permissions
such as `IAM_TEAM_VIEW` must not be configured in `agent-roles`. The data-plane
process still forwards each end user's credentials separately for `authorize`.

## Tenants

Every user account belongs to a **tenant** — the boundary placement uses to
pick instances (a USER's slots only land on own-tenant instances). A tenant is
an allocation boundary, not a permission escalation: slot ownership stays
per-user even inside one tenant. ROOT accounts are platform-level (no tenant)
and see everything. Where your tenant id comes from — callers can never
declare it in a request body — depends on the auth mode:

1. **Local mode** — the `tenantId` stored on your account row, set by ROOT at
   account creation; ROOT-created accounts without a tenant live in the
   built-in `default` tenant.
2. **External mode** — a JWT claim from your IAM, configured via
   `kailash.auth.external.tenant-claim` (default `kailash_tenant`). The claim
   must be an organization attribute managed by the IAM (like the root/agent
   role codes) — users must not be able to self-set it in their profile; that
   is a deployment prerequisite kailash cannot verify. The mapping is
   **fail-closed**: a token carrying a claim value that is not a registered
   tenant is rejected with 403 rather than silently folded into `default`;
   only machine tokens with no claim at all fall back to `default`.
3. **AGENT accounts** — the tenant on the service account, fixed at creation.
   A BYOC agent's registration cannot self-declare tenant or pool; both are
   account attributes.

## The clientId placement hint { #the-clientid-placement-hint }

The optional `clientId` on an acquire request (≤ 128 printable ASCII
characters) is
a **placement preference**, keyed as (tenant, clientId, category): repeated
acquires with the same id try to return to the same instance (useful when
several runners share one service account — give each runner its own
`clientId`). It is **not a security boundary**: it feeds no permission check,
and forging someone else's `clientId` can at most take over their affinity
preference *within the same tenant*. Affinity records are best-effort — they
expire after 24h without use and are rewritten when the target instance is
unavailable.

## Ownership isolation

Every slot records its owner (the acquiring user's id), and every snapshot
records the owner of the slot it was taken from. Operating on someone else's
slot — read or write — is `403 AUTH-1004`; a nonexistent slot returns `404`
before the ownership check. Snapshots use a different rule: another user's
snapshot and a nonexistent snapshot both return the same `404`, so snapshot
existence is never leaked. ROOT is the universal override, and rows with no
owner are ROOT-only.

The internal system paths play by the same rules: the timeout sweeper
reclaims expired slots under the system identity, which acts as ROOT — see
[Slots & Lifecycle](slots-lifecycle.md).

## IDs are unguessable

`slotId` and `snapshotId` are server-generated nanoIDs — a `slot-` / `snap-`
prefix plus 21 URL-safe characters, about 126 bits of entropy, comparable to a
UUID v4 but shorter. Clients never choose ids, and guessing another user's id
is not a realistic attack. Slot ownership checks return `403` for another
user's existing slot, while snapshot reads hide both foreign and unknown ids
behind the same `404`.

## What's next

The quota rules that apply per owner are in [Snapshots](snapshots.md); the
credential groups that let your own slots share one login are in
[Specs & Credentials](specs-credentials.md).
