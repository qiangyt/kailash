---
tags: [guide]
---

# JUnit Integration Tests

This page shows how to drive kailash from JUnit 5 integration tests with the
two fixtures shipped in `kailash-client-java`: `KailashSlotExtension`
(declarative, the
one you want in most suites) and `KailashSlot` (manual, `AutoCloseable`). It
assumes the client is already installed — see
[Java](../clients/java.md).

## The declarative way: `KailashSlotExtension`

One `@RegisterExtension` field is the whole setup — the extension wires the
slot lifecycle into JUnit callbacks:

```java
import com.wxcount.kailash.client.test.KailashSlotExtension;
import com.wxcount.kailash.plugin.pg.PgSeedSpec;
import com.wxcount.kailash.plugin.pg.PgSlotSpec;
import java.util.List;
import org.junit.jupiter.api.extension.RegisterExtension;

class OrdersRepositoryIT {

  static PgSlotSpec spec() {
    PgSlotSpec spec = new PgSlotSpec(
        "orders",
        new PgSeedSpec(List.of(
            "CREATE TABLE orders (id INT PRIMARY KEY, status VARCHAR(20))",
            "INSERT INTO orders VALUES (1, 'open')")));
    spec.setCallerApp("orders-it");
    spec.setCallerRun("local");
    spec.setTimeoutSeconds(900);
    return spec;
  }

  @RegisterExtension
  static KailashSlotExtension kailash =
      KailashSlotExtension.forSpec("http://<your-host>:18080", spec(), "<user>", "<password>");

  // @BeforeAll: build your own JDBC / ES / ... client from kailash.endpoint(),
  // kailash.credentials() and kailash.resourceName() — the fixtures deliberately
  // do not construct business clients for you.
}
```

What the callbacks do, in order:

- `beforeAll` — acquire the slot (provision included: the seed runs here),
  then immediately snapshot it. That snapshot is the baseline every test
  starts from.
- `beforeEach` — restore the slot to the baseline snapshot, so every test
  method sees the seeded state no matter what earlier tests did.
- `afterAll` — release with `forceDrop=true` (the underlying schema/index/… is
  dropped too) and close the HTTP client.

Accessors you use in your own `@BeforeAll`: `endpoint()` (cluster URL / JDBC
URL), `resourceName()` (schema / index / tenant name), `credentials()`
(username+password, or token for hatchet), `managementUrl()` (hatchet only),
and `slot()` for the underlying `KailashSlot` fixture (whose own `slot()`
returns the raw DTO). `endpoint()`, `credentials()` and
`managementUrl()` return `null` before the acquire happens — which is normally
`beforeAll`.

Two deliberate variations:

- `forSpec(baseUrl, spec, false, user, password)` — still snapshots at
  acquire, but skips the per-test restore. For suites that seed their own
  per-class fixture in `@BeforeAll` and share it across tests.
- `forSpecWithoutSnapshot(baseUrl, spec, user, password)` — no snapshot at
  all. For suites that only need the endpoint and the lifecycle (e.g. tests of
  the management surface itself). Calling `restore()` on such a slot fails
  fast.

Behavior worth knowing:

- **Failures are loud.** A missing `endpoint`/`snapshotId` in the server
  response is an `AssertionError`; a failing release propagates out of
  `afterAll`. Nothing is swallowed or retried behind your back.
- **`@Nested` classes share the outer slot.** A static `@RegisterExtension` is
  inherited by nested test classes, and the extension releases only when the
  outermost container finishes — so inner classes never see a half-closed
  client.
- **Spring `@DynamicPropertySource` runs before `beforeAll`.** If a property
  (say, a datasource URL) needs the slot endpoint at context-refresh time,
  call `kailash.acquireNow()` inside the `@DynamicPropertySource` method first
  — it acquires immediately and is idempotent, so `beforeAll` later skips.

## The manual way: `KailashSlot`

The same three steps, by hand — for suites that do not run on JUnit
callbacks, or that hold the fixture in a static holder:

```java
import com.wxcount.kailash.client.test.KailashSlot;

KailashSlot slot = KailashSlot.acquire(
    "http://<your-host>:18080", spec(), "<user>", "<password>");
try {
  // slot.endpoint(), slot.resourceName(), slot.credentials() ...
  slot.restore();   // roll back to the acquire-time snapshot
} finally {
  slot.close();     // release(forceDrop=true) + close the HTTP client
}
```

`KailashSlot.acquireWithoutSnapshot(...)` mirrors the extension's
no-snapshot path; its `restore()` fails fast by design.

## Picking the TTL

`timeoutSeconds` is required and capped server-side (`kailash.slot.max-timeout`,
default 1h). Size it for the whole test class, not one method: for a Maven IT
class, **900 seconds** is a good default — comfortably above a class
run, far below the cap. The TTL is only the backstop for crashes; the
extension's `afterAll` (or your `finally`) is what actually returns the slot
in the normal path.

## What's next

The same lifecycle from pytest is in [pytest Fixtures](pytest-fixtures.md);
what a snapshot captures and how quotas work is in
[Seeds & Snapshots](seeds-and-snapshots.md).
