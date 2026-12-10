---
tags: [administration]
---

# External Auth (IAM)

This page describes switching kailash from its built-in account system
(`local`, the default) to an external IAM (`external`): the configuration
keys, what behavior changes, and the switching procedure. The concept-level
model — roles, ownership, token hygiene — is in
[Auth & Ownership](../concepts/auth-ownership.md).

## Two modes, one switch

`kailash.auth.mode` (env `KAILASH_AUTH_MODE`) selects the mode:

- **`local` (default)** — kailash manages its own accounts; nothing on this
  page changes anything there.
- **`external`** — kailash trusts an external IAM provider (any OIDC /
  JWKS-compatible identity provider): Bearer JWTs
  verified against the provider's JWKS endpoint are the only way in.

Switching modes is a **configuration change plus a restart** — there is no hot
switch. A misspelled value (`externl`) is rejected at startup rather than
silently misbehaving. The shared full reference stack stays on `local`; `external`
targets standalone or delivered deployments that run next to an IAM.

## What changes in external mode

- **Bearer JWT is the only channel.** Tokens are verified against the IAM's
  JWKS endpoint (the key set is cached for 15 minutes), and the `iss` claim
  must match the configured issuer exactly. The `aud` claim must contain the
  configured audience. Basic auth and the `?token=`
  query fallback answer `401`; the login endpoint answers `501 AUTH-1011`
  (see the next bullet).
- **User administration moves to the IAM.** Local user-management write
  endpoints answer `501 AUTH-1011` (`MODE_EXTERNAL`) — including
  `POST /api/auth/login`, since logging in *is* local user administration.
  `GET /api/users` and `GET /api/users/me` read the IAM's user directory
  instead of the local table; `/me` returns the caller's server-calculated
  role, and the listed roles use the same mapping as tokens. AGENT accounts
  cannot use the management UI and receive `403` from `/me`.
- **The web UI redirects.** The login form is replaced by a "Sign in with IAM"
  button that runs an OIDC redirect (see [Web UI](../guides/web-ui.md)).
- **ROOT is mapped, not seeded into use.** A token whose `roles` claim
  contains any configured root-role code is treated as ROOT. Those roles are
  the IAM's permission codes, so the mapping has to name real ones — see
  [Mapping codes must be real permission codes](#mapping-codes-must-be-real-permission-codes).
- **AGENT mapping.** A token maps to AGENT when its roles contain a dedicated
  permission code from `kailash.auth.external.agent-roles` (default
  `KAILASH_AGENT` — also a placeholder, see below), or when its exact `sub`
  is listed in `kailash.auth.external.agent-users`. ROOT takes precedence.
  Do not put shared permissions such as `IAM_TEAM_VIEW` in `agent-roles`.
- **`KAILASH_ROOT_PASSWORD` is still required** at startup even though the
  local credential path is closed — the root row keeps being seeded.

## Required keys: six, all or nothing

External mode refuses to start half-configured — if any of these six is
missing or blank, startup fails fast instead of accepting unverifiable tokens:

| Property | Env | Meaning |
| --- | --- | --- |
| `kailash.auth.external.issuer` | `KAILASH_AUTH_EXTERNAL_ISSUER` | Expected token issuer — strict string match against the `iss` claim |
| `kailash.auth.external.audience` | `KAILASH_AUTH_EXTERNAL_AUDIENCE` | Expected service audience — the token's `aud` list must contain this exact value |
| `kailash.auth.external.jwks-url` | `KAILASH_AUTH_EXTERNAL_JWKS_URL` | JWKS endpoint the verification keys are pulled from |
| `kailash.auth.external.iam-base-url` | `KAILASH_AUTH_EXTERNAL_IAM_BASE_URL` | IAM API base for the user directory — **from kailash's (container) point of view** |
| `kailash.auth.external.iam-token` | `KAILASH_AUTH_EXTERNAL_IAM_TOKEN` | Service credential: the Bearer token kailash uses to call the directory |
| `kailash.auth.external.iam-tenant-code` | `KAILASH_AUTH_EXTERNAL_IAM_TENANT_CODE` | Which IAM tenant's user directory to read |

In `local` mode none of these are validated or consumed — they are simply
ignored.

## Matching the IAM audience

The IAM provider writes the access token's `aud` from the OAuth2 client's
`idp.audience` setting. If that setting is absent, the OAuth2 client id is
used. First-party clients seed `idp.audience` to their own client id. Set
`KAILASH_AUTH_EXTERNAL_AUDIENCE` to that value — not automatically to the
client id. The `iam-token` directory credential is unrelated: it is used
only for directory requests and does not determine the expected audience.
The relay uses a dedicated IAM user whose token maps to AGENT: its exact
`sub` is listed in `KAILASH_AUTH_EXTERNAL_AGENT_USERS`, or its roles contain
a code from `agent-roles`. Do not give the relay an administrator token (it
passes the same gate with full privileges) or a machine-client token (it
carries no roles and maps to USER unless its subject is listed). A user who
only holds a shared permission such as `IAM_TEAM_VIEW` stays USER. The
directory machine token must not be reused as the relay credential: the two
are issued for different audiences.

The bundled external stack registers `kailash-web` from the seeded SPA
client's settings and enforces the seed `idp.audience` on every run, including
when reusing an existing IAM database row. Its access tokens therefore carry
that audience value, not the new `kailash-web` client id. Tokens with no
`aud`, or whose `aud` list does not contain the configured value, receive
`401 AUTH-1001`; a multi-value list containing the value is accepted.

## Optional keys

The first three rows are the mapping keys. kailash treats `root-roles` as
optional because it has a default, but a deployment whose IAM does not issue
`KAILASH_ROOT` must set it (see the next section); the compose file in this
repository makes it required.

| Property | Env | Meaning |
| --- | --- | --- |
| `kailash.auth.external.root-roles` | `KAILASH_AUTH_EXTERNAL_ROOT_ROLES` | Comma-separated permission codes that map to ROOT (default `KAILASH_ROOT` — a placeholder; set a code your IAM really issues, see below) |
| `kailash.auth.external.agent-roles` | `KAILASH_AUTH_EXTERNAL_AGENT_ROLES` | Comma-separated permission codes that map to AGENT (default `KAILASH_AGENT` — also a placeholder). Grant the code only to agent accounts; never shared user permissions |
| `kailash.auth.external.agent-users` | `KAILASH_AUTH_EXTERNAL_AGENT_USERS` | Comma-separated exact token subjects (`sub`) allowed to map to AGENT; default empty. OR-ed with the agent permission codes |
| `kailash.auth.external.web-authority` | `KAILASH_AUTH_EXTERNAL_WEB_AUTHORITY` | IAM base **from the user's browser point of view**, for web OIDC login; also added to the CSP `connect-src` allowlist. Must be a valid `http(s)` URL when set |

The two IAM addresses are easy to confuse: `iam-base-url` is where the
**kailash container** dials the directory API (e.g. an internal service name);
`web-authority` is where the **browser** reaches the IAM for discovery and
token fetches (e.g. a published port on the host). Both may point at the same
deployment — they answer different reachability questions, which is why they
are separate keys.

### Mapping codes must be real permission codes

An IAM-issued token carries the user's role or permission codes in its
`roles` claim, and `GET /api/users` reads the same codes from the IAM's user
directory to decide each listed user's role. Token side and directory side
therefore share one mapping, and one user gets the same role both ways —
with one delay: the directory snapshot is cached for up to 5 minutes and an
already-issued token keeps its roles until it expires, so a permission change
reaches the token side first and the listing a few minutes later.

kailash does not know which codes your IAM issues. The two defaults,
`KAILASH_ROOT` and `KAILASH_AGENT`, are placeholders: unless the IAM puts
those exact strings into a token, nobody maps to ROOT through `root-roles`
and the `agent-roles` channel never hits — on the token side and in the
listing alike. The IAM used by this repository's e2e stack issues codes such
as `IAM_USER_MANAGE` and has neither placeholder. Set `root-roles` to a code
your kailash administrators hold (the e2e stack uses `IAM_USER_MANAGE`). For
AGENT, either list the agent accounts in `agent-users`, or set `agent-roles`
to a code granted only to them.

The directory side also needs an IAM whose user directory returns roles. The
IAM image pinned by the e2e test stack's `e2e/stack/iam-compose.yml` does; with an older one the
listing shows nobody as ROOT or AGENT except through `agent-users`.

## Switching procedure

1. Set `KAILASH_AUTH_MODE=external` plus the six required keys, a real
   `root-roles` code (and `web-authority` if the web UI should offer IAM
   login) in the kailash service's compose environment.
2. Restart the stack (`down` / `up` — configuration changes need recreated
   containers).
3. Verify: the web UI shows the IAM sign-in button; an API call with an
   IAM-issued Bearer token succeeds; `GET /api/users` lists administrators as
   `ROOT`; Basic auth answers `401` and `POST /api/auth/login` answers `501`.

Rolling back is the same in reverse: set the mode back to `local` and restart
— the local accounts were never deleted, they were just unreachable while
external mode was up.

## What's next

The role and ownership rules that apply identically in both modes are in
[Auth & Ownership](../concepts/auth-ownership.md); the rest of the operations
surface is the [Compose Stack Reference](compose-stack.md) page.
