/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.auth.service;

import com.wxcount.common.exception.UnauthorizedException;
import com.wxcount.kailash.engine.observability.KailashMetrics;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

class LoginRateLimiterTest {

  private final LoginRateLimiter limiter =
      new LoginRateLimiter(org.mockito.Mockito.mock(KailashMetrics.class));

  @Test
  void underLimitAllowed() {
    assertDoesNotThrow(() -> limiter.check("192.168.1.1", "alice"));
  }

  @Test
  void fiveFailuresThenLocked() {
    for (int i = 0; i < 5; i++) {
      limiter.check("192.168.1.1", "alice");
      limiter.recordFailure("192.168.1.1", "alice");
    }
    assertThrows(
        UnauthorizedException.class,
        () -> limiter.check("192.168.1.1", "alice"),
        "6th attempt should be locked");
  }

  @Test
  void differentUserIndependent() {
    for (int i = 0; i < 5; i++) {
      limiter.check("192.168.1.1", "alice");
      limiter.recordFailure("192.168.1.1", "alice");
    }
    assertDoesNotThrow(
        () -> limiter.check("192.168.1.1", "bob"), "bob should not be locked by alice's failures");
  }

  @Test
  void differentIpIndependent() {
    for (int i = 0; i < 5; i++) {
      limiter.check("192.168.1.1", "alice");
      limiter.recordFailure("192.168.1.1", "alice");
    }
    assertDoesNotThrow(
        () -> limiter.check("192.168.1.2", "alice"),
        "alice from different IP should not be locked");
  }

  @Test
  void successClearsCount() {
    for (int i = 0; i < 4; i++) {
      limiter.check("192.168.1.1", "alice");
      limiter.recordFailure("192.168.1.1", "alice");
    }
    limiter.clear("192.168.1.1", "alice");
    assertDoesNotThrow(
        () -> limiter.check("192.168.1.1", "alice"), "success should clear failure count");
  }

  @Test
  @SuppressWarnings("unchecked")
  void periodicCleanupRemovesStaleEmptyQueues() throws Exception {

    limiter.recordFailure("10.9.9.1", "stale");
    limiter.clear("10.9.9.1", "stale");
    limiter.recordFailure("10.9.9.2", "live");

    for (int i = 0; i < 1000; i++) {
      limiter.check("10.9.9.3", "u" + i);
    }

    java.lang.reflect.Field field = LoginRateLimiter.class.getDeclaredField("failures");
    field.setAccessible(true);
    java.util.Map<String, ?> map = (java.util.Map<String, ?>) field.get(limiter);
    org.junit.jupiter.api.Assertions.assertEquals(
        1, map.size(), "cleanup should remove every empty queue, leaving only the non-empty live");
    org.junit.jupiter.api.Assertions.assertTrue(
        map.containsKey("10.9.9.2:live"),
        "the non-empty queue (live) must not be mistakenly removed: " + map.keySet());
  }
}
