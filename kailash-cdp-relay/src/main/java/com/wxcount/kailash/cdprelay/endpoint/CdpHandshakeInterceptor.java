/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.cdprelay.endpoint;

import com.wxcount.common.exception.BaseException;
import com.wxcount.kailash.cdprelay.seam.RelayAuthorizer.SlotView;
import com.wxcount.kailash.sdk.auth.AuthContext;
import com.wxcount.kailash.sdk.relay.CdpRelayHooks;
import java.util.Map;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.web.socket.WebSocketHandler;
import org.springframework.web.socket.server.HandshakeInterceptor;
import org.springframework.web.util.UriComponentsBuilder;
import org.springframework.web.util.UriTemplate;

@Slf4j
public final class CdpHandshakeInterceptor implements HandshakeInterceptor {

  private static final UriTemplate WS_PATH_TEMPLATE = new UriTemplate("/api/slots/{slotId}/cdp");

  private final RelaySeams seams;
  private final CdpTargetCatalog targetCatalog;

  public CdpHandshakeInterceptor(RelaySeams seams, CdpTargetCatalog targetCatalog) {
    this.seams = seams;
    this.targetCatalog = targetCatalog;
  }

  @Override
  public boolean beforeHandshake(
      ServerHttpRequest request,
      ServerHttpResponse response,
      WebSocketHandler wsHandler,
      Map<String, Object> attributes) {
    String slotId = WS_PATH_TEMPLATE.match(request.getURI().getPath()).get("slotId");
    if (slotId == null) {
      response.setStatusCode(HttpStatus.NOT_FOUND);
      return false;
    }
    String targetId = extractTargetId(request);
    if (targetId != null && targetId.isBlank()) {
      log.warn("[cdp-relay] handshake rejected: blank targetId: slotId={}", slotId);
      response.setStatusCode(HttpStatus.BAD_REQUEST);
      return false;
    }
    try {
      SlotView slot = seams.authorize(slotId);
      CdpRelayHooks hooks = seams.hooksResolver().apply(slot.category());
      if (hooks == null) {
        log.warn(
            "[cdp-relay] handshake rejected: category has no CDP capability: slotId={} category={}",
            slotId,
            slot.category());
        response.setStatusCode(HttpStatus.NOT_IMPLEMENTED);
        return false;
      }
      if (targetId != null && !ownsTarget(slot, targetId)) {
        log.warn(
            "[cdp-relay] handshake rejected: targetId outside slot: slotId={} targetId={}",
            slotId,
            targetId);
        response.setStatusCode(HttpStatus.NOT_FOUND);
        return false;
      }
      String username = AuthContext.get().username();
      attributes.put(CdpWebSocketHandler.ATTR_SLOT, slot);
      attributes.put(CdpWebSocketHandler.ATTR_HOOKS, hooks);
      attributes.put(CdpWebSocketHandler.ATTR_USER, username);
      attributes.put(CdpWebSocketHandler.ATTR_TARGET_ID, targetId);
      log.info(
          "[cdp-relay] handshake allowed: slotId={} user={} targetId={}",
          slotId,
          username,
          targetId);
      return true;
    } catch (ChromeUpstreamException e) {

      log.warn(
          "[cdp-relay] handshake upstream failure: slotId={} {} ({})",
          slotId,
          e.getMessage(),
          e.detail(),
          e);
      response.setStatusCode(HttpStatus.BAD_GATEWAY);
      return false;
    } catch (BaseException e) {
      log.info(
          "[cdp-relay] handshake denied: slotId={} status={} reason={}",
          slotId,
          e.getHttpStatus(),
          e.toString());
      response.setStatusCode(HttpStatusCode.valueOf(e.getHttpStatus()));
      return false;
    }
  }

  @Override
  @SuppressWarnings("PMD.UncommentedEmptyMethodBody")
  public void afterHandshake(
      ServerHttpRequest request,
      ServerHttpResponse response,
      WebSocketHandler wsHandler,
      Exception exception) {

  }

  private boolean ownsTarget(SlotView slot, String targetId) {
    return targetCatalog.slotTargets(slot.chromeHttpBase(), slot.contextId()).stream()
        .anyMatch(targetInfo -> targetId.equals(targetInfo.path("targetId").asString(null)));
  }

  private static String extractTargetId(ServerHttpRequest request) {
    return UriComponentsBuilder.fromUri(request.getURI())
        .build()
        .getQueryParams()
        .getFirst("targetId");
  }
}
