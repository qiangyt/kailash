---
tags: [plugin-dev]
---

# Testing Your Plugin

Four levels, from fast to thorough: plain unit tests for the driver class
(Level 1), contract ITs that drive the real `SlotDriver` through the sdk
harness against real containers (Level 2 — the driver author's fast feedback
loop), exactly one engine integration smoke per plugin through the full REST
chain (Level 3), and an optional black-box e2e suite (Level 4). The running
`demo` plugin is the reference suite to copy from — its IT sources live in
`plugins/kailash-plugin-demo/kailash-plugin-demo-driver/src/it/java` (and the
sdk spec/mapper tests beside them).

## The test dependency set

The driver pom carries the test dependencies (same set as every first-party
plugin):

```xml
<dependency>
  <groupId>com.wxcount</groupId>
  <artifactId>kailash-app</artifactId>
  <scope>test</scope>
</dependency>
<dependency>
  <groupId>com.wxcount</groupId>
  <artifactId>kailash-test</artifactId>
  <scope>test</scope>
</dependency>
<dependency>
  <groupId>com.wxcount</groupId>
  <artifactId>kailash-sdk</artifactId>
  <version>${kailash.version}</version>
  <classifier>tests</classifier>
  <scope>test</scope>
</dependency>
<dependency>
  <groupId>org.springframework.boot</groupId>
  <artifactId>spring-boot-starter-test</artifactId>
  <scope>test</scope>
</dependency>
<dependency>
  <groupId>org.testcontainers</groupId>
  <artifactId>testcontainers-junit-jupiter</artifactId>
  <scope>test</scope>
</dependency>
```

`kailash-app` at test scope puts the engine on the test classpath, which makes
your `@ConditionalOnClass` auto-configuration fire in tests exactly as it does
in production (compile time stays engine-free — the guard uses the class
[name string](spi-contract.md#spring-wiring)). `kailash-test` never depends on
the engine; it only hosts fixtures. The `kailash-sdk` entry with the `tests`
classifier is the **driver contract harness** — `DriverContractHarness`,
`DriverContractProfile`, `SequenceRecorder`, `TwoPhaseSequence`, and
`RecordingDriverConfiguration`, all in `com.wxcount.kailash.sdk.test.harness`
(Level 2 below). Pin it to the same kailash version as your other kailash
artifacts; a test jar's test-scope dependencies do not propagate, but JUnit
and Testcontainers are already covered by the entries above.

Both `kailash-test` and the `kailash-sdk` `tests` jar are published
artifacts, not local-only builds: every kailash release publishes them to
the public Maven repository. If your build cannot resolve them, configure
the repository as described in
[Maven Repository](../clients/maven-repository.md).

## Level 1: driver unit tests

A driver is a plain class — instantiate it directly. For the two engine-provided
collaborators, use the sdk's in-memory store and your own catalog:

- `InstanceCatalog` — a Mockito mock, or a tiny fixed-handle implementation
  returning the `InstanceHandle` your test built.
- `CredentialGroupStore` — `new InMemoryCredentialGroupStore()`.

The demo plugin's `DemoSlotDriverTest` (driver) and the sdk-module tests
(`DemoSlotSpecJsonTest` — the `@JsonTypeName` round-trip through the mapper —
plus spec/module tests) are the minimal-correct examples of each shape.

## Level 2: driver contract ITs with the sdk harness

Level 1 proves the pure branches; it cannot prove that the SQL actually lands
on a real server. Level 2 is the driver author's main feedback loop: a **plain
JUnit 5 class with zero Spring annotations** that starts a real infrastructure
container with Testcontainers and drives your driver through the exact
two-phase method sequence the engine uses — **no engine, no Spring context,
no meta DB, no REST**.

### The four layers

| Level | What runs | Has | Does not have | Location |
|---|---|---|---|---|
| 1 driver unit tests | the driver's pure logic branches | Mockito catalog, in-memory stores | containers, Spring, network | `src/test` (surefire) |
| 2 driver contract ITs | direct `SlotDriver` calls through the engine's two-phase sequence + data-plane assertions | real containers (Testcontainers), real credentials and permissions | engine, Spring context, meta DB, REST | `src/it` (failsafe) |
| 3 engine smoke | one class per driver through the real full chain | full chain: Spring context + meta DB + REST + real containers | — | `src/it` (failsafe) |
| 4 black-box e2e | a containerized whole stack over plain HTTP | the compose stack | — | optional, outside the Maven build |

The Level 2 / Level 3 boundary in one sentence: **Level 2 asks "does this
driver do the right thing with valid input"; Level 3 asks "is the whole chain
right once the engine wires the driver in"**. The practical rule: if the
assertion still holds with the engine replaced by request objects your test
assembles itself, it belongs in Level 2.

### What `run()` executes

`DriverContractHarness.run()` replays the engine's real call order (the three
engine call sites it mirrors are cited step by step in the harness javadoc) as
an eleven-step sequence, asserting the generic contract shape after every
step:

1. metadata — `categoryId` / `supportedVersions` / `requiresInstances` /
   `requiresAdminCredentials` / `maxCapacity` shape and profile consistency;
2. `pickResourceSlot` — idempotent pure function; never returns an occupied
   index;
3. `probeInstanceHealth` — up while the container is healthy (instanceless
   categories skip);
4. `acquire` — non-blank **final** `resourceName`, credential shape (the
   connection's field shape is category-owned; assert it in your
   `onProvisioned` hook against your connection subclass);
5. `provision` — a seed round (the `onProvisioned` hook fires) plus a
   null-payload round that must be a no-op;
6. read-only probes — `probeHealth` / `probeStats` / `probeLogs` per the
   profile;
7. `snapshot` — a non-blank ref, or `UnsupportedOperationException` when the
   profile declares it unsupported;
8. a post-snapshot data change (your `mutationSeed`) → the
   `restoreSameNamespace` admin/slot pair — call order pinned against
   `TwoPhaseSequence.RESTORE_SAME_PAIR`, then the `onRestored` hook (data
   really reset);
9. `acquireWithSnapshot` distribution — the four-step order pinned against
   `TwoPhaseSequence.ACQUIRE_WITH_SNAPSHOT_COMPOSITION`, then the
   `onProvisioned` hook (the new resource really contains the snapshot);
10. `deprovision` → the `onDeprovisioned` hook (resource really gone) → a
    second `deprovision` that must not throw (idempotence);
11. the poison-seed round — see *Failure cleanup is the engine's abort leg*
    below.

A failed assertion does not abort the run: every failure is recorded with its
step name and root cause, and the acceptance check is simply:

```java
assertThat(report.failures()).as(report.toString()).isEmpty();
```

### Declaring capabilities: `DriverContractProfile`

The profile tells the harness what your driver supports, so it can both trim
the sequence and **assert the unsupported paths throw
`UnsupportedOperationException`** — a legitimate contract form that the engine
translates into a 501:

| Declaration | Default | Meaning |
|---|---|---|
| `snapshot(boolean)` | `false` | snapshot + restore support; `false` asserts `snapshot` throws UOE and trims the steps that consume a ref |
| `templateDistribution(boolean)` | `false` | cross-namespace template distribution (`acquireWithSnapshot`); `false` asserts it throws UOE (requires `snapshot = true`) |
| `logs(LogsSupport)` | `UNSUPPORTED` | log probe shape: `PAGED` real entries / `EMPTY_PAGE` always-empty page / `UNSUPPORTED` throws UOE |
| `statsFailure(StatsFailureStyle)` | `EITHER` | `probeStats` failure style: `SENTINEL` (docCount −1) / `THROW` / `EITHER` (only the success shape is asserted) |
| `instanceless(boolean)` | `false` | no instance concept (demo shape): pass a `null` handle; `requiresInstances()` must then be false |
| `credentialsNullable(boolean)` | `false` | `acquire` may return null credentials (unauthenticated resource) |

Defaults are deliberately conservative: anything left at "unsupported"
triggers the corresponding UOE assertion, so declare capabilities truthfully.

### A full contract IT

Modeled on the pg plugin's `PgDriverContractIT` (the reference
implementation), written against a fictional `yourcat` category:

```java
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class YourCatDriverContractIT {

  private SharedYourCatContainer cat;   // your Testcontainers fixture
  private InstanceHandle instance;
  private YourCatSlotDriver driver;

  @BeforeAll
  void setUp() {
    cat = SharedYourCatContainer.getInstance();
    cat.start();
    instance = new InstanceHandle(
        "it-yourcat", "yourcat", "1",               // name, category, version
        cat.getEndpoint(), null,                    // endpoint, managementUrl
        new SlotCredentials("admin", "admin-password", null), Map.of());
    driver = new YourCatSlotDriver(fixedCatalog(), new InMemoryCredentialGroupStore());
  }

  @Test
  void fullContractSequence() {
    DriverContractProfile profile = DriverContractProfile.builder()
        .snapshot(true)
        .templateDistribution(true)
        .logs(DriverContractProfile.LogsSupport.EMPTY_PAGE)
        .statsFailure(DriverContractProfile.StatsFailureStyle.THROW)
        .instanceless(false)
        .credentialsNullable(false)
        .build();

    DriverContractReport report = DriverContractHarness.builder()
        .driver(driver)                       // direct call — no engine, no Spring
        .catalog(fixedCatalog())              // fixed-handle catalog (or a Mockito mock)
        .instance(instance)                   // null for instanceless categories
        .profile(profile)
        .specModule(new YourCatSpecModule())  // spec translation, like the engine assembler
        .specFactory(n -> new YourCatSlotSpec(    // n: 1 main, 2 distribution, 3 poison round
            "harness" + n, new YourCatSeedSpec(List.of("CREATE TABLE t (id INT)"))))
        .mutationSeed(n -> new YourCatSeedSpec(List.of("INSERT INTO t VALUES (2)")))
        .poisonSeed(n -> new YourCatSeedSpec(List.of("INSERT INTO missing VALUES (1)")))
        .onProvisioned((slotId, out) ->
            assertThat(rowCount(out.resourceName())).isEqualTo(1))
        .onRestored((slotId, out) ->
            assertThat(rowCount(out.resourceName())).isEqualTo(1))     // mutation rolled back
        .onDeprovisioned((slotId, out) ->
            assertThat(resourceExists(out.resourceName())).isFalse())  // resource really gone
        .build()
        .run();

    assertThat(report.failures()).as(report.toString()).isEmpty();
  }
}
```

Hook signatures are `(slotId, AcquireResult)` — the harness lives in the sdk
and must not depend on any infrastructure client library, so **the data-plane
connection is yours**: open it inside the hook's closure (or the fixture) and
assert what the real server contains. `rowCount` / `resourceExists` above are
plain test-side helpers over your own client.

### Containers come from the test side

The harness never starts or manages containers — it only receives the
`InstanceHandle` your fixture built. Start the container with Testcontainers
yourself, hand the endpoint and admin credentials to the harness, and let
Testcontainers own the lifecycle. First-party plugins reuse `Shared*Container`
fixtures whose image tags come from a shared digest-pinning mechanism rather
than hardcoded registry references — same principle for yours.

### Failure cleanup is the engine's abort leg

When `provision` fails mid-acquire, the engine orchestrates the cleanup: its
acquire-abort leg deprovisions the half-built shell and drops the meta row.
The driver's provision step runs with slot credentials only and **cannot tear
down admin-scope resources itself** — do not implement self-cleanup inside
`provision`. Step 11 replays exactly that orchestration: acquire a shell →
provision with your `poisonSeed` (guaranteed to fail) → the provision throws
→ deprovision → the `onDeprovisioned` hook asserts **zero residue**. A driver
that leaves half-built resources behind fails the contract here.

Run it like any IT (always `test-compile` first — failsafe does not
recompile):

```bash
./mvnw test-compile failsafe:integration-test -pl :kailash-plugin-yourcat-driver \
  -Dit.test=YourCatDriverContractIT failsafe:verify
```

## Level 3: engine integration smoke tests

Each driver keeps **exactly one** smoke class — the `<Cat>SlotLifecycleIT`
shape — that boots the real full chain and pins only what Level 2 cannot see:

- assembly and discovery: the auto-configuration fires, the category survives
  startup reconciliation;
- the engine's handling of driver return values: resource-name write-back,
  endpoint fallback, the slot state machine, REST status-code semantics;
- failure orchestration: the acquire abort leg leaves zero meta rows and zero
  infrastructure residue;
- cleanup timing: sweeper and timeout reclaim;
- engine-side persistence (credential-group counters, snapshot files) and
  log redaction.

Contract behavior — name shapes, permission boundaries, snapshot fidelity,
deprovision idempotence — lives in
[Level 2](#level-2-driver-contract-its-with-the-sdk-harness); a smoke class
does not retest it.

The mechanics are the `kailash-test` fixtures: extend
`AbstractKailashRestIT` — it boots the **full engine on a random port with
your plugin auto-discovered** (same classpath auto-configuration as
production), injects a `TestRestTemplate`, and manages the SQLite meta DB for
isolation. A smoke IT reads exactly like the demo's `DemoSlotLifecycleIT`:

```java
class YourCatSlotLifecycleIT extends AbstractKailashRestIT {

  @Test
  void fullLifecycle() {
    YourCatSlotSpec spec = new YourCatSlotSpec(/* ... */);
    spec.setCallerApp("yourplugin-it");
    spec.setCallerRun("lifecycle-" + System.currentTimeMillis());
    spec.setTimeoutSeconds(600);

    ResponseEntity<Slot> resp =
        rest.postForEntity("/api/slots", new AcquireRequest(spec), Slot.class);

    assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.OK);
    Slot slot = resp.getBody();
    assertThat(slot.status()).isEqualTo(SlotStatus.PROVISIONED);
    // ... probe → snapshot → restore → release, all over real HTTP
  }
}
```

What the base class does for you:

- **`rest`** — a `TestRestTemplate` bound to the running server, authenticated
  as a per-suite user; `rootRest()` for ROOT-only endpoints (instance
  registration, enable/disable, user management).
- **`enableAllCategories()`** (`@BeforeEach`) — flips every category to enabled
  so lifecycle tests don't fight the disabled-by-default baseline.
- **`resetMetaDb()`** (`@AfterEach`) — clears the meta tables between tests
  (slots, snapshots, enablement overrides, credential groups, tokens,
  non-root users, audit events; the root user and instance
  registrations survive).
- Meta DB is a real SQLite file with Flyway + JPA — the full persistence path
  runs, not an in-memory fake.

### Pinning the engine's call order

`@Import(RecordingDriverConfiguration.class)` wraps every `SlotDriver` bean
in the test context with a recording proxy — a `BeanPostProcessor` wraps the
bean **in place** (the engine collects drivers by list injection, so an extra
or primary bean would break startup). Inject the driver **by interface** —
the proxy only implements `SlotDriver` — then, after a REST lifecycle, filter
the recording by slot id and compare it against the same
`TwoPhaseSequence` constants the harness uses:

```java
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@Import(RecordingDriverConfiguration.class)
class YourCatSlotLifecycleIT extends AbstractKailashRestIT {

  @Autowired private SlotDriver driver;   // by interface: the bean is a proxy
  @Autowired private RecordingDriverConfiguration.RecordingDriverPostProcessor recorders;

  @Test
  void fullChain_callSequenceMatchesHarness() {
    // ... acquire → provision → release over real HTTP ...
    SequenceRecorder recorder = recorders.recorderOf("yourcat").orElseThrow();
    assertThat(recorder.callNamesForSlot(slotId))
        .containsExactlyElementsOf(TwoPhaseSequence.ACQUIRE_PROVISION);
  }
}
```

Background calls without a slot id (instance health probes, sweeper
deprovisions) never survive the filter. If the engine ever changes its call
order, this smoke goes red while the harness still passes — both layers pin
the same constants, so a drift cannot hide.

The demo module additionally carries engine-level regression suites
(concurrency, ownership isolation, TTL cleanup, hot-switch, spec column
flush) on its zero-container driver — engine semantics, not driver contract.
Copy that pattern when you want engine regression without containers, and
keep it out of your driver's smoke class.

## Instance-backed plugins: registering instances in tests

Pool-backed plugins need a registered instance before `acquire`. The REST IT
base boots the engine with the **embedded agent**; register through it — the
`embeddedAgent()` helper on `AbstractKailashRestIT` — in a `@BeforeEach`
(idempotent upsert; `resetMetaDb()` does not clear instance registrations, so
the fixed-name re-registration never trips the active-slots 409):

```java
@BeforeEach
void registerInstance() {
  embeddedAgent().register(
      "yourcat", "yourcat-1",
      KailashInstanceFixtures.registration(
          "16.4",                                         // version (must match the reported supportedVersions list)
          "jdbc:postgresql://localhost:5432/warehouse",   // endpoint
          new SlotCredentials("admin", "<admin-password>", null),
          20));                                           // capacity
}

@AfterAll
void deregisterInstance() {
  embeddedAgent().deregister("yourcat", "yourcat-1");     // teardown; tolerates 404/409
}
```

`registration(...)` covers the common shape; construct an
`InstanceRegistration` directly when you need `managementUrl` or `attributes`.
(The registration REST surface is retired — `KailashInstanceFixtures`'s
direct-JDBC helpers remain for white-box engine ITs that do not boot the
agent.)

The real infrastructure behind the registered endpoint is an IT fixture concern
— first-party plugins start throwaway containers with Testcontainers inside
`src/it` and register their address. That is the intended shape: **drivers
never start containers in production code; the test layer does.**

For a zero-container first cut, demo's `instance-mode` shows the other
direction: flip your instanceless driver into pool-backed mode in tests to
exercise placement, capacity, and health gating without any real infrastructure.

## Level 4: black-box e2e

A black-box e2e suite is optional infrastructure for plugin authors (not part
of the Maven build): every first-party plugin except `hatchet` ships one that
drives a containerized kailash stack over plain HTTP. Copy it when you want a
deployment-shaped check on top of the ITs.

## Command cheat sheet

```bash
# unit tests (driver + sdk modules)
./mvnw test -pl plugins/kailash-plugin-yourcat/kailash-plugin-yourcat-driver,plugins/kailash-plugin-yourcat/kailash-plugin-yourcat-sdk

# driver contract IT (Level 2 — direct driver calls through the harness, no engine)
./mvnw test-compile failsafe:integration-test -pl :kailash-plugin-yourcat-driver \
  -Dit.test=YourCatDriverContractIT failsafe:verify

# engine integration smoke (Level 3 — full chain over REST; test-compile first, failsafe does not recompile)
./mvnw test-compile failsafe:integration-test -pl plugins/kailash-plugin-yourcat/kailash-plugin-yourcat-driver \
  -Dit.test=YourSlotLifecycleIT failsafe:verify
```

ITs need the `kailash-app`/`kailash-test` artifacts (and `kailash-sdk`'s test
jar for the harness) in the local Maven repository — run `./mvnw install
-DskipTests` for those modules once after cloning.
