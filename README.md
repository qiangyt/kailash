> [!WARNING]
> **Not ready for public release.** This repository is currently public only to facilitate ongoing engineering work (CI, publishing infrastructure). The project has not been officially released — everything here is subject to change and should not be treated as a published version.

English | [简体中文](README.zh.md)

# kailash

Kailash is a standalone repo built around a **plugin architecture**: adding a new resource category
= adding one `plugins/kailash-plugin-*` aggregate module with **zero core diff**.

A 51-module Maven reactor (11 top-level module entries — 9 core modules + the `clients` aggregate
entry (the six-language clients live under it) + the `plugins` aggregate entry (the
`kailash-redis-common` shared library and the eleven plugin aggregates live under it, each plugin
with sdk+driver submodules); groupId `com.wxcount`, Java package root `com.wxcount.kailash.*`):

| Module | Role |
|------|------|
| `kailash-sdk` | The contract layer · category-unaware: abstract `SlotSpec`/`SeedSpec` (only `@JsonTypeInfo`, no subtype registry), generic DTOs (`Slot`/`AcquireRequest`/`SlotCredentials`/`ProbeResult`/`SlotStatus`/`CategoryInfo` etc.), the `SlotDriver`/`SpecModule` SPI, error codes + common utilities (`SlotNameDeriver`/`CredentialGroupRegistry`) |
| `kailash-agent-core` | The BYOC data-plane agent kernel library (Java package `com.wxcount.kailash.agentcore`): the kernel (the per-slot-striped `AgentStripeExecutor`, the local instance catalog `LocalAgentInstanceCatalog`, the agent-side `FileSystemSnapshotStore` + `AgentSnapshotReconciler`, the operation executor `AgentOperationExecutor` (unconfirmed table/reconciliation bookkeeping), the `AgentDriverRegistry`/`AgentSpecModules` registries, `AgentInstanceProperties`) + contract (`AgentMessages` wire contract — shared by the engine and the agent). Does not depend on concrete plugin drivers (the host kailash-agent holds and wires them); dependency direction sdk ← agent-core ← agent / app |
| `kailash-test` | Java test infrastructure jar (published): the shared boot fixture `KailashItApplication` + the REST IT base class `AbstractKailashRestIT`. **Never depends on kailash-app** (reused by app/plugins under test scope, never the reverse) |
| `kailash-app` | The TIS resident service · the `KailashApplication` launcher (bare main + PropertiesLauncher packaging (layout=ZIP) + `application.yml` + `Dockerfile`) + the engine-core engine subpackage: slot lifecycle (controller/facade/service/locks + domain repositories) + startup reconciliation (static metadata read from the sdk registration manifest + the `ka_instance` registry) + Jackson subtype registration + OpenAPI configuration + `CategoryEnablement` (hot enable/disable) + slot timeout sweeping (`SlotTimeoutSweeper`: periodic scan, automatic return at `expiresAt`, all three states cleared) + **the OpenAPI export IT (the single source of the contract)**: `KailashOpenApiSpecExportIT` wires a thin export context and uses the `OpenApiConfig` `OpenApiCustomizer` fallback to fold runtime-discovered subtypes into the exported spec's oneOf + discriminator mapping. **Zero driver dependencies** (the engine image ships no drivers: static metadata comes from the sdk manifest + the `ka_instance` registry; slot execution is routed via the resolver to the agent or the embedded dispatch shell) — the eleven plugin **sdks** are compile dependencies of the fat jar (a prerequisite for spec deserialization/metadata), while resource drivers live only in the `kailash-agent` image |
| `kailash-cdp-relay` | The CDP relay library (a generic Chrome DevTools Protocol proxy: WebSocket bridge + the `CdpRelayHooks` rewrite pipeline, category-unaware; hosted by the app's engine subpackage — wired through the `com.wxcount.kailash.cdprelay.seam` seam, enforced by the compiler; dependency direction sdk ← relay ← app) |
| `kailash-cdp-relay-app` | The standalone CDP relay resident service (the standalone deployment form of the cdprelay library — coexisting with the in-app embedded form, consumed by the split topology) |
| `kailash-agent` | The BYOC data-plane agent resident service: kernel = `kailash-agent-core` (AgentKernel + the stripe pool + the local instance catalog reading `agent.yml`) + WS connection orchestration (reverse JSON-RPC outbound to the control plane: reconnect re-registration / heartbeat notify / reconnect reconciliation) + compile dependencies on all eleven first-party drivers + an embedded cdp-relay; the standalone form = kernel + WS shell (one shape for the public/LAN/BYOC scenarios), the embedded form = `kailash.agent.embedded=true` inside the engine JVM wiring AgentKernel directly with zero WS |
| `kailash-camellia` | The data-plane proxy for the redis-pinned/ns slot categories: a thin Camellia fork boot (pinned netty); the in-stack proxy-a/proxy-b containers carry route rewriting and the management surface — the drivers' `CamelliaInstanceAttributes` management attributes point at it |
| `plugins/kailash-plugin-es/pg/redis/redis-pinned/redis-ns/hatchet/demo/minio/mysql/chrome/rabbitmq` | Plugin **nested aggregates** (each plugin = the `kailash-plugin-<cat>-sdk` + `kailash-plugin-<cat>-driver` submodules; `kailash-redis-common` is the shared library of the three redis plugins): sdk = DTOs + the `SpecModule` registration manifest (shared by client/runtime); driver = the `SlotDriver` implementation (instance-pool consumption: resolves registered instances via `InstanceCatalog`, never starts containers itself) + wiring + tests (real containers are test infrastructure only, registered into the instance pool). demo is an in-memory zero-container implementation, doubling as the engine's generic lifecycle regressor and the reference template for third-party plugins; minio is strict single-bucket + credential-group permission isolation (the first implementation of the `requestedCredentials`/`precreateResource` generic contract; es followed); pg/es/minio/mysql/rabbitmq share the "random name + permission-scoped credential group" pattern (the driver derives a random resource name + slot-scoped credentials); es additionally supports optional indexSuffix (name/physical decoupling) + all three precreateResource states (contract matrix in `plugins/kailash-plugin-es/README.md`); mysql = single database + GRANT-scoped slot user isolation; rabbitmq = per-slot random vhost + a credential-group-shared AMQP user (single 4.x instance, no version routing); redis-pinned/ns = routing classes (Camellia proxy data plane + the `supportsAgent()` false override). **The plugins live under the `plugins/` directory** (registered under the `plugins/pom.xml` aggregate; see "How to add a plugin") |
| `kailash-web` | The simple management UI: Vue 3.5 + Vite 8 + Arco Design (slots/snapshots/categories/users pages + a login/probe drawer + acquire/credentials/profile dialogs, light and dark themes). The Maven build runs pnpm build to produce the dist, packed into the `kailash-app` jar (BOOT-INF/classes/static/) and served by the app; the API layer consumes `kailash-client-ts` via the pnpm workspace dependency (the kailash-client-typescript module — generated layer + wrapper in git) |
| `clients/kailash-client-java` | The category-unaware generated client + generic wrapper (`KailashSlot`/`KailashSlotExtension`). **Never contains category-specific code** |
| `clients/kailash-client-python` | The Python client: fully generated (api + models + runtime support files in git, pydantic v2) + the hand-written wrapper facade `kailash_client/client.py` (`KailashClient`) |
| `clients/kailash-client-{typescript,javascript,rust,go}` | The same pattern for each language client (fully generated into git + a hand-written wrapper facade: ts `src/client.ts` (`KailashClient`) / js `src/wrapper.js` / go `facade.go` (`KailashFacade`) / rust `src/wrapper.rs`). **The clients live under the `clients/` directory** (registered under the `clients/pom.xml` aggregate) |
| `client-codegen/` | The third-party client generation entry point (stub pom + README command templates — generate per-language DTOs for all categories of any instance) |

## Deployment stacks (deploy/)

The repo's `deploy/` directory provides three reference Compose stacks for real deployments,
separate from the local automation test stack:

| Stack | Contents | Host ports |
| --- | --- | --- |
| `deploy/full/` | All 11 categories + standalone cdp-relay + tunnel server + public data-plane agent + one-shot init container | `4xxxx` |
| `deploy/standard/` | PostgreSQL / Elasticsearch / redis-pinned / MinIO / MySQL 8 / RabbitMQ / Chrome | `12xxx` |
| `deploy/embedded/` | kailash with embedded agent + PostgreSQL only (single JVM, SQLite) | `14xxx` |

Each stack ships its own `docker-compose.yml`, `.env.example`/`.env.local.example`, `stack.json`,
`configs/` and thin entry points (`ops.py` / `up.py` / `down.py` / `init.py` / `check.py` /
`user.py` / `backup.py` / `restore.py` / `update-deps.py`); the implementations for start/stop,
account creation, checks, backup and image upgrades live in the shared `deploy/ops/` (pure Python
standard library). First deployment:

```bash
cd deploy/full
cp .env.example .env
python3 init.py
docker compose --env-file .env --env-file .env.local pull && python3 check.py && python3 up.py
python3 check.py --smoke-slot
```

The embedded stack is the exception: the init image (`kailash-init-local:dev`) and the composed
images are built locally and do not exist on any registry — `pull`/`check` cannot run first (the
image-completeness preflight fails immediately); see the embedded exception flow under "General
flow" in `deploy/README.md` (build the init image at the repo root → init → up (builds inside) →
check).

For the full documentation see `deploy/README.md` and the docs-site pages "Deploy your own
instance" and "Compose stack reference".

### Slot timeout sweeping

Every slot has a deadline `expiresAt` = acquire acceptance time + effective TTL. The effective TTL
is the spec's `timeoutSeconds` (**required**, within [1, max]; missing → 400
`wxcount.validation.failed`; zero/negative/over the cap → 400 `kailash.invalid_argument`; the cap
is `kailash.slot.max-timeout`, default 1h; Duration with a unit — no suffix means hours). The
`SlotTimeoutSweeper` scans every `kailash.slot.scan-interval` (default 60s); expired slots are
reclaimed via `release` (all three states cleared, including deprovisioning the underlying
resource; a deprovision failure keeps FAILED for the next round). Consumers can read the deadline
from the acquire response's `expiresAt` (ISO-8601); the TTL is a backstop — release early via
explicit close/teardown, passing a literal tuned to each acquire site.

## Documentation site (docs-site/)

The usage-guide site (Getting Started → Concepts → Eleven resource categories → Six-language
clients → Guides → Operations → Plugin development → API/FAQ + blog), MkDocs Material bilingual
(English primary + `*.zh.md` Chinese twins), fully static, deployed to GitHub Pages (mike
versioning). Local preview: `python3 docs.py serve` (binds 0.0.0.0:8000 — reachable on
http://<your-host>:8000/kailash/ from the LAN too); the gate is `python3 docs.py check`
(strict build + bilingual pairing + internal-trace scanning + an **endpoint comparison** — the
api-reference.md endpoint table turning inconsistent with controller annotations fails the check).

**Hard rule**: any public contract change — REST endpoints added/removed/renamed, DTO/spec fields
added or removed, permission-level changes, behavior-semantic changes (including error codes/status
codes) — **must update the corresponding `docs-site/` page in the same change set**; review rejects
unsynchronized changes. docs.py check blocks mechanical drift (broken links/missing twins/endpoint
tables); semantic synchronization rests on this rule + review.

## Building

Requires JDK 25 and Maven (or the bundled `mvnw` wrapper); the `kailash-web` module additionally
needs node + pnpm (see below). Container-based unit tests (Testcontainers) need a working docker
and inject the container image tags and the meta encryption test key via environment variables:

```bash
export POSTGRES_IMAGE=postgres:18.4 MYSQL_IMAGE=mysql:8.4 REDIS_IMAGE=redis:8.8.0
export KAILASH_META_ENCRYPTION_KEY=MDEyMzQ1Njc4OWFiY2RlZjAxMjM0NTY3ODlhYmNkZWY=   # Base64 32-byte test key, isolated tests only
mvn install              # compile + package + unit tests (web UI and the java client build surface ride the reactor)
mvn install -Dkailash.ui.skip=true    # skip the frontend build, producing a UI-less jar (GET / 404; the REST/API surface is unchanged)
```

Integration tests target an internal test environment and are not published with the public repo;
public CI (`.github/workflows/`) runs `mvn install` (unit tests) plus dedicated build/smoke jobs for
the six language clients.

### kailash-web (embedded UI) build prerequisites

The `kailash-web` module's Maven build runs `pnpm install + pnpm build` internally (the frontend
dist goes into the jar), which needs node + pnpm: the frontend build chain is rooted at the repo's
`pnpm-workspace.yaml` (three packages: kailash-web / clients/kailash-client-typescript /
clients/kailash-client-javascript) — web consumes the ts client dist via the `kailash-client-ts`
workspace dependency (so `-pl clients/kailash-client-typescript` must build before
`-pl kailash-web`):

```bash
corepack enable          # one-time: activate corepack (the pnpm version is pinned by kailash-web/package.json's packageManager field)
```

Standalone UI iteration verification (without Maven): `cd kailash-web && pnpm build`
(vue-tsc + vite build, full type checking).

## Versioning and releases

**The single source of versioning is the `-Drevision=X.Y.Z` line in `.mvn/maven.config`** (plain
mvn/mvnd/mvnw read it automatically; every pom declares `${revision}`; flatten-maven-plugin resolves
it into the published pom at install/deploy time). Changing the version = changing that one line —
never touch any other pom.

Public releases go through GitHub Actions in two stages (see `.github/workflows/`):

- **Everyday Pages releases**: `.github/workflows/release-maven-pages.yml` (workflow_dispatch with
  inputs `release_tag` (`vX.Y.Z`) + the full 40-character `release_sha`, mode `dry-run` / `publish`
  / `verify-existing`) — checks out a pinned SHA, validates the tag/maven.config revision match,
  builds with public settings + an empty m2 (`-Prelease deploy -DskipTests -Dkailash.ui.skip=true
  -DskipUpload=true`) to produce the bundle; `prepare-pages` verifies signatures and the exclusion
  list and publishes to the `qiangyt/maven` Pages static repo (anonymous pulls allowed). Every
  release is published there.
- **Periodic Central reuse**: `.github/workflows/release.yml` (surface=maven or all, with the same
  `release_tag`/`release_sha`) — `rebuild-central` rebuilds the bundle from the Pages manifest with
  per-file SHA-256 verification (no source checkout, no mvn, no GPG private key), and
  `upload-central` uploads to the Portal (USER_MANAGED, polling until VALIDATED then a human
  Publish). Only releases that matter externally are picked; publishing to Central straight from
  source is forbidden.

Consumption and repository configuration are documented in the docs-site:
`docs-site/clients/maven-repository.md` (bilingual: Pages/Central version differences,
project/user-level repo configuration, explicit GPG fingerprint verification).

All six language clients version-lock to the kailash revision (published under the same number, no
manual maintenance point); Maven artifacts go through the Pages/Central repos above. Python/TS/JS
are consumed from PyPI/npm (`pip install kailash-client`, `npm install kailash-client-ts` /
`kailash-client-js`), Rust from crates.io (`kailash-client`), and Go via the module path (clone
this repository and pin a release tag — see the Go client page); installing from a source checkout
also works. Installation examples live in the per-client docs-site pages.

## Authentication (dual mode: local self-managed accounts / external IdP)

Every management API is authenticated (there is no "disable auth" switch): AuthFilter guards
`/api/*` only; `/actuator/health` and `/v3/api-docs` stay anonymous, `/actuator/metrics` and
`/actuator/prometheus` are ROOT-only (USER/AGENT get 403). Prometheus scraping must carry the ROOT
token in the `Authorization: Bearer <ROOT token>` header — a plain USER or AGENT token does not
work. The auth mode is `kailash.auth.mode` (env `KAILASH_AUTH_MODE`, domain `local|external`,
default `local`, an invalid value refuses startup at binding time) — **switching = configuration +
restart, no code change**.

### The meta database encryption key (required)

`KAILASH_META_ENCRYPTION_KEY` must be a Base64-encoded 32-byte key with no default; the app startup
and Flyway migrations use the same value. Generate one with `openssl rand -base64 32`. Inject the
key through your deployment's secret-management channel — never into git, logs, or images; isolated
test environments may inject a fixed test value, for isolated testing only. Encrypted columns:
`ka_slot.credentials_password`, `credentials_token`, `spec`, `ka_operation.payload`, `result`,
`ka_credential_group.password`; usernames are not encrypted. The cipher is AES-256-GCM with a `v1:`
version prefix; a missing key, an invalid key, corrupted ciphertext or an unknown version fails
hard — there is no plaintext fallback.

Upgrade order for existing deployments: **stop writes → back up the meta DB and agent snapshots →
inject the key into the new app container → start and let Flyway run the encryption migration
(re-encrypting old plaintext in 500-row batches) → health checks and live acquire/use/release
checks → resume writes**. Rotating by only swapping the environment variable is not possible: old
`v1` data must be decrypted with the old key and re-encrypted with the new one, after verifying the
backup restores.

### local mode (default)

- **Two channels**: HTTP Basic (verified per request, stateless) or `POST /api/auth/login` (body
  `{username, password}`) exchanging a Bearer token (an opaque random string, TTL default 12h,
  configurable via `kailash.auth.token-ttl`); `POST /api/auth/logout` revokes the current Bearer
  token (idempotent).
- **The root initial password**: env `KAILASH_ROOT_PASSWORD` (missing → fail-fast at startup). The
  seed is idempotent — an existing root is skipped, an already-changed password is never
  overwritten.
- **The four user-management calls** (ROOT only): `POST /api/users` (body with
  `username`/`nickName`/`password`), `GET /api/users`, `DELETE /api/users/{id}` (only deletable
  when the user holds no active slot), `PATCH /api/users/{id}/password` (ROOT changes a password
  without the old one); regular users self-change `PATCH /api/users/me/password` (old password
  required).
- **Roles**: ROOT (the four user calls, category enable/disable hot switching, hatchet admin tenant
  deletion) / USER (own slots day-to-day) / AGENT (the data-plane service account, dataplane
  internal endpoints only, category read-only and auth self-management); the external role
  precedence is ROOT > AGENT (dedicated agent-roles or exact agent-users matches) > USER; slot
  operations are owner-only or ROOT (ownership isolation).
- **The `nickName` field**: globally unique, required (`@NotBlank`); the root seed nickname is the
  username `"root"`.

### external mode (against an external IdP, e.g. wxcount-iam)

The authoritative source of users/credentials is the external IdP — this repo's ka_user/ka_token
verification chain is bypassed entirely:

- **The channel narrows to Bearer JWT**: `Authorization: Bearer <JWT>` (issued by the IdP) verified
  by JwksVerifier (Ed25519/EdDSA + a JWKS-fetched public key (15min cache) + strict issuer string
  matching + the `aud` claim containing the configured audience); Basic (even with correct
  credentials) and the `?token=` query fallback (the local mode's CDP-ecosystem channel) always get
  401 — under external mode kailash is not the credential authority.
- **Local user-management writes return 501 `AUTH-1011`** (`kailash.auth.mode_external`, message
  pointing to "user management belongs to the IdP"): user-creation/self-service writes
  (`POST /api/users`, `DELETE /api/users/{id}`, both `PATCH` password changes, `PATCH /api/users/me`)
  and login/logout are all refused at the facade mode gate (ROOT included — local account writes
  are closed wholesale); `GET /api/users` and `GET /api/users/me` switch to the IdP directory
  source (an unreachable directory returns 503 — never fabricating users or empty lists).
- **Slot `ownerUsername`/`ownerNickName` remote completion**: pulled from the directory via
  RemoteUserDirectory for display columns; an unreachable directory degrades to empty values while
  the list still renders (warned, the primary data never fails because of display columns).
- **The web login uses an OIDC redirect** (oidc-client-ts): the login page branches on the backend
  challenge header (probed at runtime); OIDC client parameters are baked into the dist at **build
  time** — `VITE_KAILASH_OIDC_CLIENT_ID` / `VITE_KAILASH_OIDC_AUTHORITY` (optional
  `VITE_KAILASH_OIDC_SCOPE`, default `openid profile`).
- **Configuration (the external key family, injected via a deployment-stack compose override; a
  missing required compose key fails interpolation via `${VAR:?missing}`)**: `KAILASH_AUTH_MODE=external`
  + `KAILASH_AUTH_EXTERNAL_ISSUER` / `_JWKS_URL` / `_AUDIENCE` (the token's `aud` must contain this
  value) / `_IAM_BASE_URL` (the IdP API dial address from the kailash container's perspective) /
  `_IAM_TOKEN` (the IdP directory-service credential JWT) / `_IAM_TENANT_CODE` (the directory
  tenant) — **six required keys** (any missing or blank value fails startup) + `_ROOT_ROLES` (the
  permission codes mapping to ROOT, comma-separated; the default `KAILASH_ROOT` when configuring
  Spring directly is only a placeholder — a real IdP integration must configure its real codes) +
  `KAILASH_CDP_RELAY_CONTROL_PLANE_TOKEN` (mapped to the relay's AGENT-dedicated user token, whose
  `sub` is in `_AGENT_USERS` — never an admin token or a machine-flow token) + `_AGENT_ROLES` (the
  permission codes mapping to AGENT, comma-separated; the default `KAILASH_AGENT` is equally a
  placeholder and leaves the channel unmatched when unset; never configure shared permission codes)
  + `_AGENT_USERS` (the exact `sub` list allowed to map to AGENT, default empty; a hit in either
  `_AGENT_ROLES` codes or `_AGENT_USERS` suffices) + `_WEB_AUTHORITY` (optional — the browser-side
  IdP base URL, same value as `VITE_KAILASH_OIDC_AUTHORITY`; a kailash-app CSP connect-src entry,
  needed only for external web login; without it the discovery fetch is blocked by CSP and the
  login page hangs). Under external, `KAILASH_ROOT_PASSWORD` is still required (RootUserSeeder
  still seeds the local root row — the current dual-mode coexistence state).
- **Mapping semantics (the token side and the directory side call the same function
  `ExternalRoleMapper`)**: if the token's roles claim (the IdP-issued effective permission codes)
  contains any code from `_ROOT_ROLES` → ROOT; otherwise if it contains any code from
  `_AGENT_ROLES`, or the `sub` exactly matches `_AGENT_USERS` → AGENT; otherwise USER. With the two
  defaults in place nobody becomes ROOT/AGENT via a mapped code, so an external deployment must
  configure real permission codes (whoever holds such a code is a kailash admin).
- **Directory role matches the token**: under external, the `role` column returned by
  `GET /api/users` and the caller's role from `GET /api/users/me` are both decided from the roles
  the IdP directory returns (the user's effective permission codes) — the same mapping function and
  the same code set as the token side; a person's role in the listing, on the me endpoint, and from
  their token all agree. After a permission change there is a short window: the directory snapshot
  caches for 5 minutes and old tokens' roles stay fixed until expiry.

## Multi-language clients (client-codegen)

The pattern: **full generation + a wrapper facade** — api + models + runtime/support files are all
generated from the spec into git (openapi-generator 7.23.0; ts uses typescript-fetch — the older
typescript generator has a oneOf bug and is disabled), and each language gets a thin hand-written
wrapper facade (ts `src/client.ts` `KailashClient` / python `kailash_client/client.py` /
js `src/wrapper.js` / go `facade.go` `KailashFacade` / rust `src/wrapper.rs`). The spec's single
source = a running instance's `GET /v3/api-docs` (first-party and third-party categories alike;
disabled categories also appear in the spec; **that endpoint and `/actuator/health` require no
authentication**, so the generation chain has zero credential dependencies; `/actuator/metrics` and
`/actuator/prometheus` are ROOT-only). Adding endpoints later means re-running the generation — no
manual tax; wrappers only change when the authentication pattern changes.

**Authentication (the AuthFilter dual channel)**: passing `(username, password)` when constructing
a wrapper gives per-request HTTP Basic; the `login()` convenience method exchanges a Bearer token
(TTL 12h), and `logout()` revokes it and falls back to Basic (or clears the header). Complex
injection (middleware chains, custom fetch) bypasses the wrapper and assembles the generated
Configuration directly (this is how kailash-web consumes it). The above is the local-mode pattern;
under external mode Basic/login are off (401/501, see the external section under Authentication),
the wrapper takes no credential parameters, and the caller injects `Authorization: Bearer <JWT>`
through the generated Configuration/middleware.

**The audit export streaming contract (end-to-end streaming)**: `GET /api/audit/events/export`
declares in the spec 200 = `application/x-ndjson` + `format: byte` (**the only one in the repo**) +
the `x-kailash-stream-response` operation-level extension (the OpenApiConfig tagger stamps it
automatically for "2xx response schema with format: byte" — mustache has no string comparison, each
generator's built-in flag for format: byte differs, so the six language templates all read the
boolean extension branch). Per-language streaming channels (consumers close/read to end):

| Language | Channel | Shape |
| --- | --- | --- |
| java | template branch → `HttpExchange.getStream` (wxcount-common) | `java.io.InputStream` (try-with-resources close) |
| python | `templates/api.mustache` override (rest.py is already preload_content=False) | `Iterator[bytes]` (64 KiB blocks, the connection releases on exhaustion) |
| typescript | `templates/apis.mustache`+`runtime.mustache` overrides (StreamApiResponse) | `ReadableStream<Uint8Array>` (fetch body) |
| javascript | the wrapper `auditEventsExportStream` (fetch channel; the generated superagent layer has no stream) | `ReadableStream<Uint8Array>` |
| go | `templates/api.mustache` override | `io.ReadCloser` (the first return value of `AuditEventsExportExecute`) |
| rust | `templates/reqwest/api.mustache` override (**the library subdirectory must mirror it**; flat is ignored) | `impl Stream<Item = reqwest::Result<Bytes>>` (bytes_stream) |

The web export consumer (`AuditEventsTab.vue`) uses the raw shape `response.raw.blob()` — unchanged
by the streaming switch.

**Unified error presentation (modeled on kailash-web's `apiErrorMessage`)**: the server error body
contract = the wxcount `ErrorResponse` (`{code, message, messageKey, args}`, messageKey/args
optional). Every language wrapper provides the structured `KailashApiError` (**status + messageKey
+ message**) plus a conversion entry point for generated-layer errors — 401/403 and every other
4xx/5xx take the same path: `message` from ErrorResponse.message (falling back to
statusText/reason/"the HTTP status"), `messageKey` for the caller's i18n/branching; a missing body,
non-JSON body, or missing message field always falls back instead of throwing. The calling pattern
(convert uniformly in catch blocks, no per-endpoint wrapping):

- python: `except ApiException as e: err = KailashApiError.from_api_exception(e)` (top-level export).
- typescript: `catch (e) { const err = await KailashApiError.fromUnknown(e); }` (exported from
  `src/index.ts`; ResponseError → read the body, FetchError/TypeError → status 0 + cause message).
- javascript: `catch (e) { const err = KailashApiError.fromUnknown(e); }` (re-exported from
  `kailash-client-js/wrapper`; superagent's err.status/err.response.body extracted in sync, status
  0 when absent).
- rust: `KailashApiError::of(&err)` — the generated layer's `Error::ResponseError` (has an HTTP
  response body) → `Some(KailashApiError)`; Reqwest/Serde/Io variants (network-layer failures) →
  `None`, the caller handles it.
- go: `resp, err := api.Execute(); if apiErr := kailashclient.AsApiError(resp, err); apiErr != nil
  {...}` — Status from resp.StatusCode (0 when the network failed and resp is absent), the body of
  `*GenericOpenAPIError` parsed into ErrorResponse.
- java: **built beneath the generated layer** (the wrapper adds nothing) — the generated api uses
  the wxcount-common `HttpExchange` → `DefaultRemoteErrorMapper`: 4xx/5xx map by status to the
  corresponding wxcount-common exception types (401→`UnauthorizedException`, 403→
  `ForbiddenException`, …), each carrying `RemoteErrorCode(code, messageKey, httpStatus)` (a local
  error-code fallback when the body is not an ErrorResponse). Callers:
  `catch (BaseException e) { e.getErrorCode().messageKey(); e.getMessage(); }`.

**Timeout/retry stance: the client does not manage them, the caller does.** Wrappers add no timeout
thresholds and no automatic retries (retry policy involves idempotency judgment and can only be
decided by the caller per business semantics). For timeouts/retries inject through the generated
layer or the call context: python via the generated api's `_request_timeout` parameter (or the
`Configuration` urllib3 pool), ts via a custom `fetchApi` (AbortSignal.timeout), js via
`ApiClient.timeout` (superagent, default 60s), rust via `Configuration.client` (a self-built reqwest
client with a timeout), go via a context deadline / `Configuration.HTTPClient`, java via
`KailashApiClient.builder().timeout(...)` (the kailash-side factory, pre-registering the serializer
with connection polymorphic subtypes — never the bare `ApiClient.builder()`, see the
kailash-client-java README).

The java client is the template-customized generation route (`kailash-client-java`: a custom
api.mustache + typeMappings mapping spec schemas onto kailash-sdk DTOs, generateModels=false); all
audit endpoints are implemented — export uses the streaming contract (the spec declares
`application/x-ndjson` + `format: byte` + the `x-kailash-stream-response` extension; the template
branches on the extension to produce an `InputStream` shape, delegating to the wxcount-common
`HttpExchange.getStream` without pre-reading the body; the consumer closes it); the exclusion list
is down to CdpDiscoveryControllerApi (the cdp json endpoint returns JsonNode — no mapping value).

### Third-party generation (plugin authors / any consumer)

Clone this repo → `cd client-codegen` → run per language (`<url>` is your own kailash instance;
output is self-contained):

```bash
# python (pydantic v2)
mvn org.openapitools:openapi-generator-maven-plugin:7.23.0:generate \
  -Dopenapi.generator.maven.plugin.inputSpec=http://<host>:18080/v3/api-docs \
  -Dopenapi.generator.maven.plugin.generatorName=python \
  -Dopenapi.generator.maven.plugin.output=<output directory> \
  -Dopenapi.generator.maven.plugin.packageName=kailash_client \
  -Dopenapi.generator.maven.plugin.generateApis=true \
  -Dopenapi.generator.maven.plugin.generateSupportingFiles=true \
  -Dopenapi.generator.maven.plugin.generateApiTests=false \
  -Dopenapi.generator.maven.plugin.generateModelTests=false \
  -Dopenapi.generator.maven.plugin.generateApiDocumentation=false \
  -Dopenapi.generator.maven.plugin.generateModelDocumentation=false

# rust / go / typescript-fetch / javascript: same command, generatorName rust / go / typescript-fetch / javascript
# (generateApis=true + generateSupportingFiles=true — the full output is self-contained and usable
#  directly; for rust note the default feature is native-tls, flip Cargo.toml's [features] for rustls)
```

Prerequisites: JDK 17+ and Maven (the plugin jar is pulled from Maven Central).

### Consuming the javascript client under node ESM

The generated index.js api layer uses extensionless imports (`import X from "../ApiClient"` —
designed for babel/bundler resolution), so **importing the main entry directly under native node
ESM does not work**. Two consumption paths:

- Consume through a bundler (webpack/vite etc.) — the bundler's resolver appends extensions and the
  main entry works;
- For plain node, deep-import the wrapper: `import { KailashClient } from "kailash-client-js/wrapper"`
  (package.json `exports` maps `./wrapper` → `src/wrapper.js`). Note the extensionless imports
  inside the generated api layer still fail to resolve under plain node — configure a node resolve
  hook that appends extensions (a loader hook, runtime-only, without touching the generated code).

## MCP server (/api/mcp)

kailash embeds an MCP server (streamable HTTP, `/api/mcp`, started with kailash-app, no separate
process) — any MCP client that supports streamable HTTP (ZCode / Claude / Codex / Gemini etc.)
connects with any valid kailash user credential (Basic in local mode; Bearer JWT in external mode),
and tools execute **as the caller's own identity and role** (slot ownership isolation still applies;
only the owner or ROOT may release).

Fifteen tools: category discovery (list_categories / describe_category / list_instances), slot
lifecycle (acquire_slot / release_slot / provision_slot / snapshot_slot / restore_snapshot), and
read-only queries (list_slots / list_snapshots / get_slot_health / get_slot_logs / get_slot_stats /
get_slot_history / search_audit_events). `describe_category` returns each resource's spec field
list (self-introspected) plus the plugin's self-declared usage examples — ask it "how do I acquire
this resource".

Client configuration (streamable HTTP + a Basic header; the URL is whatever address your
deployment exposes):

```json
{
  "mcp": {
    "servers": {
      "kailash": {
        "type": "http",
        "url": "http://<kailash-host>:<port>/api/mcp",
        "headers": { "Authorization": "Basic <base64(username:password)>" }
      }
    }
  }
}
```

Generating the Basic header: `printf '%s' "<username>:<password>" | base64`. Accounts come from your
deployment (each user their own account — attribution follows the individual; no shared accounts).
Slots acquired via MCP carry callerApp `kailash-mcp` — audit and cleanup can distinguish AI-session
manual acquires that way. Management operations (category hot switching, user management, hatchet
tenant deletion) are outside the MCP scope and go through REST; instance registration is declarative
via agent.yml (it goes through neither REST nor MCP).

Skill distribution (`skills/`): the source of truth for the Agent-Skills-format kailash skill is
`skills/kailash/SKILL.md` (tool quick reference + eleven resource usage cards + troubleshooting
playbook, English); `python3 skills/install.py` (Linux/macOS) / `install.ps1` (Windows) installs it
into each agent's skill directory from a GitHub release (`--scope user|project`, `--agents`
multi-select); on the maintenance side `skills/package.py` packages the asset and
`skills/upload-release.py` uploads it explicitly.

## Deployment constraints: the meta store and horizontal scaling

**kailash is designed for true horizontal scaling but ships single-instance — currently only
single-instance deployment is supported; multi-instance is unverified and unsupported** — the
concurrency mutual exclusion of the slot lifecycle lives entirely in the meta DB layer (the
"lock → re-check → write" atomicity of acquire/return write transactions rests on DB locks), but
**the four background schedulers (`SlotTimeoutSweeper` timeout reclaim / `InstanceHealthScheduler`
instance health probes / `TokenSweeper` expired-token cleanup / `AuditRetentionCleaner` audit
retention cleanup) have no leader election** — under multiple instances every process runs its own
scheduler set, and the duplicate scan/reclaim behavior is unverified. The deployment form is
constrained by the meta store:

- **Default SQLite = the single-instance (single-process) form**: the sqlite profile sets
  `hikari maximum-pool-size: 1` + xerial pragmas (`journal_mode: WAL` / `busy_timeout: 5000` /
  `transaction_mode: IMMEDIATE` — BEGIN reserves the database write lock, the SQLite substitute for
  MySQL row locks (FOR UPDATE); SQLite has no row-level locks, the engine write path's FOR UPDATE
  clauses are stripped by the Hibernate dialect, and write mutual exclusion rests on IMMEDIATE
  write transactions + the single-connection pool). Multiple processes sharing one SQLite file get
  only file locks + busy_timeout (wait-and-retry) across processes, which is **not a correctness
  guarantee** — never run multiple kailash processes pointing at the same `KAILASH_META_DB_PATH`.
- **Multi-instance (horizontal scaling) deployments must set `KAILASH_META_STORE=mysql`**: only an
  external MySQL meta DB's row locks (FOR UPDATE) can carry cross-process write mutual exclusion
  (placement locks/capacity re-checks/lock ordering are designed correctly for multi-instance).
  This is a **documented convention, not enforced at startup**.
- Concurrent verification of multi-instance deployment is a future goal — **and leader election for
  the four schedulers must be added before going multi-instance** (none exists today, see above).

**Slot transitional states and the sweeper reconciliation (short-transaction design)**: the five
paths acquire / provision / release / snapshot / restore are three-phase short transactions: tx1
flips the row into a transitional state (`ALLOCATING` / `PROVISIONING` / `RELEASING` / `SNAPSHOTTING`
/ `RESTORING`, recording `prev_status` and a `state_changed_at` timestamp) → driver IO runs outside
the transaction → tx2 lands the terminal state; failures take an abort/revert leg (acquire deletes
the row, provision → FAILED, release restores the previous state, etc.). The five transitional
states surface through the kailash-sdk `SlotStatus` (GET/list return them verbatim); while a target
row is transitional every operation other than reads returns 409 `SLOT_TRANSITIONAL` (error code
SLOT/1017, `kailash.slot.transitional`, semantics = transiently retryable — self-heals when the
opposing operation completes, deliberately a different code from SLOT-1002 "state unsatisfied, no
self-healing"); the relay handshake (relayCheckConnect) decision order is 404→403→410→409, with
transitional states refusing new handshakes (clients retry shortly). Rows stuck mid-IO by a process
crash are handled by a sweeper reconciliation loop: `kailash.slot.transition-reconcile` (a Duration,
default 10min, must be ≥ `kailash.slot.scan-interval` or startup refuses with CONFIGURATION_ERROR)
converges rows stranded past the threshold by five rules (ALLOCATING/RELEASING idempotent
deprovision + row deletion; PROVISIONING → FAILED; SNAPSHOTTING restores the slot's previous state,
keeping snapshot rows whose ref already landed; RESTORING restores the slot's previous state), with
claim dedup via conditional-update CAS + idempotent deprovision as a double guard.

## How to add a plugin (category)

Follow the `plugins/kailash-plugin-demo` nested template (demo is an in-memory zero-container
implementation you can consult directly). A plugin = one `plugins/kailash-plugin-<cat>` aggregate
module (registered under the `plugins/pom.xml` aggregate) containing **sdk + driver submodules**
(for the contract-level guide see the four docs-site `docs-site/plugin-development/` pages —
`anatomy.md` / `spi-contract.md` / `packaging-loading.md` / `testing.md`):

**The sdk submodule** (`kailash-plugin-<cat>-sdk`, the contract jar, shared by client/runtime):

1. **DTO/enum** (the `com.wxcount.kailash.plugin.<cat>` package): concrete `SlotSpec`/`SeedSpec`
   subclasses annotated `@JsonTypeName("<cat>")` (the single source of the discriminator — any
   side's serialization reads the class annotation, consumers write the category correctly with
   zero registration); implement `category()`, `resourceName(String slotId)` (naming knowledge
   cohesively lives in the DTO) and `SeedSpec.isEmpty()`; `SlotSpec.seed()` defaults to `null`
   (categories without seed, like hatchet, inherit it). The common fields
   `requestedCredentials`/`precreateResource`/`version` live on the `SlotSpec` base class.
2. **The SpecModule registration manifest + ServiceLoader registration**: implement
   `com.wxcount.kailash.sdk.spi.SpecModule` (returning the required `slotSpecType()` plus the
   optional `seedSpecType()`, default null), and register the implementation class's fully
   qualified name in
   `src/main/resources/META-INF/services/com.wxcount.kailash.sdk.spi.SpecModule` — **the
   ServiceLoader is the only channel through which the engine discovers registration manifests**
   (no longer via `@Bean`).

**The driver submodule** (`kailash-plugin-<cat>-driver`, the runtime jar):

3. **The SlotDriver runtime**: implement `com.wxcount.kailash.sdk.driver.SlotDriver`
   (`categoryId()`/`acquire`/`provision`/`deprovision`/`snapshot`/`restore`/three probes + the
   optional default methods `supportedVersions()`/`requiresInstances()`/
   `requiresAdminCredentials()`/`probeInstanceHealth()`; the SPI has no endpoint()/managementUrl()
   methods). `acquire` returns the four-field `AcquireResult(credentials, resourceName, endpoint,
   managementUrl)` (the driver owns the credentials and the final resourceName; when not renaming,
   return `slot.resourceName()` unchanged; instance-pool drivers pass null for both endpoints and
   the engine falls back to the placement-bound registered instance). A driver **never
   starts/manages containers** — infrastructure instances are registered into the instance pool by
   the deployment side through the only registration channel: the deployment-side kailash-agent
   reads agent.yml and reports declaratively via WS `agent.register` with full-replacement
   semantics (the REST `PUT|DELETE /api/categories/{cat}/instances/{name}` registration endpoints
   are retired along with the agent-only topology; `InstanceController` keeps only a routed GET
   listing), and the driver resolves credential-bearing handles via
   `InstanceCatalog.require(category, instanceName)` (see the contract guide's instance-pool
   section).
4. **The auto-configuration + imports**: `<Cat>PluginAutoConfiguration` (`@AutoConfiguration` +
   class-level `@ConditionalOnClass(name =
   "com.wxcount.kailash.engine.KailashEngineAutoConfiguration")` — wired only when the engine is
   present; consumers referencing only the sdk jar naturally skip it), exposing the `SlotDriver`
   `@Bean`; and register the auto-configuration class's fully qualified name in
   `src/main/resources/META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports`.
   **No longer gate `enabled` via `@ConditionalOnProperty`** (enabled semantics have converged into
   the engine `CategoryEnablement`, see below).
5. **Tests**: plugin ITs depend test-scoped on `wxcount-common-test` (`ItInfraImages` — the shared
   container images of src/it) + `kailash-app` + `kailash-test`, with boot classes extending
   `KailashItApplication`; for black-box e2e organization see the plugin-development `testing.md`
   page of the docs-site.

**The enabled switch semantics (carried by CategoryEnablement; default false — everything ships
disabled)**: `kailash.plugin.<cat>.enabled` defaults to false (the env baseline); deployment stacks
enable what they need. Runtime hot switching via `POST /api/categories/{cat}/enable|disable`
(overrides persist — they survive restarts; without an override row the env baseline applies).
**The driver bean is always wired and the spec always registered** (enabled gates neither wiring,
registration, nor visibility) — enabled only gates the acquire precheck (disabled → 400
`SLOT-1008 CATEGORY_DISABLED`); **instance registration is not gated by enabled** (instances
register and stand by as soon as they start). Disabling with active slots → 409 `SLOT-1002`;
enable/disable of an unknown category → 404 `SLOT-1009`. **There is no master switch**.

**The chrome plugin configuration keys (`kailash.plugin.chrome.*`)**: `tunnel-host` (default
`kailash-tunnel` — the tunnel server's docker network name) is resolved **by the chrome container
inside its own docker network** (the engine only forwards it, never resolves it), so the tunnel
server must share the chrome instance's network (a single chrome network in this iteration); when
the slot spec carries a `proxyPort` the driver composes `socks5://<tunnel-host>:<proxyPort>` and
injects a per-context proxy through the relay (a reverse tunnel solving the browser container's
inability to reach the host's `127.0.0.1:*` loopback), or connects directly with empty parameters
when absent. `public-base-url` (default `http://localhost:18080`) is the public base of the slot's
CDP proxy, used by the driver when composing the slot endpoint
(`<public-base-url>/api/slots/{slotId}/cdp`) — when kailash is not on the local machine, configure
it to a consumer-reachable address. The hatchet plugin has no configuration keys of its own.

**The single wiring condition (engine presence gating)**: plugin driver wiring is gated only by
whether the engine is present (`@ConditionalOnClass(name =
"com.wxcount.kailash.engine.KailashEngineAutoConfiguration")`, in name-string form — the plugin
main has no compile-time engine dependency, the engine is test scope, the class form would not
compile). Engine-presence gating lets a Spring context that "consumes only the plugin DTO jar (no
engine)" naturally skip plugin wiring — consumers never need to exclude plugin auto-configs
manually. The kailash server / plugin ITs have the engine and wire normally.

**Deployment (the /plugins external mount)**: first-party drivers ship inside the `kailash-agent`
image (the engine image is driver-free); a third-party plugin's sdk jar + driver jar + its runtime
dependencies go into the deployment stack's `plugins/` directory (e.g. `deploy/full/plugins/`) with
the matching `./plugins:/plugins:ro` comment line in the compose file uncommented: full/standard
mount on `kailash-agent`, embedded mounts on `kailash`; restart the corresponding service to load.
Mounting on the full/standard engine container has no effect, because drivers execute on the
agent. PropertiesLauncher adds the external directory jars to the classpath via
`LOADER_PATH=/plugins`, discovered by auto-configuration. Drop a third-party plugin jar into that
directory and it loads. **Loading requires a restart** (no hot swap). At startup the agent/embedded
host runs a **three-phase reconciliation** — (1) contract reconciliation (code collisions / broken
contracts / name mismatches) (2) manifest version reconciliation (driver jar `Kailash-Sdk-Version`
major ≠ engine sdk major) (3) classpath version divergence detection (the same artifact in multiple
versions) — any failure fails startup.

## License

kailash is released under the **Business Source License 1.1** (BSL, source-available):

- **Self-use is free**: individuals and companies may download, modify and deploy (including in
  production); use within your own organization (including affiliated companies under common
  control) is allowed forever;
- **Offering it as a service requires an agreement**: providing kailash (original or modified) to
  third parties as a hosted, managed or embedded offering requires a commercial license from the
  author (contact qiangyt@wxcount.com);
- **Converts to true open source after four years**: each version automatically becomes MPL-2.0
  (an OSI-approved open source license) four years after its release date;
- **The six language clients stay MIT**: `kailash-client-{java,python,typescript,javascript,rust,go}`
  are not subject to the restrictions above and may be used freely.

See [LICENSE](LICENSE) for the full terms (the English text is authoritative).
