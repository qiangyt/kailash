/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.cdprelay.core;

import com.wxcount.kailash.cdprelay.seam.RelayLifecycle;
import com.wxcount.kailash.sdk.relay.CdpRelayHooks;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.socket.WebSocketSession;

@Slf4j
public final class RelayManager implements RelayLifecycle {

  private final ConcurrentMap<String, Set<OpenConnection>> connections = new ConcurrentHashMap<>();

  public void register(
      WebSocketSession session,
      ManagedConnection connection,
      CdpRelayHooks hooks,
      String user,
      Instant expiresAt) {
    String slotId = connection.slotId();
    String hooksLabel = hooks.getClass().getName();

    connections.compute(
        slotId,
        (key, open) -> {
          Set<OpenConnection> set = open != null ? open : ConcurrentHashMap.newKeySet();
          set.add(new OpenConnection(connection, user, hooksLabel, Instant.now(), expiresAt));
          return set;
        });
    log.info(
        "[cdp-relay] open slotId={} user={} remote={} hooks={}",
        slotId,
        user,
        session.getRemoteAddress(),
        hooksLabel);
  }

  public void unregister(WebSocketSession session, ManagedConnection connection) {
    OpenConnection open = take(connection.slotId(), connection);
    if (open == null) {
      log.debug("[cdp-relay] unregister of unknown connection: slotId={}", connection.slotId());
      return;
    }
    log.info(
        "[cdp-relay] close slotId={} user={} remote={} hooks={} lifetimeMs={}",
        open.connection().slotId(),
        open.user(),
        session.getRemoteAddress(),
        open.hooksLabel(),
        Duration.between(open.openedAt(), Instant.now()).toMillis());
  }

  @Override
  public void closeSlot(String slotId, String reason) {
    Set<OpenConnection> open = connections.get(slotId);
    if (open == null || open.isEmpty()) {
      log.debug(
          "[cdp-relay] closeSlot with no live connections: slotId={} reason={}", slotId, reason);
      return;
    }
    List<OpenConnection> snapshot = List.copyOf(open);
    for (OpenConnection entry : snapshot) {
      entry.connection().closeBoth(1000, reason);
    }
    log.info(
        "[cdp-relay] closeSlot slotId={} reason={} connections={}",
        slotId,
        reason,
        snapshot.size());
  }

  public int connectionCount(String slotId) {
    Set<OpenConnection> open = connections.get(slotId);
    return open == null ? 0 : open.size();
  }

  public Set<String> activeSlotIds() {
    return Set.copyOf(connections.keySet());
  }

  public int closeExpired(Instant now) {
    int closed = 0;
    for (Map.Entry<String, Set<OpenConnection>> entry : connections.entrySet()) {
      boolean expired = entry.getValue().stream().anyMatch(oc -> oc.expiresAt().isBefore(now));
      if (expired) {
        closeSlot(entry.getKey(), "ttl expired");
        closed++;
      }
    }
    return closed;
  }

  @SuppressWarnings("PMD.CompareObjectsWithEquals")
  private OpenConnection take(String slotId, ManagedConnection connection) {
    OpenConnection[] removed = new OpenConnection[1];
    connections.compute(
        slotId,
        (key, open) -> {
          if (open == null) {
            return null;
          }
          open.removeIf(
              entry -> {
                boolean match = entry.connection() == connection;
                if (match) {
                  removed[0] = entry;
                }
                return match;
              });
          return open.isEmpty() ? null : open;
        });
    return removed[0];
  }

  private record OpenConnection(
      ManagedConnection connection,
      String user,
      String hooksLabel,
      Instant openedAt,
      Instant expiresAt) {}
}
