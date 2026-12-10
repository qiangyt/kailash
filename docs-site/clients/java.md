---
tags: [client]
---

# Java

The Java client is for JVM test suites that acquire slots from code: it
contains generated api classes (one per kailash endpoint group, delegating to
a small transport) plus JUnit 5 facilities that manage the
acquire / restore / release lifecycle in integration tests. Unlike the other
clients, models are not generated — the api classes reuse the DTOs from
`kailash-sdk`, and concrete slot specs come from each category's plugin sdk
artifact.

## Installation

Maven coordinates as stated in the client README:

```xml
<dependency>
    <groupId>com.wxcount</groupId>
    <artifactId>kailash-client-java</artifactId>
    <version>X.Y.Z</version>
</dependency>

<dependency>
    <groupId>com.wxcount</groupId>
    <artifactId>kailash-plugin-redis-sdk</artifactId>
    <version>X.Y.Z</version>
</dependency>
```

The redis family has one sdk artifact per category — `kailash-plugin-redis-sdk`
(`RedisSlotSpec`, `com.wxcount.kailash.plugin.redis`),
`kailash-plugin-redis-pinned-sdk` (`RedisPinnedSlotSpec`,
`com.wxcount.kailash.plugin.redispinned`) and `kailash-plugin-redis-ns-sdk`
(`RedisNsSlotSpec`, `com.wxcount.kailash.plugin.redisns`) — pick the one
matching the category you acquire.

The client version tracks the kailash release version — use the release that
matches your server. Artifacts are published to the public Maven repository:
for the repository configuration your build needs and how Pages differs from
Maven Central, see [Maven Repository](maven-repository.md).

## Minimal example

Acquire a `redis` slot, print its connection URL, release in `finally` (the form that also deprovisions the underlying resource):

```java
import com.wxcount.common.rest.ApiClient;
import com.wxcount.kailash.client.KailashApiClient;
import com.wxcount.kailash.client.api.SlotControllerApi;
import com.wxcount.kailash.plugin.redis.RedisSlotSpec;
import com.wxcount.kailash.sdk.dto.AcquireRequest;
import com.wxcount.kailash.sdk.dto.Slot;
import com.wxcount.kailash.sdk.dto.WhenFull;

ApiClient apiClient = KailashApiClient.builder()
    .baseUrl("http://<your-host>:48080")
    .basicAuth("<user>", "<password>")
    .build();
SlotControllerApi slots = new SlotControllerApi(apiClient);

RedisSlotSpec spec = new RedisSlotSpec(null);
spec.setCallerApp("my-app");
spec.setCallerRun("run-1");
spec.setTimeoutSeconds(600);

Slot slot = slots.acquire(
    new AcquireRequest(spec, null, WhenFull.FAIL_FAST, null, "run-1:redis-main"));
try {
    System.out.println(slot.slotId() + " -> " + slot.urls().get("redis"));
} finally {
    slots.release(slot.slotId());
}
```

The concrete spec classes are ordinary DTOs with a per-category constructor
plus the base-field setters shown above — e.g. `PgSlotSpec` takes its
`schemaSuffix` in the constructor. Every category's spec shape is documented
under [Categories](../categories/redis.md).

`AcquireRequest` is a record whose fifth component is the optional
`idempotencyKey` (the shorter 1/2/3/4-argument constructors keep it null):
while the slot bound to your key is alive, resending the same key with an
unchanged spec returns the existing slot instead of creating a second one.
One key per logical acquisition; semantics and recipes:
[Idempotent acquire](../concepts/slots-lifecycle.md#idempotent-acquire).

`KailashApiClient.builder()` is the default entry point: it pre-mounts the
serializer that registers the `Slot.connection` polymorphic subclasses (each
category's connection class lives in its plugin sdk). A bare
`ApiClient.builder()` — the generic wxcount-common transport — knows nothing
about those subclasses and throws `InvalidTypeIdException` on any payload
carrying `connection`, so do not construct the client that way. With no
plugin sdk on the classpath the mounted serializer degrades gracefully:
`connection` reads back as `null` (the pre-connection-redesign shape) instead
of throwing.

## Generated apis and the test fixtures

The generated layer is one api class per endpoint group —
`SlotControllerApi`, `SnapshotControllerApi`, `CategoryControllerApi`,
`InstanceControllerApi`, `AuthControllerApi`, `UserControllerApi`, and more —
each constructed over the shared `ApiClient` transport.

On top of that, two hand-written JUnit 5 fixtures manage the slot lifecycle
for integration tests:

- `KailashSlot` (manual, `AutoCloseable`) — one call acquires and snapshots;
  `restore()` rolls the slot back to that snapshot before each test;
  `close()` releases.
- `KailashSlotExtension` (declarative) — the same lifecycle wired into JUnit
  callbacks, so the test class only declares:

```java
@RegisterExtension
static KailashSlotExtension kailash =
    KailashSlotExtension.forSpec("http://<your-host>:48080", spec, "<user>", "<password>");
```

`beforeAll` acquires and snapshots, `beforeEach` restores, `afterAll`
releases. For suites that only need the endpoint (no snapshot/restore) there
is `forSpecWithoutSnapshot`.

## Authentication

All `/api/*` endpoints require authentication (Basic or Bearer):

- `KailashApiClient.builder().basicAuth(username, password)` sends HTTP Basic on
  every request.
- `new AuthControllerApi(apiClient).login(new LoginRequest(username, password))`
  returns a Bearer token (12h TTL on the server) — apply it with
  `KailashApiClient.builder().bearerToken(token)`; `logout()` revokes it.

The full model — ROOT/USER/AGENT roles, slot ownership, the external auth mode — is
in [Auth & Ownership](../concepts/auth-ownership.md).

## Errors and timeouts

4xx/5xx responses are mapped to exception types
(`UnauthorizedException`, `ForbiddenException`, …) carrying a
`RemoteErrorCode` (code, messageKey, httpStatus): catch `BaseException` and
read `getErrorCode().messageKey()` for branching or i18n — the same
`status` / `message` / `messageKey` triple the other clients normalize to.

The transport defaults to a 10-second timeout
(`wxcount-common`'s `ApiClient.DEFAULT_TIMEOUT`). Override it with
`KailashApiClient.builder().timeout(...)`; the client does not retry
automatically.
