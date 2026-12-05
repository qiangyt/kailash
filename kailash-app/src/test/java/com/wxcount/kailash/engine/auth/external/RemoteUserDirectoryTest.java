/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.auth.external;

import com.sun.net.httpserver.HttpServer;
import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.kailash.engine.auth.AuthProperties;
import com.wxcount.kailash.engine.auth.external.RemoteUserDirectory.DirectorySnapshot;
import com.wxcount.kailash.engine.auth.external.RemoteUserDirectory.DirectoryUser;
import com.wxcount.kailash.sdk.auth.UserRole;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@DisplayName("RemoteUserDirectory: directory fetch/cache/failure shapes/role mapping")
class RemoteUserDirectoryTest {

  private static final String IAM_TOKEN = "ut-directory-token";

  private static final String TENANT_CODE = "t-ut";

  private static final String DIRECTORY_JSON =
      "[{\"id\":\"u-zhang\",\"username\":\"zhangsan\",\"displayName\":\"Zhang San\","
          + "\"primaryEmail\":\"z@x.com\",\"status\":\"active\",\"roles\":[\"IAM_TEAM_VIEW\"],"
          + "\"teams\":[{\"teamId\":\"t1\"}]},"
          + "{\"id\":\"u-root\",\"username\":\"root-ish\",\"displayName\":\"Root-ish\","
          + "\"status\":\"inactive\",\"roles\":[\"KAILASH_ROOT\",\"OTHER\"],\"teams\":[]},"
          + "{\"id\":\"u-agent\",\"username\":\"agent-role\",\"displayName\":\"Agent Role\","
          + "\"status\":\"active\",\"roles\":[\"KAILASH_AGENT\"],\"teams\":[]}]";

  private static final class MutableClock extends Clock {
    private Instant now = Instant.parse("2026-10-04T00:00:00Z");

    void advanceSeconds(long seconds) {
      now = now.plusSeconds(seconds);
    }

    @Override
    public Instant instant() {
      return now;
    }

    @Override
    public java.time.ZoneId getZone() {
      return ZoneOffset.UTC;
    }

    @Override
    public Clock withZone(java.time.ZoneId zone) {
      return this;
    }
  }

  private static HttpServer directoryServer;

  private static final AtomicInteger HITS = new AtomicInteger();

  private static final AtomicReference<String> SEEN_AUTH = new AtomicReference<>();

  private enum Behavior {
    OK,
    ERROR_500,
    MALFORMED
  }

  private static volatile Behavior behavior = Behavior.OK;

  @BeforeAll
  static void startDirectoryServer() throws IOException {
    directoryServer = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    directoryServer.createContext(
        "/api/iam/tenants/" + TENANT_CODE + "/users",
        exchange -> {
          HITS.incrementAndGet();
          SEEN_AUTH.set(exchange.getRequestHeaders().getFirst("Authorization"));
          if (behavior == Behavior.ERROR_500) {
            exchange.sendResponseHeaders(500, -1);
            return;
          }
          String body = behavior == Behavior.MALFORMED ? "not-json{" : DIRECTORY_JSON;
          byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
          exchange.getResponseHeaders().set("Content-Type", "application/json");
          exchange.sendResponseHeaders(200, bytes.length);
          try (var out = exchange.getResponseBody()) {
            out.write(bytes);
          }
        });
    directoryServer.start();
  }

  @AfterAll
  static void stopDirectoryServer() {
    if (directoryServer != null) {
      directoryServer.stop(0);
    }
  }

  private static String directoryBaseUrl() {
    return "http://127.0.0.1:" + directoryServer.getAddress().getPort();
  }

  private static AuthProperties propsFor(String baseUrl) {
    AuthProperties props = new AuthProperties();
    props.getExternal().setIamBaseUrl(baseUrl);
    props.getExternal().setIamToken(IAM_TOKEN);
    props.getExternal().setIamTenantCode(TENANT_CODE);
    return props;
  }

  private static RemoteUserDirectory directory(AuthProperties props, Clock clock) {
    return new RemoteUserDirectory(props, clock);
  }

  @Test
  @DisplayName(
      "fetch+parse: id/username/displayName/status/roles consumed + primaryEmail/teams ignored"
          + " + Bearer service credential")
  void fetch_parsesUsers_sendsBearerAndTenantPath() {
    RemoteUserDirectory directory = directory(propsFor(directoryBaseUrl()), new MutableClock());
    DirectorySnapshot snapshot = directory.current().orElseThrow();
    Map<String, DirectoryUser> byIds = snapshot.byIds(List.of("u-zhang", "u-missing"));
    assertEquals(
        1,
        byIds.size(),
        "a missing id does not error -- only hits are returned (directory query, not an assertion)");
    DirectoryUser zhangsan = byIds.get("u-zhang");
    assertEquals("zhangsan", zhangsan.username());
    assertEquals("Zhang San", zhangsan.displayName());
    assertEquals("active", zhangsan.status());
    assertEquals(List.of("IAM_TEAM_VIEW"), zhangsan.roles());
    assertTrue(
        snapshot.byUsername("root-ish").isPresent(),
        "byUsername hit (directory-surface entry for the username-to-id reverse lookup)");
    assertEquals(
        3,
        snapshot.list().size(),
        "full listing (active+inactive both enter the snapshot; filtering belongs to the consumer)");
    assertEquals(
        "Bearer " + IAM_TOKEN,
        SEEN_AUTH.get(),
        "directory request carries Authorization: Bearer iam-token (service credential)");
  }

  @Test
  @DisplayName("cache: multiple current() calls within 5min fetch the source only once")
  void cache_withinTtl_singleFetch() {
    MutableClock clock = new MutableClock();
    RemoteUserDirectory directory = directory(propsFor(directoryBaseUrl()), clock);
    int hitsBefore = HITS.get();
    assertTrue(directory.current().isPresent());
    clock.advanceSeconds(60);
    assertTrue(directory.current().isPresent());
    clock.advanceSeconds(60);
    assertTrue(directory.current().isPresent());
    assertEquals(
        hitsBefore + 1,
        HITS.get(),
        "three current() calls within the window should cause only one HTTP call");
  }

  @Test
  @DisplayName("cache expiry: after advancing 6min the snapshot is refetched (fresh snapshot)")
  void cache_expired_refetches() {
    MutableClock clock = new MutableClock();
    RemoteUserDirectory directory = directory(propsFor(directoryBaseUrl()), clock);
    int hitsBefore = HITS.get();
    assertTrue(directory.current().isPresent());
    clock.advanceSeconds(6 * 60);
    assertTrue(directory.current().isPresent());
    assertEquals(
        hitsBefore + 2, HITS.get(), "after the 5min TTL the source should be fetched again");
  }

  @Test
  @DisplayName(
      "failures are not cached: every call retries after a non-200 (the next call may get a recovered snapshot)")
  void failure_notCached_retriesNextCall() {
    MutableClock clock = new MutableClock();
    RemoteUserDirectory directory = directory(propsFor(directoryBaseUrl()), clock);
    behavior = Behavior.ERROR_500;
    try {
      assertTrue(
          directory.current().isEmpty(), "500 -> Optional.empty (warn logged, not propagated)");
      int hitsAfterFailure = HITS.get();
      assertTrue(
          directory.current().isEmpty(),
          "failure not cached -- the next call retries (still 500, fails again)");
      assertEquals(
          hitsAfterFailure + 1,
          HITS.get(),
          "failure results do not land in the snapshot: the second call should issue HTTP again");
    } finally {
      behavior = Behavior.OK;
    }
    assertTrue(directory.current().isPresent(), "after recovery the next call gets a snapshot");
  }

  @Test
  @DisplayName(
      "malformed JSON (200 with a bad body) -> Optional.empty (parse failure treated as a refresh failure, no 500 escapes)")
  void malformedJson_returnsEmpty() {
    MutableClock clock = new MutableClock();
    RemoteUserDirectory directory = directory(propsFor(directoryBaseUrl()), clock);
    behavior = Behavior.MALFORMED;
    try {
      assertTrue(directory.current().isEmpty(), "200 + non-JSON body -> empty");
    } finally {
      behavior = Behavior.OK;
    }
  }

  @Test
  @DisplayName(
      "invalid iam-base-url URL -> construction-time fail-fast (InternalErrorException with the"
          + " key name -- not deferred to the first request)")
  void malformedBaseUrl_failsFastAtConstruction() {
    assertThrows(
        InternalErrorException.class,
        () -> directory(propsFor("not a url ://"), new MutableClock()),
        "a broken URL must be rejected at construction (aligned with the JwksVerifier jwks-url validation precedent)");
  }

  @Test
  @DisplayName(
      "iam-base-url without a scheme (localhost:28080, which URI.create accepts) ->"
          + " construction-time fail-fast; the http:// prefix control passes")
  void schemeLessBaseUrl_failsFastAtConstruction() {
    InternalErrorException ex =
        assertThrows(
            InternalErrorException.class,
            () -> directory(propsFor("localhost:28080"), new MutableClock()),
            "the missing-http:// typo shape (scheme=localhost is not a known protocol) must be"
                + " intercepted at construction -- not deferred to runtime"
                + " HttpRequest.newBuilder throwing IAE and breaking the degradation contract");
    assertTrue(
        ex.getMessage().contains("iam-base-url"), "fail-fast message includes config key guidance");
    assertDoesNotThrow(
        () -> directory(propsFor("http://localhost:28080"), new MutableClock()),
        "control: with the http:// prefix construction passes (no HTTP at construction time -- fetch is lazy)");
  }

  @Test
  @DisplayName(
      "unreachable (connection refused) -> Optional.empty (degradation semantics: handling belongs to the consumer)")
  void unreachable_returnsEmpty() {
    RemoteUserDirectory directory =
        directory(propsFor("http://127.0.0.1:1"), new MutableClock());
    assertTrue(directory.current().isEmpty(), "connection refused -> empty (no exception escapes)");
  }

  @Test
  @DisplayName(
      "directory AGENT mapping requires exact user id, not shared IAM_TEAM_VIEW permission")
  void kailashRoleOf_agentRequiresExactId() {
    AuthProperties props = propsFor(directoryBaseUrl());
    RemoteUserDirectory unlisted = directory(props, new MutableClock());
    DirectoryUser user = unlisted.current().orElseThrow().byUsername("zhangsan").orElseThrow();
    assertEquals(UserRole.USER, unlisted.kailashRoleOf(user));

    props.getExternal().setAgentUsers(List.of("u-zhang"));
    RemoteUserDirectory listed = directory(props, new MutableClock());
    assertEquals(
        UserRole.AGENT,
        listed.kailashRoleOf(listed.current().orElseThrow().byUsername("zhangsan").orElseThrow()));
  }

  @Test
  @DisplayName(
      "role mapping: root-roles hit -> ROOT; no hit/empty roles -> USER (same predicate as the token side)")
  void kailashRoleOf_mapsByRootRoles() {
    RemoteUserDirectory directory = directory(propsFor(directoryBaseUrl()), new MutableClock());
    DirectorySnapshot snapshot = directory.current().orElseThrow();
    assertEquals(
        UserRole.ROOT, directory.kailashRoleOf(snapshot.byUsername("root-ish").orElseThrow()));
    assertEquals(
        UserRole.USER, directory.kailashRoleOf(snapshot.byUsername("zhangsan").orElseThrow()));
    assertEquals(
        UserRole.AGENT, directory.kailashRoleOf(snapshot.byUsername("agent-role").orElseThrow()));
  }

  @Test
  @DisplayName(
      "hasRootRole predicate: null roles is safe (treated as unprivileged); a hit on any mapped code is true")
  void hasRootRole_nullSafe_anyMatch() {
    assertTrue(
        RemoteUserDirectory.hasRootRole(List.of("A", "KAILASH_ROOT"), Set.of("KAILASH_ROOT")));
    assertFalse(RemoteUserDirectory.hasRootRole(List.of("A"), Set.of("KAILASH_ROOT")));
    assertFalse(
        RemoteUserDirectory.hasRootRole(null, Set.of("KAILASH_ROOT")),
        "null roles treated as unprivileged");
    assertFalse(
        RemoteUserDirectory.hasRootRole(List.of("A"), Set.of()),
        "an empty mapped-code set is always false");
  }
}
