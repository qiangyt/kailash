/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.agent.execute;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import com.wxcount.common.exception.ConflictException;
import com.wxcount.common.exception.NotFoundException;
import com.wxcount.common.exception.ServiceUnavailableException;
import com.wxcount.common.exception.UnauthorizedException;
import com.wxcount.kailash.cdprelay.remote.dto.AgentHeartbeatRequest;
import com.wxcount.kailash.cdprelay.remote.dto.AgentPollResponse;
import com.wxcount.kailash.cdprelay.remote.dto.AgentRegisterRequest;
import com.wxcount.kailash.cdprelay.remote.dto.AgentRegisterResponse;
import com.wxcount.kailash.cdprelay.remote.dto.AgentResultRequest;
import com.wxcount.kailash.cdprelay.remote.dto.AgentSnapshotsResponse;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AgentDataplaneClientTest {

  private static final String TOKEN_1 = "tok-1";
  private static final String TOKEN_2 = "tok-2";

  private FakeControlPlane controlPlane;
  private AgentDataplaneClient client;

  @BeforeEach
  void setUp() throws IOException {
    controlPlane = new FakeControlPlane();
    client =
        new AgentDataplaneClient(controlPlane.baseUrl(), "agent-1", "pw", Duration.ofSeconds(5));
  }

  @AfterEach
  void tearDown() {
    controlPlane.close();
  }

  @Test
  void endpointsRoundTripWithSingleLogin() {
    AgentRegisterRequest registerRequest = new AgentRegisterRequest(List.of());
    AgentHeartbeatRequest heartbeatRequest = new AgentHeartbeatRequest(List.of());

    AgentRegisterResponse registerResponse = client.register(registerRequest);
    client.heartbeat(heartbeatRequest);
    AgentPollResponse pollResponse = client.poll(7);
    client.result("op-1", new AgentResultRequest("SUCCEEDED", "{}"));
    AgentSnapshotsResponse snapshots = client.snapshots();

    assertThat(registerResponse.agentId()).isEqualTo("agent-1");
    assertThat(registerResponse.heartbeatIntervalSeconds()).isEqualTo(10);
    assertThat(pollResponse.operation()).isNull();
    assertThat(snapshots.refs()).containsExactly("ref-a", "ref-b");

    assertThat(controlPlane.loginCount()).isEqualTo(1);
    assertThat(controlPlane.authorizations())
        .containsExactly(
            "Bearer " + TOKEN_1,
            "Bearer " + TOKEN_1,
            "Bearer " + TOKEN_1,
            "Bearer " + TOKEN_1,
            "Bearer " + TOKEN_1);
    assertThat(controlPlane.bodies(AgentDataplaneClient.POLL_PATH))
        .containsExactly("{\"waitSeconds\":7}");
    assertThat(controlPlane.bodies(AgentDataplaneClient.RESULT_PATH + "op-1/result"))
        .containsExactly("{\"status\":\"SUCCEEDED\",\"result\":\"{}\"}");
    assertThat(controlPlane.paths())
        .contains(
            AgentDataplaneClient.REGISTER_PATH,
            AgentDataplaneClient.HEARTBEAT_PATH,
            AgentDataplaneClient.POLL_PATH);
  }

  @Test
  void post401ReloginAndRetryOnce() {
    controlPlane.program(AgentDataplaneClient.POLL_PATH, 401, 200);

    AgentPollResponse response = client.poll(1);

    assertThat(response.operation()).isNull();
    assertThat(controlPlane.loginCount()).isEqualTo(2);

    assertThat(controlPlane.authorizations())
        .containsExactly("Bearer " + TOKEN_1, "Bearer " + TOKEN_2);
  }

  @Test
  void snapshotsGet401ReloginAndRetryOnce() {
    controlPlane.program(AgentDataplaneClient.SNAPSHOTS_PATH, 401, 200);

    AgentSnapshotsResponse response = client.snapshots();

    assertThat(response.refs()).containsExactly("ref-a", "ref-b");
    assertThat(controlPlane.loginCount()).isEqualTo(2);
    assertThat(controlPlane.authorizations())
        .containsExactly("Bearer " + TOKEN_1, "Bearer " + TOKEN_2);
  }

  @Test
  void second401SurfacesInsteadOfLooping() {
    controlPlane.program(AgentDataplaneClient.POLL_PATH, 401, 401);

    assertThatThrownBy(() -> client.poll(1)).isInstanceOf(UnauthorizedException.class);

    assertThat(controlPlane.loginCount()).isEqualTo(2);
    assertThat(controlPlane.requestCount(AgentDataplaneClient.POLL_PATH)).isEqualTo(2);
  }

  @Test
  void conflictStatusRebuiltAsConflictException() {
    controlPlane.program(AgentDataplaneClient.RESULT_PATH + "op-1/result", 409, 409);

    assertThatThrownBy(() -> client.result("op-1", new AgentResultRequest("FAILED", "x")))
        .isInstanceOfSatisfying(
            ConflictException.class,
            e -> assertThat(e.getMessage()).contains("agent operation conflict"));
  }

  @Test
  void notFoundStatusRebuiltAsNotFoundException() {
    controlPlane.program(AgentDataplaneClient.SNAPSHOTS_PATH, 404, 404);

    assertThatThrownBy(() -> client.snapshots())
        .isInstanceOf(NotFoundException.class)
        .hasMessageContaining("agent operation conflict");
  }

  @Test
  void connectFailureBecomesServiceUnavailable() {

    client.authorization();
    controlPlane.close();

    assertThatThrownBy(() -> client.poll(1))
        .isInstanceOf(ServiceUnavailableException.class)
        .hasMessageContaining(AgentDataplaneClient.POLL_PATH);
  }

  @Test
  void loginFailureBecomesServiceUnavailable() {

    controlPlane.failLogin(503);

    assertThatThrownBy(() -> client.poll(1))
        .isInstanceOf(ServiceUnavailableException.class)
        .hasMessageContaining("control plane login failed with HTTP 503");

    assertThat(controlPlane.requestCount(AgentDataplaneClient.POLL_PATH)).isZero();
  }

  @Test
  void loginResponseWithoutTokenRejected() {
    controlPlane.loginReturnsBlankToken();

    assertThatThrownBy(() -> client.poll(1))
        .isInstanceOf(ServiceUnavailableException.class)
        .hasMessageContaining("no token");
  }

  @Test
  void loginNetworkFailureBecomesServiceUnavailable() {

    controlPlane.abruptLogin();

    assertThatThrownBy(() -> client.poll(1)).isInstanceOf(ServiceUnavailableException.class);
  }

  @Test
  void authorizationTriggersLoginWhenTokenAbsent() {
    assertThat(client.authorization()).isEqualTo("Bearer " + TOKEN_1);
    assertThat(controlPlane.loginCount()).isEqualTo(1);
  }

  private static final class FakeControlPlane {

    private final HttpServer server;
    private final Map<String, List<Integer>> statusScripts = new ConcurrentHashMap<>();
    private final Map<String, List<String>> bodiesByPath = new ConcurrentHashMap<>();
    private final List<String> authorizations = new ArrayList<>();
    private final List<String> paths = new ArrayList<>();
    private volatile int loginStatus = 200;
    private volatile boolean loginBlankToken;
    private volatile boolean loginAbrupt;
    private volatile int loginCount;

    FakeControlPlane() throws IOException {
      server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
      server.createContext("/", this::handle);
      server.start();
    }

    String baseUrl() {
      return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    void program(String path, int firstStatus, int secondStatus) {
      statusScripts.put(path, new ArrayList<>(List.of(firstStatus, secondStatus)));
    }

    void failLogin(int status) {
      loginStatus = status;
    }

    void loginReturnsBlankToken() {
      loginBlankToken = true;
    }

    void abruptLogin() {
      loginAbrupt = true;
    }

    int loginCount() {
      return loginCount;
    }

    List<String> authorizations() {
      return List.copyOf(authorizations);
    }

    List<String> paths() {
      return List.copyOf(paths);
    }

    List<String> bodies(String path) {
      return List.copyOf(bodiesByPath.getOrDefault(path, List.of()));
    }

    int requestCount(String path) {
      return bodiesByPath.getOrDefault(path, List.of()).size();
    }

    private void handle(HttpExchange exchange) throws IOException {
      String path = exchange.getRequestURI().getPath();
      paths.add(path);
      String authorization = exchange.getRequestHeaders().getFirst("Authorization");
      if (authorization != null) {
        authorizations.add(authorization);
      }
      byte[] requestBody = exchange.getRequestBody().readAllBytes();
      bodiesByPath.computeIfAbsent(path, key -> new ArrayList<>()).add(body(requestBody));

      if (AgentDataplaneClient.LOGIN_PATH.equals(path)) {
        respondLogin(exchange);
        return;
      }
      int status = nextStatus(path);
      respond(exchange, status, status >= 200 && status < 300 ? successBody(path) : errorBody());
    }

    private void respondLogin(HttpExchange exchange) throws IOException {
      loginCount++;
      if (loginAbrupt) {
        exchange.close();
        return;
      }
      if (loginStatus != 200) {

        respond(exchange, loginStatus, "{\"error\":\"login rejected\"}");
        return;
      }
      String token = loginBlankToken ? "" : TOKEN_1;

      if (loginCount >= 2) {
        token = TOKEN_2;
      }
      respond(exchange, 200, "{\"token\":\"" + token + "\"}");
    }

    private int nextStatus(String path) {
      List<Integer> script = statusScripts.get(path);
      if (script == null || script.isEmpty()) {
        return 200;
      }
      return script.size() == 1 ? script.get(0) : script.remove(0);
    }

    private String successBody(String path) {
      if (AgentDataplaneClient.REGISTER_PATH.equals(path)) {
        return "{\"agentId\":\"agent-1\",\"heartbeatIntervalSeconds\":10,\"sdkVersion\":\"1.0.0\"}";
      }
      if (AgentDataplaneClient.POLL_PATH.equals(path)) {
        return "{\"operation\":null}";
      }
      if (AgentDataplaneClient.SNAPSHOTS_PATH.equals(path)) {
        return "{\"refs\":[\"ref-a\",\"ref-b\"]}";
      }

      return "";
    }

    private static String errorBody() {
      return "{\"message\":\"agent operation conflict\",\"messageKey\":\"kailash.agent.operation.conflict\"}";
    }

    private static String body(byte[] raw) {
      return raw == null ? "" : new String(raw, StandardCharsets.UTF_8);
    }

    private static void respond(HttpExchange exchange, int status, String body) throws IOException {
      byte[] payload = body.getBytes(StandardCharsets.UTF_8);
      exchange.getResponseHeaders().add("Content-Type", "application/json");
      exchange.sendResponseHeaders(status, payload.length == 0 ? -1 : payload.length);
      if (payload.length > 0) {
        exchange.getResponseBody().write(payload);
      }
      exchange.close();
    }

    void close() {
      server.stop(0);
    }
  }
}
