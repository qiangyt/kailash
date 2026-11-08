---
tags: [plugin-dev]
---

# Testing Your Plugin

How to test a plugin at both levels: plain unit tests for the driver class,
and full REST integration tests that boot the real engine plus your plugin via
the `kailash-test` fixture artifact. The running `demo` plugin is the reference
suite to copy from — its IT sources live in
`plugins/kailash-plugin-demo/kailash-plugin-demo-driver/src/it/java` (and the sdk
spec/mapper tests beside them).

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
the engine; it only hosts fixtures.

## Level 1: driver unit tests

A driver is a plain class — instantiate it directly. For the two engine-provided
collaborators, use the sdk's in-memory store and your own catalog:

- `InstanceCatalog` — a Mockito mock, or a tiny fixed-handle implementation
  returning the `InstanceHandle` your test built.
- `CredentialGroupStore` — `new InMemoryCredentialGroupStore()`.

The demo plugin's `DemoSlotDriverTest` (driver) and the sdk-module tests
(`DemoSlotSpecJsonTest` — the `@JsonTypeName` round-trip through the mapper —
plus spec/module tests) are the minimal-correct examples of each shape.

## Level 2: REST integration tests with `kailash-test`

Extend `AbstractKailashRestIT` — it boots the **full engine on a random port
with your plugin auto-discovered** (same classpath auto-configuration as
production), injects a `TestRestTemplate`, and manages the SQLite meta DB for
isolation. Under the hood it is a Spring Boot test context: the non-REST entry
point (driver-level contexts, `webEnvironment = NONE`) boots an engine without
the HTTP server, while the REST base adds the server, the authenticated
client, and the meta-DB housekeeping on top.

A lifecycle IT then reads exactly like the demo's `DemoSlotLifecycleIT`:

```java
class YourSlotLifecycleIT extends AbstractKailashRestIT {

  @Test
  void fullLifecycle() {
    YourSlotSpec spec = new YourSlotSpec(/* ... */);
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

Model your suite on the demo driver's `src/it/java` set — it covers the
behaviors a plugin should pin down:

- full lifecycle (acquire → probe → snapshot → restore → release) and the
  release semantics (released slots are gone: probes answer 404);
- concurrency (parallel acquires, duplicate-resource races);
- ownership isolation (another user cannot see or touch your slots);
- TTL cleanup (expired slots are reclaimed);
- hot-switch (disable with active slots → 409; enable → acquires flow again);
- spec column flush (a spec with extra JSON fields round-trips the meta DB
  without leaking them).

## Instance-backed plugins: registering instances in tests

Pool-backed plugins need a registered instance before `acquire`. Use
`KailashInstanceFixtures` — pure HTTP helpers over the ROOT registration
endpoint — in a `@BeforeEach` (idempotent upsert; `resetMetaDb()` does not
clear instance registrations, so the fixed-name re-registration never trips the
active-slots 409):

```java
@BeforeEach
void registerInstance() {
  KailashInstanceFixtures.register(
      rootRest(), "yourcat", "yourcat-1",
      KailashInstanceFixtures.registration(
          "16.4",                                         // version (must match supportedVersions())
          "jdbc:postgresql://localhost:5432/warehouse",   // endpoint
          new SlotCredentials("admin", "<admin-password>", null),
          20));                                           // capacity (≤ maxCapacity())
}
```

`registration(...)` covers the common shape; construct an
`InstanceRegistration` directly when you need `managementUrl` or `attributes`.

The real infrastructure behind the registered endpoint is an IT fixture concern
— first-party plugins start throwaway containers with Testcontainers inside
`src/it` and register their address. That is the intended shape: **drivers
never start containers in production code; the test layer does.**

For a zero-container first cut, demo's `instance-mode` shows the other
direction: flip your instanceless driver into pool-backed mode in tests to
exercise placement, capacity, and health gating without any real infrastructure.

## Level 3: black-box e2e

A black-box e2e suite is optional infrastructure for plugin authors (not part
of the Maven build): every first-party plugin except `hatchet` ships one that
drives a containerized kailash stack over plain HTTP. Copy it when you want a
deployment-shaped check on top of the ITs.

## Command cheat sheet

```bash
# unit tests (driver + sdk modules)
./mvnw test -pl plugins/kailash-plugin-yourcat/kailash-plugin-yourcat-driver,plugins/kailash-plugin-yourcat/kailash-plugin-yourcat-sdk

# integration tests (always test-compile first — failsafe does not recompile)
./mvnw test-compile failsafe:integration-test -pl plugins/kailash-plugin-yourcat/kailash-plugin-yourcat-driver \
  -Dit.test=YourSlotLifecycleIT failsafe:verify
```

ITs need the `kailash-app`/`kailash-test` artifacts in the local Maven
repository — run `./mvnw install -DskipTests` for those modules once after
cloning.
