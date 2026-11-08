---
tags: [plugin-dev]
---

# SPI Contract

The contracts your two jars implement, method by method: the `SpecModule`
report and translators in the sdk jar, the `SlotDriver` in the driver jar, and
the conventions for consuming registered instances. Module layout lives in
[Anatomy](anatomy.md); how the jars are governed and loaded lives in
[Packaging & Loading](packaging-loading.md).

Two SPI surfaces, two discovery channels — they are deliberately different:

| Surface | Jar | Discovered via | Registers |
|---|---|---|---|
| `SpecModule` | sdk | `ServiceLoader` (`META-INF/services/...`) | spec classes + translators + docs |
| `SlotDriver` bean | driver | Spring Boot auto-configuration (`AutoConfiguration.imports`) | behavior |

## The two-phase request model

The engine never hands your driver the raw consumer spec. It splits every
operation into two request types so that **admin credentials and consumer
content can never appear in the same method** — a wrong direction is a compile
error, not a review finding:

- `ShellRequest` = **admin credentials** (it carries the resolved
  `InstanceHandle`) — used by phase-one shell work: `acquire`,
  `deprovision`, `snapshot`, `restoreSameNamespace(ShellRequest, ref)`,
  `probeLogs`.
  Its `ShellSpec spec` field carries shell parameters only
  (`precreateResource`/`requestedCredentials`/`version`/category-specific
  options) — there is no field that could carry SQL, JSON documents, or other
  consumer content.
- `SeedRequest` + `SeedPayload` = **slot credentials + consumer content** —
  used by phase-two work: `provision(SeedRequest, SeedPayload)` and
  `restoreSameNamespace(SeedRequest, ref)`. Content runs as the slot
  credentials. The request also carries `instance` — the full instance handle
  the engine backfills; it exists so drivers that install cluster-global
  objects on the consumer's behalf (e.g. the Elasticsearch index templates)
  can do so over the admin channel. Drivers with no such step must not touch
  it.

The naming rule: if a method takes `ShellRequest`, it runs as the instance
admin; if it takes `SeedRequest`, it runs as the slot's own user.

## DTOs: `SlotSpec` / `SeedSpec`

```java
@JsonTypeName("yourcat")               // single source of the discriminator —
                                       // engine registration and consumer
                                       // spec.category both read it from here
public class YourSlotSpec extends SlotSpec {

  @Override public String category() { return "yourcat"; }

  @Override public String resourceName(String slotId) {
    return "yourcat-" + slotId;        // initial resource name; acquire may
  }                                    // override via AcquireResult.resourceName

  // your parameter fields (with getters Jackson can see) + seed sub-spec:
  @Override public YourSeedSpec seed() { return seed; }   // null = no seed
}

@JsonTypeName("yourcat")               // the seed discriminator may share the
public class YourSeedSpec extends SeedSpec {   // slot's name (defaultImpl)
  // your seed fields (e.g. seedSql / entries / documents)
}
```

The `SlotSpec` base class already carries the common fields every consumer can
set — your driver decides per field whether to support it (**unsupported
non-null values must fail fast with 400, never be silently ignored**):

- `requestedCredentials` — join a credential group (optional; see
  [Credential Groups](../guides/credential-groups.md)).
- `precreateResource` — tri-state (`null` = driver default, `true`/`false` =
  consumer override); only meaningful for drivers with a materializable primary
  resource.
- `version` — requested resource version, validated against
  `supportedVersions()` and used as a placement filter
  ([versions](#capability-declarations)).
- `timeoutSeconds` (required), `callerApp`, `callerRun` — audit metadata the
  consumer must fill in; you never read them in the driver.
- `seed()` — the seed sub-spec; `null` means the category has no seed.

## The `SpecModule` report

`SpecModule` is pure metadata — "category → spec classes" plus the translation
entry points — with zero container dependencies. The engine discovers it
through **ServiceLoader** and this is the **only** channel: the old
`@Bean SpecModule` wiring was removed; a SpecModule that is not in the
services file does not exist.

```java
public class YourSpecModule implements SpecModule {

  @Override public Class<? extends SlotSpec> slotSpecType() { return YourSlotSpec.class; }

  @Override public Class<? extends SeedSpec> seedSpecType() { return YourSeedSpec.class; }

  @Override public ShellSpec toShellSpec(SlotSpec spec) {
    // consumer spec → phase-one shell parameters; reject illegal identifiers
    // here (fail-fast at translation time — they never reach the driver)
    return YourSpecTranslator.toShellSpec((YourSlotSpec) spec);
  }

  @Override public SeedPayload toSeedPayload(SlotSpec spec) {
    return YourSpecTranslator.toSeedPayload((YourSlotSpec) spec);  // null = no content
  }

  @Override public String description() { /* one-liner: what this resource is, when to use it */ }
  @Override public String usage()      { /* copy-paste acquire JSON + how to use the credentials */ }
}
```

Registration file inside the **sdk** jar —
`src/main/resources/META-INF/services/com.wxcount.kailash.sdk.spi.SpecModule`,
one fully-qualified class name per line:

```text
com.example.yourplugin.YourSpecModule
```

Contract notes:

- The discriminator name is **not** declared in the SpecModule — the single
  source is the `@JsonTypeName` annotation on the DTO class. The engine builds
  the "discriminator → class" mapping from the annotations when registering
  your classes with the JSON mapper.
- `seedSpecType()` defaults to `null` — categories without seeds (hatchet,
  chrome) keep the default.
- `toSeedPayload(SlotSpec, SeedSpec)` is a second translation entry for the
  standalone provision endpoint: data comes from the request body seed, the
  structural base from the slot's persisted spec. Default `null`; only
  override it if your provision is driven by both.
- `description()` / `usage()` feed the category detail endpoint and the
  `describe_category` MCP tool.

## The `SlotDriver` contract

```java
public class YourSlotDriver implements SlotDriver {

  // --- identity & capacity -------------------------------------------------
  @Override public String categoryId() { return "yourcat"; }   // must equal @JsonTypeName
  @Override public int maxCapacity()   { return 50; }          // per-instance capacity ceiling
  @Override public List<String> supportedVersions() { return List.of(); }  // no version concept

  // --- capability declarations (all abstract — no defaults) --
  @Override public boolean requiresInstances() { return true; }
  @Override public boolean requiresAdminCredentials() { return true; }
  @Override public OptionalInt pickResourceSlot(Collection<String> names) { return OptionalInt.empty(); }
  @Override public InstanceHealth probeInstanceHealth(InstanceHandle h) {
    return InstanceTcpProbe.probe(h.endpoint(), 2000);   // plain TCP probe
  }

  // --- lifecycle (phase 1: admin) ------------------------------------------
  @Override public AcquireResult acquire(ShellRequest req) { ... }
  @Override public AcquireResult acquireWithSnapshot(
      ShellRequest req, SeedPayload payload, String snapshotRef) {
    return SlotDrivers.acquireWithSnapshotComposition(this, req, payload, snapshotRef);
  }
  @Override public void deprovision(ShellRequest req) { ... }
  @Override public String snapshot(ShellRequest req) { ... }

  // --- lifecycle (phase 2: slot credentials) --------------------------------
  @Override public void provision(SeedRequest req, SeedPayload payload) { ... }

  // --- snapshot restore: same = rollback, cross = template distribution ------
  @Override public void restoreSameNamespace(ShellRequest req, String snapshotRef) { ... }  // admin step
  @Override public void restoreSameNamespace(SeedRequest req, String snapshotRef) {
    // empty = this category's rollback has no slot step
  }
  @Override public void restoreCrossNamespace(ShellRequest req, String snapshotRef) { ... } // admin step
  @Override public void restoreCrossNamespace(SeedRequest req, String snapshotRef) { ... }  // slot step

  // --- probes ----------------------------------------------------------------
  @Override public ProbeResult.HealthProbe probeHealth(Slot slot) { ... }
  @Override public ProbeResult.LogsProbe probeLogs(ShellRequest req, int page, int size, String query) { ... }
  @Override public ProbeResult.StatsProbe probeStats(Slot slot) { ... }
}
```

That is the full contract surface: 19 methods, **no defaults**. Every method is
abstract — "this category has no such step" is
declared with an explicit empty method body (plus a comment saying so), never
a silent inherited no-op. Each method is covered below.

### `categoryId()` and `maxCapacity()`

- **`categoryId()` must equal the DTO's `@JsonTypeName`** — otherwise startup
  reconciliation fails fast on the name mismatch
  ([reconciliation](packaging-loading.md#startup-reconciliation)).
- **`maxCapacity()`** is the ceiling for the `capacity` each instance declares
  at registration (`1 ≤ capacity ≤ maxCapacity()`, engine-validated). Different
  instances may declare different values (pg-1 reports 50, pg-2 reports 20) and
  placement counts against each instance's own declaration. First-party drivers
  expose it as a plugin property (env `KAILASH_PLUGIN_<CAT>_MAX_CAPACITY`,
  default = the original hard-coded value); redis is fixed at 16 (the database
  count) and demo at 1 — neither is configurable.

### `acquire(ShellRequest)` — create the shell

Phase one, running as the instance admin: drop any stale resource with the same
name, create the empty resource shell (index/schema/database/bucket/vhost), and
create the slot's credentials (role/user/policy). Consumer content is not in
scope — that is `provision`'s job.

```java
@Override
public AcquireResult acquire(ShellRequest req) {
  // req.slotId() / req.resourceName()  — placeholder resource name (from YourSlotSpec.resourceName)
  // req.spec()                          — ShellSpec (precreateResource, requestedCredentials, version, ...)
  // req.instance()                      — InstanceHandle: endpoint + adminCredentials (engine-resolved)
  ...
  return new AcquireResult(credentials, finalResourceName);  // two-arg: engine fills both endpoints
}
```

**`AcquireResult`** has five fields: `credentials` / `resourceName` /
`endpoint` / `managementUrl` / `channelPrefix`. The SPI has no
`endpoint()`/`managementUrl()` methods — write-back happens here. Engine
assembly precedence: **driver-written values win; otherwise the placed
registered instance's values are used.**

- Two-arg constructor (`credentials`, `resourceName`) — the standard form for
  instance-pool drivers; both endpoints come from the registration, zero
  duplication.
- Four-arg constructor adds both endpoints — for instanceless drivers (no
  registration to fall back on: **you must self-write the endpoint**, e.g.
  demo's `demo://in-memory`) and drivers that derive endpoints beyond the
  registration.
- `channelPrefix` — only redis-like drivers write it back (the relay channel
  prefix); leave `null` otherwise.

**Failure self-cleanup contract**: before throwing, tear down every
half-built resource this call already created in the infrastructure. The
engine's transaction rollback can only undo the meta DB row — the infra-side
side effects are closed out by this contract. On a thrown exception the engine
writes back nothing.

### `acquireWithSnapshot` — template distribution

When an acquire request carries a `snapshotId`, the engine calls

```java
AcquireResult acquireWithSnapshot(ShellRequest req, SeedPayload payload, String snapshotRef)
```

instead of plain `acquire`. The standard implementation is a one-line
delegation to the sdk helper
`SlotDrivers.acquireWithSnapshotComposition(this, req, payload, snapshotRef)`,
which composes your other methods — **acquire the shell →
`restoreCrossNamespace(ShellRequest, ref)` (distribution admin step) →
`restoreCrossNamespace(SeedRequest, ref)` (distribution slot step) →
`provision(...)` if seed content is present** (fixed order: snapshot as the
base, seed as the increment). Any failure tears the shell down via
`deprovision` before rethrowing. Distribution targets a **freshly created
empty resource** — the structure is rebuilt from the snapshot payload by the
cross steps; the rollback (same-namespace) methods are not called on this
path. A driver that can clone in one step (an LVM-style volume clone)
implements the method directly instead of delegating.

### `provision(SeedRequest, SeedPayload)` — deliver content

Phase two, running as **the slot's own credentials** (`req.slotCredentials()` +
`req.endpoint()`): create structures if the payload carries them (idempotent)
and load the seed. `payload == null` is a no-op (the translator decided there
was nothing to do).

Call-count contract (engine-guaranteed): **at most once per slot**, reachable
only through three mutually exclusive paths —

1. inline after `acquire`, when the acquire request carried a non-empty seed;
2. the provision endpoint, called by the consumer while the slot is
   `ALLOCATED` (after that the slot is `PROVISIONED`; a repeat call is rejected
   engine-side with 409 `SLOT_STATE_CONFLICT` and never reaches you);
3. inline after the snapshot restore inside `acquireWithSnapshot`.

### `deprovision(ShellRequest)` — teardown, must be idempotent

Called on release, timeout reclaim, sweeper reconciliation, and provision
failure cleanup. Remove what the slot occupied: most categories drop the
resource itself (schema/database/index/bucket/tenant/browser context);
slotted categories only clear the data and keep the slot reusable (redis
`FLUSHDB`).

**Idempotency contract**: a repeat call against an already-removed or
never-created resource must succeed as a no-op — the engine's failure retries
and the sweeper reconciliation loop will call this repeatedly for slots stuck
in `RELEASING`.

### `snapshot` and the restore pairs

- `snapshot(ShellRequest)` — admin, **pure read**. Returns a snapshot
  reference string; the engine persists it on the snapshot row. On restore the
  engine passes that same string back as `snapshotRef` — the value you receive
  in either restore pair is exactly what `snapshot` returned. A category that
  deliberately does not support snapshots (chrome) throws
  `UnsupportedOperationException` — that is a legitimate contract form, not an
  error.
- Rollback and template distribution are **two separate method pairs**, each
  with an admin step and a slot step:
  - `restoreSameNamespace(ShellRequest, snapshotRef)` — the rollback **admin
    step**: reset the data plane of the slot's own resource with hard-coded
    commands (`TRUNCATE`/`FLUSHDB`/...). No admin step in your category → an
    explicit empty body with a comment.
  - `restoreSameNamespace(SeedRequest, snapshotRef)` — the rollback **slot
    step**: rebuild structures and reload data using the slot credentials.
    Structure definitions come from the snapshot payload itself
    (self-contained). No slot step → an explicit empty body with a comment.
    The engine always calls the admin step first, then the slot step.
  - `restoreCrossNamespace(ShellRequest, snapshotRef)` /
    `restoreCrossNamespace(SeedRequest, snapshotRef)` — the **distribution**
    steps, called only from `acquireWithSnapshot` (see above): fill a freshly
    created empty resource, structure rebuilt from the snapshot payload. A
    category that does not support template distribution (by design, like
    chrome/hatchet — or because support has not landed) throws
    `UnsupportedOperationException`; the engine translates it into a clear
    501 `SLOT-1020` response, so "unsupported" is never disguised as an
    internal error.

### The three probes

All three are read-only, invoked on demand through the probe endpoints.

- `probeHealth(Slot)` — two failure tiers with different meanings: an
  infrastructure-side failure (unreachable, command error) returns an
  **unhealthy result and does not throw**; a slot whose instance cannot be
  resolved **must propagate `IllegalStateException`** (the engine handles it as
  a broken slot — swallowing it into "unhealthy" disguises operational damage
  as a normal health state).
- `probeLogs(ShellRequest, page, size, query)` — paged, filterable logs. Most
  first-party implementations return empty or bounded pages; a category
  without logs (chrome) throws `UnsupportedOperationException`.
- `probeStats(Slot)` — document count / size / extra stats. Two error styles
  exist: the sentinel style returns `docCount = -1` etc. on failure; the throwing style
  propagates. Exception-resolution failures (`IllegalStateException`) propagate
  in both styles.

### Capability declarations (all abstract) { #capability-declarations }

The five methods below have no interface defaults; every driver implements all
of them explicitly. The values
a minimal implementation returns are listed so you know what to declare — return
those values unless your category genuinely differs:

- **`supportedVersions()`** — the resource version
  patterns you support, e.g. `List.of("8.*", "9.*")`. Empty list = the category
  has no version concept (instances must register with a null version, specs
  must not set one). Matching is exact or `N.*` prefix (`"8.*"` matches
  `"8.4"` but not bare `"8"`). The engine validates every acquire's
  `spec.version` against this list (400 on mismatch) and placement filters
  candidate instances by it — one category can serve several versions through
  the pool (mysql-8 / mysql-9) without the driver forking internally. An
  acquire whose spec carries no `version` is eligible for every instance. The
  categories endpoint exposes this list.
- **`requiresInstances()`** — return `false` only for
  instanceless categories. Purely in-memory categories (demo) return `false`:
  the engine skips placement entirely (`slot.instance()` is always `null`) and
  your `AcquireResult` **must self-write the endpoint**.
- **`requiresAdminCredentials()`** — return `false` only if you accept
  unauthenticated instances (redis without a
  password, demo in instance-mode): registering with `adminCredentials = null`
  becomes legal and your driver treats `null` as "no auth".
- **`pickResourceSlot(Collection<String> existingResourceNames)`** — pure
  function, called inside the engine transaction with the
  resource names already taken on that instance. Return an `OptionalInt`
  naming the free slot to allocate (redis: the db index);
  `OptionalInt.empty()` = your resources are not slotted and names are derived
  randomly.
- **`probeInstanceHealth(InstanceHandle)`** — instance-level health, consumed
  by the registration validation chain and the instances list. Implement your
  driver's real connection path when the endpoint is a URL form (JDBC URL,
  `redis://`) or when "port open" is not "service ready" (precedents: ES
  `GET _cluster/health`, PG `SELECT 1`, redis `PING`). Plain port instances
  use the sdk helper `InstanceTcpProbe.probe(endpoint, 2000)` (the body of the
  former default). This is a different probe from the slot-level
  `probeHealth(Slot)` — instance granularity, not resource granularity.
  Reuse a per-instance cached connection inside the probe rather than dialing
  fresh each time (rebuilding per probe is how connection leaks happen).

CDP relay rewrite policy is no longer declared on `SlotDriver` —
`SlotDriver#cdpRelayHooks()` has been removed. Browser-automation categories
register their rewrite policy through a `CdpRelayHooksProvider` ServiceLoader
registration file inside the **sdk** jar:
`src/main/resources/META-INF/services/com.wxcount.kailash.sdk.relay.CdpRelayHooksProvider`
(implement `category()` / `hooks()`). Categories without a registration get
501 from the relay websocket endpoint; the chrome sdk holds the only
first-party registration (`ChromeCdpRelayHooksProvider`).

## Consuming registered instances

The instance pool is the boundary between drivers and infrastructure:
**instances are stood up and registered by the deployment side; drivers only
consume them.** A plugin jar contains no container lifecycle code at all.

Engine-side semantics you rely on (you don't implement them):

- **Registration**: ROOT `PUT /api/categories/{cat}/instances/{name}` with
  `{ "endpoint": "...", "managementUrl": "...", "adminCredentials": {...},
  "capacity": 20, "version": "8.4", "attributes": {...} }` — same-name
  re-registration upserts idempotently. Validation chain: category exists →
  instanceless categories reject registration → admin-credential completeness
  (`requiresAdminCredentials()`) → version matches `supportedVersions()` →
  `1 ≤ capacity ≤ maxCapacity()` → version changes rejected while active slots
  exist. See
  [Instances & Enablement](../administration/instances-and-enablement.md).
- **Placement** (on acquire, before your `acquire` runs): snapshot-source
  pinning first (an acquire carrying `snapshotId` places on the instance the
  snapshot was taken on — unregistered → 404 `INSTANCE_NOT_FOUND`, unhealthy
  → 400 `INSTANCE_UNREACHABLE`, never placed elsewhere) → credential-group
  affinity → healthy filter → version filter → fewest active slots. No
  healthy eligible instance → 503 `NO_AVAILABLE_INSTANCE`, no slot row left
  behind. The result is bound to the slot and every subsequent operation routes
  to that instance. Details:
  [Instances & Placement](../concepts/instances-placement.md).

Driver-side conventions:

1. **Lifecycle methods already carry the resolved instance.** Every
   `ShellRequest` arrives with `req.instance()` — the full `InstanceHandle`
   (name/category/version/endpoint/managementUrl/**adminCredentials**/
   attributes) the engine resolved from the slot's bound instance. Build your
   client from `endpoint` + `adminCredentials`; the handle exists only inside
   the server process and never enters outbound payloads.
2. **`slot.instance()` is the sanitized descriptor, not a connection target.**
   `InstanceDescriptor` has twelve fields (name/category/version/endpoint/
   managementUrl/healthy/activeSlots/capacity plus the read-only ownership
   fields origin/agentId/tenantId/site) and **no credentials** — use it
   for names and display only. In the slot's outbound view `healthy` is a
   fixed placeholder `true`, `activeSlots` a fixed `0`, and the four
   ownership fields are `null`; live values belong
   to the instances list endpoint.
3. **Slot-level probes resolve through `InstanceCatalog`.** `probeHealth(Slot)`
   and `probeStats(Slot)` receive the sanitized `Slot`, so they resolve the
   real handle themselves: `catalog.require(category, slot.instance().name())`.
   The engine provides the `InstanceCatalog` bean — inject it in your
   auto-configuration. **No fallback**: an unregistered instance (registration
   deleted) makes `require` throw `IllegalStateException`, the engine marks the
   slot `FAILED` for manual retry, nothing is silently skipped. `find` is the
   `Optional` variant; `list(category)` enumerates all registrations of a
   category (for "resolve the single management-plane instance" scenarios such
   as the hatchet admin endpoint).
4. **Credential groups are keyed in three dimensions.** `CredentialGroupStore`
   keys on `(category, instanceName, username)` — the same group name on
   different instances is a *different* group. Build a per-instance registry:
   `new CredentialGroupRegistry(category, instanceName, store)` (store = the
   engine's production store implementation in production,
   `InMemoryCredentialGroupStore` in unit tests). Never build a singleton
   registry — group-affinity placement queries "which instances currently hold
   this group name" across all three dimensions, and a singleton would mix
   groups across instances. `joinGroup` creates or reuses the group's credentials,
   `confirmJoin` seals the join once your driver has actually created the
   account (two-phase), `leaveGroup` removes when the member count reaches
   zero, and `abandonGroup` rolls back a failed creation. Semantics: [Credential Groups](../guides/credential-groups.md).
5. **Cache clients by the `InstanceHandle` record itself**, not by name. The
   record is a value type over all fields (its compact constructor normalizes
   `attributes = null` to an empty map), so handles built anywhere are equal.
   Re-registering the same name with a new endpoint/credential produces a new
   handle → a new key → the cache rebuilds itself. If you cache by name, a
   stale client keeps serving after re-registration — health probes lie and
   live slots keep hitting the old connection until restart. Size pools with
   `minimumIdle = 0` and a short `idleTimeout` (first-party plugins use 60 s)
   so rotated-out entries actually release connections.

## Spring wiring

The driver bean is wired through Spring Boot auto-configuration (**not**
ServiceLoader — ServiceLoader is only for SpecModule):

```java
@AutoConfiguration
@ConditionalOnClass(name = "com.wxcount.kailash.engine.KailashEngineAutoConfiguration")
public class YourPluginAutoConfiguration {

  @Bean
  YourSlotDriver yourSlotDriver(InstanceCatalog catalog /*, CredentialGroupStore store */) {
    return new YourSlotDriver(catalog);
  }
}
```

Registration file inside the **driver** jar —
`src/main/resources/META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports`:

```text
com.example.yourplugin.driver.YourPluginAutoConfiguration
```

- The `@ConditionalOnClass` guard uses the engine class **name string** (the
  driver jar has no compile-time engine dependency): consumers that only pull
  your sdk jar skip the auto-configuration naturally and need no exclusions.
- Don't annotate the driver `@Component` — expose it as a `@Bean`; the engine's
  driver collector injects `List<SlotDriver>` and gathers every
  driver bean. **A duplicate category id (two drivers with the same
  `categoryId`) fails fast at startup.**
- The `InstanceCatalog` / `CredentialGroupStore` beans are provided by the
  engine when it is present — no extra wiring needed.

**Outside the engine** (unit tests, embedding): a driver only depends on
`kailash-sdk` — both of the above are sdk contracts and the engine merely
provides production implementations. `new YourSlotDriver(...)` in your own
tests takes your own catalog (a Mockito mock, or a fixed-handle
`InstanceCatalog`) and an `InMemoryCredentialGroupStore`. See
[Testing Your Plugin](testing.md) for the full test setup.
