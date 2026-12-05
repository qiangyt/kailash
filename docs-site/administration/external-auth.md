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
silently misbehaving. The shared reference stack stays on `local`; `external`
targets standalone or delivered deployments that run next to an IAM.

## What changes in external mode

- **Bearer JWT is the only channel.** Tokens are verified against the IAM's
  JWKS endpoint (the key set is cached for 15 minutes), and the `iss` claim
  must match the configured issuer exactly. The `aud` claim must contain the
  configured audience. Basic auth and the `?token=`
  query fallback answer `401`; the login endpoint answers `501 AUTH-1011`
  (see the next bullet).
- **User administration moves to the IAM.** The local user-management
  endpoints answer `501 AUTH-1011` (`MODE_EXTERNAL`) — including
  `POST /api/auth/login`, since logging in *is* local user administration;
  `GET /api/users` reads the IAM's user directory instead of the local
  table.
- **The web UI redirects.** The login form is replaced by a "Sign in with IAM"
  button that runs an OIDC redirect (see [Web UI](../guides/web-ui.md)).
- **ROOT is mapped, not seeded into use.** A token whose `roles` claim
  contains any configured root-role code is treated as ROOT.
- **AGENT mapping.** A token maps to AGENT when its roles contain a dedicated
  code from `kailash.auth.external.agent-roles` (default `KAILASH_AGENT`), or
  when its exact `sub` is listed in `kailash.auth.external.agent-users`. ROOT
  takes precedence. Do not put shared permissions such as `IAM_TEAM_VIEW` in
  `agent-roles`.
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
The relay uses a dedicated IAM user and a PKCE client whose `idp.audience`
equals `KAILASH_AUTH_EXTERNAL_AUDIENCE`. The bundled stack puts that user's
exact `sub` in `KAILASH_AUTH_EXTERNAL_AGENT_USERS`; it keeps `agent-roles` at
the dedicated default `KAILASH_AGENT` and does not put `IAM_TEAM_VIEW` there.
An unlisted user holding `IAM_TEAM_VIEW` therefore remains USER. The directory
machine token must not be reused as the relay credential; machine-client
tokens currently carry no roles and are not service-account identities.

The bundled external stack registers `kailash-web` from the seeded SPA
client's settings and enforces the seed `idp.audience` on every run, including
when reusing an existing IAM database row. Its access tokens therefore carry
that audience value, not the new `kailash-web` client id. Tokens with no
`aud`, or whose `aud` list does not contain the configured value, receive
`401 AUTH-1001`; a multi-value list containing the value is accepted.

## Optional keys

| Property | Env | Meaning |
| --- | --- | --- |
| `kailash.auth.external.root-roles` | `KAILASH_AUTH_EXTERNAL_ROOT_ROLES` | Comma-separated role codes that map to ROOT (default `KAILASH_ROOT`) — configurable so IAM-side role renames need no kailash code change |
| `kailash.auth.external.agent-roles` | `KAILASH_AUTH_EXTERNAL_AGENT_ROLES` | Comma-separated dedicated role codes that map to AGENT (default `KAILASH_AGENT`); never configure shared user permissions |
| `kailash.auth.external.agent-users` | `KAILASH_AUTH_EXTERNAL_AGENT_USERS` | Comma-separated exact token subjects (`sub`) allowed to map to AGENT; default empty. OR-ed with dedicated agent roles |
| `kailash.auth.external.web-authority` | `KAILASH_AUTH_EXTERNAL_WEB_AUTHORITY` | IAM base **from the user's browser point of view**, for web OIDC login; also added to the CSP `connect-src` allowlist. Must be a valid `http(s)` URL when set |

The two IAM addresses are easy to confuse: `iam-base-url` is where the
**kailash container** dials the directory API (e.g. an internal service name);
`web-authority` is where the **browser** reaches the IAM for discovery and
token fetches (e.g. a published port on the host). Both may point at the same
deployment — they answer different reachability questions, which is why they
are separate keys.

## Switching procedure

1. Set `KAILASH_AUTH_MODE=external` plus the six required keys (and
   `web-authority` if the web UI should offer IAM login) in the kailash
   service's compose environment.
2. Restart the stack (`down` / `up` — configuration changes need recreated
   containers).
3. Verify: the web UI shows the IAM sign-in button; an API call with an
   IAM-issued Bearer token succeeds; Basic auth answers `401` and
   `POST /api/auth/login` answers `501`.

Rolling back is the same in reverse: set the mode back to `local` and restart
— the local accounts were never deleted, they were just unreachable while
external mode was up.

## What's next

The role and ownership rules that apply identically in both modes are in
[Auth & Ownership](../concepts/auth-ownership.md); the rest of the operations
surface is the [Compose Stack Reference](compose-stack.md) page.
