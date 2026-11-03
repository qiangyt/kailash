# Security Policy

Kailash is a test-resource control plane: it hands out short-lived, isolated slots
(databases, search indices, queues, browsers) to test runners. It is designed to run on
a developer machine or an intranet test environment and serves test resources only —
it does not host production data.

## Supported versions

| Version | Supported |
|---|---|
| 0.5.x | yes (first public release line) |
| < 0.5.0 | no (internal pre-release iterations) |

## Reporting a vulnerability

Please do **not** report security vulnerabilities through public GitHub issues.

- Preferred: open a private vulnerability report via
  [GitHub Security Advisories](https://github.com/qiangyt/kailash/security/advisories).
- Alternatively, email **qiangyt@wxcount.com** (please use a descriptive subject such as
  "Kailash security report").

Include as much of the following as you can: affected version/commit, reproduction
steps or PoC, impact assessment, and any suggested fix. You will get an initial
response within a few days; we will keep you informed as the fix progresses and credit
you in the release notes unless you prefer to stay anonymous.

## Authentication model (what is enforced)

- Every `/api/*` endpoint requires authentication: HTTP Basic, or a Bearer token
  obtained via `POST /api/auth/login` (opaque random token, default TTL 12 hours,
  revocable via logout; password change revokes all sessions). `/actuator/*` health
  endpoints are anonymous.
- Passwords are stored with BCrypt and validated against a minimum-length policy plus a
  common-password blacklist. Tokens and passwords never appear in logs.
- Login failures are rate-limited (temporary lockout) and audited.
- Slots and snapshots are ownership-isolated: regular users only see their own slots;
  user administration, category enable/disable, and instance registration are
  ROOT-only.
- The chrome relay validates slot ownership and target binding on every WebSocket
  handshake; a hardening set of response headers (including
  `Content-Security-Policy: default-src 'self'` with a narrow style exception) is sent
  on all responses.

## Known trade-offs in the current release

These are deliberate, documented convenience trade-offs for the current
test-infrastructure threat model. We are explicit about them so deployers can decide
whether the product fits their environment.

1. **`?token=` query parameter on the CDP WebSocket endpoint.** Stock Chrome DevTools
   clients cannot send custom headers on the WebSocket upgrade, so the relay also
   accepts the Bearer token as a `token` query parameter (an explicit header always
   wins). This is the same convention used by comparable products. Consequence: the
   token can surface in access logs or browser history of anything that terminates the
   connection. Mitigations: the management UI never places the token in the address
   bar, tokens expire (12 h) and are revocable, and the deployment story assumes a
   trusted intranet.
2. **The management UI stores the Bearer token in `localStorage`.** This keeps the SPA
   simple (no server-side session affinity), but means a successful XSS could exfiltrate
   the token. Mitigations: the UI renders no user-supplied content beyond slot names,
   the dependency surface is small, and the build enforces a `default-src 'self'`
   script policy with no `unsafe-eval`. A move to HttpOnly cookies is on the roadmap
   if Kailash grows a more public deployment story.
3. **HTTP only — no built-in TLS.** Traffic between runners and Kailash (including
   Basic credentials) is plaintext unless you terminate TLS in front of the service.
   Put a reverse proxy in front of it when that matters for your network.
4. **Basic authentication is enabled by default** for compatibility with common test
   tooling. Deployments that only need Bearer tokens can set
   `KAILASH_AUTH_BASIC_ENABLED=false`; the login/Bearer channel is always available.
5. **Weak bootstrap secrets are the operator's responsibility.** There is no default
   root password (`KAILASH_ROOT_PASSWORD` is mandatory and the server refuses to start
   without it), but nothing stops an operator from choosing a weak one. The bundled
   e2e compose stack keeps the git-tracked `e2e/stack/.env` to image tags, ports, and
   non-secret identifiers; all real credentials live in the gitignored
   `e2e/stack/.env.local` (expected keys are listed in `e2e/stack/.env.example`) — generate
   your own strong values there before any shared deployment. Note that the git
   history predates this split and contains earlier, now-rotated credential values;
   history rewriting is being evaluated ahead of the public release.

## Deployment guidance

- Run Kailash on a trusted network. Do not expose it unfiltered to the public internet.
- Give it its own credentials on the infrastructure instances you register; slot
  credentials are derived with the minimum grants the driver supports.
- Aggregate and retain the audit log (`/api/audit/events`) if you need an
  accountability trail across teams.

## Security update policy

Security fixes are released as patch versions and announced in the release notes of
this repository.
