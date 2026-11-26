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
matches your server. See the client README for where the current release is
published.

## Minimal example

Acquire a `redis` slot, print its endpoint, release in `finally` with
`forceDrop=true` (the form that also deprovisions the underlying resource):

```java
import com.wxcount.common.rest.ApiClient;
import com.wxcount.kailash.client.api.SlotControllerApi;
import com.wxcount.kailash.plugin.redis.RedisSlotSpec;
import com.wxcount.kailash.sdk.dto.AcquireRequest;
import com.wxcount.kailash.sdk.dto.Slot;

ApiClient apiClient = ApiClient.builder()
    .baseUrl("http://<your-host>:18080")
    .basicAuth("<user>", "<password>")
    .build();
SlotControllerApi slots = new SlotControllerApi(apiClient);

RedisSlotSpec spec = new RedisSlotSpec(null);
spec.setCallerApp("my-app");
spec.setCallerRun("run-1");
spec.setTimeoutSeconds(600);

Slot slot = slots.acquire(new AcquireRequest(spec));
try {
    System.out.println(slot.slotId() + " -> " + slot.endpoint());
} finally {
    slots.release(slot.slotId(), true);
}
```

The concrete spec classes are ordinary DTOs with a per-category constructor
plus the base-field setters shown above — e.g. `PgSlotSpec` takes its
`schemaSuffix` in the constructor. Every category's spec shape is documented
under [Categories](../categories/redis.md).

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
    KailashSlotExtension.forSpec("http://<your-host>:18080", spec, "<user>", "<password>");
```

`beforeAll` acquires and snapshots, `beforeEach` restores, `afterAll`
releases. For suites that only need the endpoint (no snapshot/restore) there
is `forSpecWithoutSnapshot`.

## Authentication

All `/api/*` endpoints require authentication (Basic or Bearer):

- `ApiClient.builder().basicAuth(username, password)` sends HTTP Basic on
  every request.
- `new AuthControllerApi(apiClient).login(new LoginRequest(username, password))`
  returns a Bearer token (12h TTL on the server) — apply it with
  `ApiClient.builder().bearerToken(token)`; `logout()` revokes it.

The full model — ROOT/USER/AGENT roles, slot ownership, the external auth mode — is
in [Auth & Ownership](../concepts/auth-ownership.md).

## Errors and timeouts

4xx/5xx responses are mapped to exception types
(`UnauthorizedException`, `ForbiddenException`, …) carrying a
`RemoteErrorCode` (code, messageKey, httpStatus): catch `BaseException` and
read `getErrorCode().messageKey()` for branching or i18n — the same
`status` / `message` / `messageKey` triple the other clients normalize to.

The client imposes no timeouts or retries of its own; set one on the
transport with `ApiClient.builder().timeout(...)`.
