/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.cdprelay.endpoint;

import com.wxcount.common.exception.ForbiddenException;
import com.wxcount.kailash.cdprelay.core.Json;
import com.wxcount.kailash.cdprelay.seam.RelayAuthorizer;
import com.wxcount.kailash.sdk.auth.AuthContext;
import com.wxcount.kailash.sdk.auth.UserRole;
import com.wxcount.kailash.sdk.error.AuthErrorCode;
import com.wxcount.kailash.sdk.relay.CdpFrame;
import com.wxcount.kailash.sdk.relay.CdpRelayHooks;
import com.wxcount.kailash.sdk.relay.CommandDecision;
import com.wxcount.kailash.sdk.relay.EventDecision;
import com.wxcount.kailash.sdk.relay.SlotRewriteContext;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServletServerHttpRequest;
import org.springframework.http.server.ServletServerHttpResponse;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.socket.handler.TextWebSocketHandler;
import tools.jackson.databind.JsonNode;

import static com.wxcount.kailash.cdprelay.endpoint.TestObjectProviders.absent;
import static com.wxcount.kailash.cdprelay.endpoint.TestObjectProviders.fixed;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class CdpHandshakeInterceptorTest {

  private static final String SLOT_ID = "slot-1";
  private static final String CONTEXT_ID = "ctx-1";
  private static final RelayAuthorizer.SlotView SLOT_VIEW =
      new RelayAuthorizer.SlotView(
          SLOT_ID,
          "chrome",
          CONTEXT_ID,
          "chrome-1",
          "http://chrome-1:9222",
          Instant.now().plusSeconds(600));

  private RelayAuthorizer authorizer;
  private Function<String, CdpRelayHooks> hooksResolver;
  private CdpTargetCatalog targetCatalog;
  private CdpHandshakeInterceptor interceptor;

  @BeforeEach
  void setUp() {
    AuthContext.set("7", "tester", UserRole.USER);
    authorizer = mock(RelayAuthorizer.class);
    when(authorizer.authorize(SLOT_ID)).thenReturn(SLOT_VIEW);
    hooksResolver = category -> new NoopHooks();
    targetCatalog = mock(CdpTargetCatalog.class);
    interceptor =
        new CdpHandshakeInterceptor(
            new RelaySeams(fixed(authorizer), fixed(hooksResolver)), targetCatalog);
  }

  @AfterEach
  void tearDown() {
    AuthContext.clear();
  }

  @Test
  @DisplayName(
      "① allowed: attributes injected complete (relay.slot/relay.hooks/relay.user,"
          + " page-level default targetId=null), status untouched")
  void allowed_injectsAttributes() {
    MockHttpServletResponse servletResponse = new MockHttpServletResponse();
    Map<String, Object> attributes = new HashMap<>();

    boolean allowed =
        interceptor.beforeHandshake(
            request("/api/slots/slot-1/cdp"),
            response(servletResponse),
            new TextWebSocketHandler(),
            attributes);

    assertThat(allowed).isTrue();
    assertThat(servletResponse.getStatus()).isEqualTo(200);
    assertThat(attributes.get(CdpWebSocketHandler.ATTR_SLOT)).isEqualTo(SLOT_VIEW);
    assertThat(attributes.get(CdpWebSocketHandler.ATTR_HOOKS)).isNotNull();
    assertThat(attributes.get(CdpWebSocketHandler.ATTR_USER)).isEqualTo("tester");
    assertThat(attributes.get(CdpWebSocketHandler.ATTR_TARGET_ID)).isNull();
  }

  @Test
  @DisplayName(
      "② seam denial: authorize throws ForbiddenException → false + 403 (BaseException"
          + " HTTP semantics passed through)")
  void deniedBySeam_mapsSeamHttpStatus() {
    doThrow(new ForbiddenException(AuthErrorCode.FORBIDDEN)).when(authorizer).authorize(SLOT_ID);
    MockHttpServletResponse servletResponse = new MockHttpServletResponse();

    boolean allowed =
        interceptor.beforeHandshake(
            request("/api/slots/slot-1/cdp"),
            response(servletResponse),
            new TextWebSocketHandler(),
            new HashMap<>());

    assertThat(allowed).isFalse();
    assertThat(servletResponse.getStatus()).isEqualTo(403);
  }

  @Test
  @DisplayName("③ category without CDP capability: hooksResolver returns null → false + 501")
  void noHooks_notImplemented() {
    hooksResolver = category -> null;
    interceptor =
        new CdpHandshakeInterceptor(
            new RelaySeams(fixed(authorizer), fixed(hooksResolver)), targetCatalog);
    MockHttpServletResponse servletResponse = new MockHttpServletResponse();

    boolean allowed =
        interceptor.beforeHandshake(
            request("/api/slots/slot-1/cdp"),
            response(servletResponse),
            new TextWebSocketHandler(),
            new HashMap<>());

    assertThat(allowed).isFalse();
    assertThat(servletResponse.getStatus()).isEqualTo(501);
  }

  @Test
  @DisplayName(
      "④ page-level allowed: targetId belongs to this slot (transient getTargets compared"
          + " by contextId) → true + attributes carry targetId")
  void pageBridge_ownedTargetAllowed() {
    when(targetCatalog.slotTargets("http://chrome-1:9222", CONTEXT_ID))
        .thenReturn(List.of(targetInfo("T1", CONTEXT_ID)));
    MockHttpServletResponse servletResponse = new MockHttpServletResponse();
    Map<String, Object> attributes = new HashMap<>();

    boolean allowed =
        interceptor.beforeHandshake(
            request("/api/slots/slot-1/cdp?targetId=T1"),
            response(servletResponse),
            new TextWebSocketHandler(),
            attributes);

    assertThat(allowed).isTrue();
    assertThat(attributes.get(CdpWebSocketHandler.ATTR_TARGET_ID)).isEqualTo("T1");
  }

  @Test
  @DisplayName("⑤ page-level denied: targetId belongs to a foreign slot context → false + 404")
  void pageBridge_foreignTargetDenied() {
    when(targetCatalog.slotTargets("http://chrome-1:9222", CONTEXT_ID))
        .thenReturn(List.of(targetInfo("T1", CONTEXT_ID)));
    MockHttpServletResponse servletResponse = new MockHttpServletResponse();

    boolean allowed =
        interceptor.beforeHandshake(
            request("/api/slots/slot-1/cdp?targetId=T2"),
            response(servletResponse),
            new TextWebSocketHandler(),
            new HashMap<>());

    assertThat(allowed).isFalse();
    assertThat(servletResponse.getStatus()).isEqualTo(404);
  }

  @Test
  @DisplayName("⑥ unauthenticated: AuthContext unset (outside AuthFilter) → false + 401")
  void unauthenticated_unauthorized() {
    AuthContext.clear();
    MockHttpServletResponse servletResponse = new MockHttpServletResponse();

    boolean allowed =
        interceptor.beforeHandshake(
            request("/api/slots/slot-1/cdp"),
            response(servletResponse),
            new TextWebSocketHandler(),
            new HashMap<>());

    assertThat(allowed).isFalse();
    assertThat(servletResponse.getStatus()).isEqualTo(401);
  }

  @Test
  @DisplayName("⑦ missing seam: RelayAuthorizer bean absent (host did not assemble) → false + 503")
  void seamAbsent_serviceUnavailable() {
    interceptor = new CdpHandshakeInterceptor(new RelaySeams(absent(), absent()), targetCatalog);
    MockHttpServletResponse servletResponse = new MockHttpServletResponse();

    boolean allowed =
        interceptor.beforeHandshake(
            request("/api/slots/slot-1/cdp"),
            response(servletResponse),
            new TextWebSocketHandler(),
            new HashMap<>());

    assertThat(allowed).isFalse();
    assertThat(servletResponse.getStatus()).isEqualTo(503);
  }

  @Test
  @DisplayName(
      "⑧ upstream unreachable: transient getTargets throws ChromeUpstreamException → false + 502")
  void upstreamUnreachable_badGateway() {
    when(targetCatalog.slotTargets("http://chrome-1:9222", CONTEXT_ID))
        .thenThrow(
            new ChromeUpstreamException(
                "upstream chrome unreachable", "http://chrome-1:9222", null));
    MockHttpServletResponse servletResponse = new MockHttpServletResponse();

    boolean allowed =
        interceptor.beforeHandshake(
            request("/api/slots/slot-1/cdp?targetId=T1"),
            response(servletResponse),
            new TextWebSocketHandler(),
            new HashMap<>());

    assertThat(allowed).isFalse();
    assertThat(servletResponse.getStatus()).isEqualTo(502);
  }

  @Test
  @DisplayName("⑨ blank targetId (?targetId=) → false + 400")
  void blankTargetId_badRequest() {
    MockHttpServletResponse servletResponse = new MockHttpServletResponse();

    boolean allowed =
        interceptor.beforeHandshake(
            request("/api/slots/slot-1/cdp?targetId="),
            response(servletResponse),
            new TextWebSocketHandler(),
            new HashMap<>());

    assertThat(allowed).isFalse();
    assertThat(servletResponse.getStatus()).isEqualTo(400);
  }

  private static ServerHttpRequest request(String pathWithQuery) {
    int queryStart = pathWithQuery.indexOf('?');
    MockHttpServletRequest servlet =
        new MockHttpServletRequest(
            "GET", queryStart < 0 ? pathWithQuery : pathWithQuery.substring(0, queryStart));
    if (queryStart >= 0) {
      servlet.setQueryString(pathWithQuery.substring(queryStart + 1));
    }
    return new ServletServerHttpRequest(servlet);
  }

  private static ServletServerHttpResponse response(MockHttpServletResponse servletResponse) {
    return new ServletServerHttpResponse(servletResponse);
  }

  private static JsonNode targetInfo(String targetId, String contextId) {
    return Json.MAPPER.readTree(
        "{\"targetId\":\""
            + targetId
            + "\",\"type\":\"page\",\"title\":\"about:blank\",\"url\":\"http://x/\",\"browserContextId\":\""
            + contextId
            + "\"}");
  }

  private static final class NoopHooks implements CdpRelayHooks {

    @Override
    public CommandDecision rewriteCommand(CdpFrame frame, SlotRewriteContext ctx) {
      throw new UnsupportedOperationException("not invoked during handshake");
    }

    @Override
    public EventDecision rewriteEvent(CdpFrame frame, SlotRewriteContext ctx) {
      throw new UnsupportedOperationException("not invoked during handshake");
    }
  }

}
