/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.auth.service;

import com.wxcount.common.exception.UnauthorizedException;
import com.wxcount.kailash.engine.observability.KailashMetrics;
import com.wxcount.kailash.sdk.error.AuthErrorCode;
import java.time.Duration;
import java.time.Instant;
import java.util.Deque;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedDeque;
import org.springframework.stereotype.Component;

@Component
public class LoginRateLimiter {

  static final int MAX_FAILURES = 5;

  static final Duration LOCK_DURATION = Duration.ofMinutes(5);

  private static final int CLEANUP_INTERVAL = 1000;

  private final Map<String, Deque<Instant>> failures = new ConcurrentHashMap<>();

  private int checkCount;

  private final KailashMetrics metrics;

  public LoginRateLimiter(KailashMetrics metrics) {
    this.metrics = metrics;
  }

  public void check(String ip, String username) {
    String key = ip + ":" + username;
    Instant cutoff = Instant.now().minus(LOCK_DURATION);
    Deque<Instant> timestamps = failures.computeIfAbsent(key, k -> new ConcurrentLinkedDeque<>());

    timestamps.removeIf(t -> t.isBefore(cutoff));

    if (timestamps.size() >= MAX_FAILURES) {
      throw new UnauthorizedException(AuthErrorCode.BAD_CREDENTIALS);
    }

    checkCount++;
    if (checkCount % CLEANUP_INTERVAL == 0) {
      failures.keySet().removeIf(k -> failures.get(k).isEmpty());
    }
  }

  public void recordFailure(String ip, String username) {
    String key = ip + ":" + username;
    failures.computeIfAbsent(key, k -> new ConcurrentLinkedDeque<>()).addLast(Instant.now());
    metrics.incrementAuthFailure();
  }

  public void clear(String ip, String username) {
    failures.remove(ip + ":" + username);
  }
}
