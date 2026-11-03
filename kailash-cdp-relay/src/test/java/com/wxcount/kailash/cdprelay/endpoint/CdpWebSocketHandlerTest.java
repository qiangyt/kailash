/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.cdprelay.endpoint;

import com.wxcount.kailash.cdprelay.core.RelayConnection;
import com.wxcount.kailash.cdprelay.core.RelayManager;
import com.wxcount.kailash.cdprelay.core.UpstreamConnection;
import com.wxcount.kailash.cdprelay.seam.RelayAuthorizer.SlotView;
import com.wxcount.kailash.sdk.relay.CdpRelayHooks;
import java.io.IOException;
import java.net.URI;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class CdpWebSocketHandlerTest {

  private Map<String, Object> createAttributes() {
    return new HashMap<>();
  }

  @Test
  void afterConnectionEstablished_closesSessionWhenAttributesMissing() throws IOException {
    WebSocketSession session = mock(WebSocketSession.class);
    when(session.getAttributes()).thenReturn(Map.of());
    when(session.getId()).thenReturn("test-session");

    UpstreamJsonClient upstreamJson = mock(UpstreamJsonClient.class);
    RelayManager connections = mock(RelayManager.class);
    CdpWebSocketHandler handler = new CdpWebSocketHandler(upstreamJson, connections, 1024);

    handler.afterConnectionEstablished(session);

    verify(session).close(argThat(cs -> cs.getCode() == 1011));
    verifyNoInteractions(connections);
  }

  @Test
  void afterConnectionEstablished_closesOnUpstreamResolutionFailure() throws IOException {
    WebSocketSession session = mock(WebSocketSession.class);
    Map<String, Object> attributes = createAttributes();

    SlotView slot = mock(SlotView.class);
    when(slot.slotId()).thenReturn("test-slot");
    when(slot.contextId()).thenReturn("test-context");
    when(slot.chromeHttpBase()).thenReturn("http://chrome:9222");
    attributes.put(CdpWebSocketHandler.ATTR_SLOT, slot);

    CdpRelayHooks hooks = mock(CdpRelayHooks.class);
    attributes.put(CdpWebSocketHandler.ATTR_HOOKS, hooks);

    when(session.getAttributes()).thenReturn(attributes);
    when(session.getId()).thenReturn("test-session");

    UpstreamJsonClient upstreamJson = mock(UpstreamJsonClient.class);
    when(upstreamJson.browserWsUrl("http://chrome:9222"))
        .thenThrow(new ChromeUpstreamException("Connection refused", "detail", null));

    RelayManager connections = mock(RelayManager.class);
    CdpWebSocketHandler handler = new CdpWebSocketHandler(upstreamJson, connections, 1024);

    assertDoesNotThrow(() -> handler.afterConnectionEstablished(session));

    verify(session).close(argThat(cs -> cs.getCode() == 1011));
  }

  @Test
  void afterConnectionEstablished_registersConnectionAndOpensUpstream() throws Exception {
    WebSocketSession session = mock(WebSocketSession.class);
    Map<String, Object> attributes = createAttributes();

    SlotView slot = mock(SlotView.class);
    when(slot.slotId()).thenReturn("test-slot");
    when(slot.contextId()).thenReturn("test-context");
    when(slot.chromeHttpBase()).thenReturn("http://chrome:9222");
    attributes.put(CdpWebSocketHandler.ATTR_SLOT, slot);

    CdpRelayHooks hooks = mock(CdpRelayHooks.class);
    attributes.put(CdpWebSocketHandler.ATTR_HOOKS, hooks);
    attributes.put(CdpWebSocketHandler.ATTR_TARGET_ID, "test-target");
    attributes.put(CdpWebSocketHandler.ATTR_USER, "test-user");

    when(session.getAttributes()).thenReturn(attributes);
    when(session.getId()).thenReturn("test-session");

    UpstreamJsonClient upstreamJson = mock(UpstreamJsonClient.class);
    when(upstreamJson.browserWsUrl("http://chrome:9222")).thenReturn("ws://chrome:9222");

    RelayManager connections = mock(RelayManager.class);
    CdpWebSocketHandler handler = new CdpWebSocketHandler(upstreamJson, connections, 1024);

    assertDoesNotThrow(() -> handler.afterConnectionEstablished(session));
  }

  @Test
  void afterConnectionEstablished_closesBridgeWhenUpstreamOpenFails() throws IOException {
    WebSocketSession session = mock(WebSocketSession.class);
    Map<String, Object> attributes = createAttributes();

    SlotView slot = mock(SlotView.class);
    when(slot.slotId()).thenReturn("test-slot");
    when(slot.contextId()).thenReturn("test-context");
    when(slot.chromeHttpBase()).thenReturn("http://chrome:9222");
    attributes.put(CdpWebSocketHandler.ATTR_SLOT, slot);
    attributes.put(CdpWebSocketHandler.ATTR_HOOKS, mock(CdpRelayHooks.class));

    when(session.getAttributes()).thenReturn(attributes);
    when(session.getId()).thenReturn("test-session");

    UpstreamJsonClient upstreamJson = mock(UpstreamJsonClient.class);
    when(upstreamJson.browserWsUrl("http://chrome:9222")).thenReturn("ws://chrome:9222");
    CdpWebSocketHandler handler =
        new CdpWebSocketHandler(upstreamJson, mock(RelayManager.class), 1024);

    try (MockedStatic<UpstreamConnection> upstream = mockStatic(UpstreamConnection.class)) {
      upstream
          .when(() -> UpstreamConnection.open(any(), any(), anyLong()))
          .thenReturn(CompletableFuture.failedFuture(new IOException("upstream refused")));

      assertDoesNotThrow(() -> handler.afterConnectionEstablished(session));

      verify(session, atLeastOnce()).close(argThat(cs -> cs.getCode() == 1011));
    }
  }

  @Test
  void afterConnectionEstablished_pageBridgeHttpsBaseUsesWss() throws IOException {
    ArgumentCaptor<URI> uri = ArgumentCaptor.forClass(URI.class);
    WebSocketSession session = pageBridgeSession("https://chrome:9222");

    try (MockedStatic<UpstreamConnection> upstream = mockStatic(UpstreamConnection.class)) {

      upstream
          .when(() -> UpstreamConnection.open(any(), any(), anyLong()))
          .thenReturn(new CompletableFuture<>());

      assertDoesNotThrow(() -> handlerWithMockedDeps().afterConnectionEstablished(session));

      upstream.verify(() -> UpstreamConnection.open(uri.capture(), any(), anyLong()));
      assertEquals("wss://chrome:9222/devtools/page/test-target", uri.getValue().toString());
    }
  }

  @Test
  void afterConnectionEstablished_pageBridgeWsBasePassesThrough() throws IOException {
    ArgumentCaptor<URI> uri = ArgumentCaptor.forClass(URI.class);
    WebSocketSession session = pageBridgeSession("ws://chrome:9222");

    try (MockedStatic<UpstreamConnection> upstream = mockStatic(UpstreamConnection.class)) {
      upstream
          .when(() -> UpstreamConnection.open(any(), any(), anyLong()))
          .thenReturn(new CompletableFuture<>());

      assertDoesNotThrow(() -> handlerWithMockedDeps().afterConnectionEstablished(session));

      upstream.verify(() -> UpstreamConnection.open(uri.capture(), any(), anyLong()));
      assertEquals("ws://chrome:9222/devtools/page/test-target", uri.getValue().toString());
    }
  }

  @Test
  void handleTextMessage_closeFailureOnMissingConnectionIsSwallowed() throws IOException {
    WebSocketSession session = mock(WebSocketSession.class);
    when(session.getAttributes()).thenReturn(createAttributes());
    when(session.getId()).thenReturn("test-session");

    doThrow(new IllegalStateException("already closed"))
        .when(session)
        .close(any(CloseStatus.class));

    CdpWebSocketHandler handler =
        new CdpWebSocketHandler(mock(UpstreamJsonClient.class), mock(RelayManager.class), 1024);

    assertDoesNotThrow(() -> handler.handleTextMessage(session, new TextMessage("test")));
  }

  private static WebSocketSession pageBridgeSession(String chromeHttpBase) {
    WebSocketSession session = mock(WebSocketSession.class);
    Map<String, Object> attributes = new HashMap<>();

    SlotView slot = mock(SlotView.class);
    when(slot.slotId()).thenReturn("test-slot");
    when(slot.contextId()).thenReturn("test-context");
    when(slot.chromeHttpBase()).thenReturn(chromeHttpBase);
    attributes.put(CdpWebSocketHandler.ATTR_SLOT, slot);
    attributes.put(CdpWebSocketHandler.ATTR_HOOKS, mock(CdpRelayHooks.class));
    attributes.put(CdpWebSocketHandler.ATTR_TARGET_ID, "test-target");
    attributes.put(CdpWebSocketHandler.ATTR_USER, "test-user");

    when(session.getAttributes()).thenReturn(attributes);
    when(session.getId()).thenReturn("test-session");
    return session;
  }

  private static CdpWebSocketHandler handlerWithMockedDeps() {
    return new CdpWebSocketHandler(mock(UpstreamJsonClient.class), mock(RelayManager.class), 1024);
  }

  @Test
  void handleTextMessage_routesToConnection() {
    WebSocketSession session = mock(WebSocketSession.class);
    Map<String, Object> attributes = createAttributes();

    RelayConnection connection = mock(RelayConnection.class);
    attributes.put("relay.connection", connection);

    when(session.getAttributes()).thenReturn(attributes);

    UpstreamJsonClient upstreamJson = mock(UpstreamJsonClient.class);
    RelayManager connections = mock(RelayManager.class);
    CdpWebSocketHandler handler = new CdpWebSocketHandler(upstreamJson, connections, 1024);

    handler.handleTextMessage(session, new TextMessage("{\"id\":1,\"method\":\"Test\"}"));

    verify(connection).onDownstreamText("{\"id\":1,\"method\":\"Test\"}");
  }

  @Test
  void handleTextMessage_closesWhenNoConnection() throws IOException {
    WebSocketSession session = mock(WebSocketSession.class);
    Map<String, Object> attributes = createAttributes();
    when(session.getAttributes()).thenReturn(attributes);
    when(session.getId()).thenReturn("test-session");

    UpstreamJsonClient upstreamJson = mock(UpstreamJsonClient.class);
    RelayManager connections = mock(RelayManager.class);
    CdpWebSocketHandler handler = new CdpWebSocketHandler(upstreamJson, connections, 1024);

    handler.handleTextMessage(session, new TextMessage("test"));

    verify(session, atLeastOnce()).close(argThat(cs -> cs.getCode() == 1011));
  }

  @Test
  void handleTransportError_closesBothWhenConnectionExists() {
    WebSocketSession session = mock(WebSocketSession.class);
    Map<String, Object> attributes = createAttributes();

    RelayConnection connection = mock(RelayConnection.class);
    attributes.put("relay.connection", connection);

    when(session.getAttributes()).thenReturn(attributes);
    when(session.getId()).thenReturn("test-session");

    UpstreamJsonClient upstreamJson = mock(UpstreamJsonClient.class);
    RelayManager connections = mock(RelayManager.class);
    CdpWebSocketHandler handler = new CdpWebSocketHandler(upstreamJson, connections, 1024);

    handler.handleTransportError(session, new IOException("Connection reset"));

    verify(connection).closeBoth(1011, "downstream transport error");
  }

  @Test
  void handleTransportError_closesSessionWhenNoConnection() throws IOException {
    WebSocketSession session = mock(WebSocketSession.class);
    Map<String, Object> attributes = createAttributes();
    when(session.getAttributes()).thenReturn(attributes);
    when(session.getId()).thenReturn("test-session");

    UpstreamJsonClient upstreamJson = mock(UpstreamJsonClient.class);
    RelayManager connections = mock(RelayManager.class);
    CdpWebSocketHandler handler = new CdpWebSocketHandler(upstreamJson, connections, 1024);

    handler.handleTransportError(session, new RuntimeException("Error"));

    verify(session, atLeastOnce()).close(argThat(cs -> cs.getCode() == 1011));
  }

  @Test
  void afterConnectionClosed_unregistersAndClosesConnection() {
    WebSocketSession session = mock(WebSocketSession.class);
    Map<String, Object> attributes = createAttributes();

    RelayConnection connection = mock(RelayConnection.class);
    attributes.put("relay.connection", connection);

    when(session.getAttributes()).thenReturn(attributes);
    when(session.getId()).thenReturn("test-session");

    UpstreamJsonClient upstreamJson = mock(UpstreamJsonClient.class);
    RelayManager connections = mock(RelayManager.class);
    CdpWebSocketHandler handler = new CdpWebSocketHandler(upstreamJson, connections, 1024);

    handler.afterConnectionClosed(session, new CloseStatus(1000, "normal"));

    verify(connection).closeBoth(1000, "client disconnected");
  }

  @Test
  void afterConnectionClosed_returnsEarlyWhenNoConnection() {
    WebSocketSession session = mock(WebSocketSession.class);
    Map<String, Object> attributes = createAttributes();
    when(session.getAttributes()).thenReturn(attributes);
    when(session.getId()).thenReturn("test-session");

    UpstreamJsonClient upstreamJson = mock(UpstreamJsonClient.class);
    RelayManager connections = mock(RelayManager.class);
    CdpWebSocketHandler handler = new CdpWebSocketHandler(upstreamJson, connections, 1024);

    handler.afterConnectionClosed(session, new CloseStatus(1000, "normal"));

    verifyNoInteractions(connections);
  }
}
