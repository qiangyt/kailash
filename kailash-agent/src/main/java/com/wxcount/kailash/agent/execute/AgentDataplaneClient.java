/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.agent.execute;

import com.wxcount.common.exception.ServiceUnavailableException;
import com.wxcount.common.exception.UnauthorizedException;
import com.wxcount.kailash.cdprelay.remote.RemoteErrors;
import com.wxcount.kailash.cdprelay.remote.dto.AgentHeartbeatRequest;
import com.wxcount.kailash.cdprelay.remote.dto.AgentPollRequest;
import com.wxcount.kailash.cdprelay.remote.dto.AgentPollResponse;
import com.wxcount.kailash.cdprelay.remote.dto.AgentRegisterRequest;
import com.wxcount.kailash.cdprelay.remote.dto.AgentRegisterResponse;
import com.wxcount.kailash.cdprelay.remote.dto.AgentResultRequest;
import com.wxcount.kailash.cdprelay.remote.dto.AgentSnapshotsResponse;
import com.wxcount.kailash.sdk.dto.LoginRequest;
import com.wxcount.kailash.sdk.dto.LoginResult;
import com.wxcount.kailash.sdk.error.KailashErrorCode;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.locks.ReentrantLock;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.util.StringUtils;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

@Slf4j
public class AgentDataplaneClient {

  static final String LOGIN_PATH = "/api/auth/login";

  static final String REGISTER_PATH = "/api/internal/dataplane/agents/register";
  static final String HEARTBEAT_PATH = "/api/internal/dataplane/agents/heartbeat";
  static final String POLL_PATH = "/api/internal/dataplane/agents/operations:poll";
  static final String RESULT_PATH = "/api/internal/dataplane/agents/operations/";
  static final String SNAPSHOTS_PATH = "/api/internal/dataplane/agents/snapshots";

  private final RestClient restClient;
  private final AtomicReference<String> serviceToken = new AtomicReference<>();
  private final ReentrantLock loginLock = new ReentrantLock();
  private final String username;
  private final String password;

  @SuppressWarnings("PMD.CloseResource")
  public AgentDataplaneClient(
      String controlPlaneUrl, String username, String password, Duration timeout) {
    HttpClient httpClient = HttpClient.newBuilder().connectTimeout(timeout).build();
    JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClient);
    requestFactory.setReadTimeout(timeout);
    this.restClient =
        RestClient.builder().baseUrl(controlPlaneUrl).requestFactory(requestFactory).build();
    this.username = username;
    this.password = password;
  }

  String authorization() {
    return "Bearer " + serviceToken();
  }

  public AgentRegisterResponse register(AgentRegisterRequest request) {
    return post(REGISTER_PATH, request, AgentRegisterResponse.class);
  }

  public void heartbeat(AgentHeartbeatRequest request) {
    post(HEARTBEAT_PATH, request, Void.class);
  }

  public AgentPollResponse poll(int waitSeconds) {
    return post(POLL_PATH, new AgentPollRequest(waitSeconds), AgentPollResponse.class);
  }

  public void result(String operationId, AgentResultRequest request) {
    post(RESULT_PATH + operationId + "/result", request, Void.class);
  }

  public AgentSnapshotsResponse snapshots() {
    try {
      return getOnce(SNAPSHOTS_PATH, AgentSnapshotsResponse.class);
    } catch (UnauthorizedException e) {
      log.info(
          "[kailash-agent] control plane request returned 401; login and retry once, path={}",
          SNAPSHOTS_PATH);
      refresh();
      return getOnce(SNAPSHOTS_PATH, AgentSnapshotsResponse.class);
    }
  }

  private <T> T getOnce(String path, Class<T> responseType) {
    long startedNanos = System.nanoTime();
    log.debug("[kailash-agent] control plane request start, path={}", path);
    try {
      T response =
          restClient
              .get()
              .uri(path)
              .header(HttpHeaders.AUTHORIZATION, authorization())
              .retrieve()
              .onStatus(
                  status -> !status.is2xxSuccessful(),
                  (httpRequest, httpResponse) -> {
                    int status = httpResponse.getStatusCode().value();
                    String message = ControlPlaneErrorBody.message(httpResponse, status);
                    log.debug(
                        "[kailash-agent] control plane request rejected, path={}, status={}",
                        path,
                        status);
                    throw RemoteErrors.toException(status, null, message);
                  })
              .requiredBody(responseType);
      log.debug(
          "[kailash-agent] control plane request succeeded, path={}, elapsedMs={}",
          path,
          elapsedMillis(startedNanos));
      return response;
    } catch (ResourceAccessException e) {
      log.debug(
          "[kailash-agent] control plane request failed, path={}, elapsedMs={}",
          path,
          elapsedMillis(startedNanos),
          e);
      throw new ServiceUnavailableException(
          KailashErrorCode.SERVICE_UNAVAILABLE, "control plane request failed: " + path, e);
    }
  }

  private <T> T post(String path, Object requestBody, Class<T> responseType) {
    try {
      return postOnce(path, requestBody, responseType);
    } catch (UnauthorizedException e) {
      log.info(
          "[kailash-agent] control plane request returned 401; login and retry once, path={}",
          path);
      refresh();
      return postOnce(path, requestBody, responseType);
    }
  }

  private <T> T postOnce(String path, Object requestBody, Class<T> responseType) {
    long startedNanos = System.nanoTime();
    log.debug("[kailash-agent] control plane request start, path={}", path);
    try {
      RestClient.ResponseSpec spec =
          restClient
              .post()
              .uri(path)
              .contentType(MediaType.APPLICATION_JSON)
              .header(HttpHeaders.AUTHORIZATION, authorization())
              .body(requestBody)
              .retrieve()
              .onStatus(
                  status -> !status.is2xxSuccessful(),
                  (httpRequest, httpResponse) -> {
                    int status = httpResponse.getStatusCode().value();
                    String message = ControlPlaneErrorBody.message(httpResponse, status);
                    log.debug(
                        "[kailash-agent] control plane request rejected, path={}, status={}",
                        path,
                        status);
                    throw RemoteErrors.toException(status, null, message);
                  });

      T response =
          responseType == Void.class ? spec.body(responseType) : spec.requiredBody(responseType);
      log.debug(
          "[kailash-agent] control plane request succeeded, path={}, elapsedMs={}",
          path,
          elapsedMillis(startedNanos));
      return response;
    } catch (ResourceAccessException e) {
      log.debug(
          "[kailash-agent] control plane request failed, path={}, elapsedMs={}",
          path,
          elapsedMillis(startedNanos),
          e);
      throw new ServiceUnavailableException(
          KailashErrorCode.SERVICE_UNAVAILABLE, "control plane request failed: " + path, e);
    }
  }

  private String serviceToken() {
    String current = serviceToken.get();
    if (StringUtils.hasText(current)) {
      return current;
    }
    loginLock.lock();
    try {
      current = serviceToken.get();
      if (StringUtils.hasText(current)) {
        return current;
      }
      return loginLocked();
    } finally {
      loginLock.unlock();
    }
  }

  private void refresh() {
    loginLock.lock();
    try {
      serviceToken.set(null);
      loginLocked();
    } finally {
      loginLock.unlock();
    }
  }

  private String loginLocked() {
    long startedNanos = System.nanoTime();
    try {
      LoginResult result =
          restClient
              .post()
              .uri(LOGIN_PATH)
              .contentType(MediaType.APPLICATION_JSON)
              .body(new LoginRequest(username, password))
              .retrieve()
              .onStatus(
                  status -> !status.is2xxSuccessful(),
                  (httpRequest, httpResponse) -> {
                    int status = httpResponse.getStatusCode().value();
                    String message = ControlPlaneErrorBody.message(httpResponse, status);
                    throw new ServiceUnavailableException(
                        KailashErrorCode.SERVICE_UNAVAILABLE,
                        message != null
                            ? message
                            : "control plane login failed with HTTP " + status);
                  })
              .requiredBody(LoginResult.class);
      if (!StringUtils.hasText(result.token())) {
        throw new ServiceUnavailableException(
            KailashErrorCode.SERVICE_UNAVAILABLE, "control plane login response has no token");
      }
      serviceToken.set(result.token());
      log.info(
          "[kailash-agent] control plane login succeeded, username={}, elapsedMs={}",
          username,
          elapsedMillis(startedNanos));
      return result.token();
    } catch (RestClientException e) {
      log.debug(
          "[kailash-agent] control plane login failed, elapsedMs={}",
          elapsedMillis(startedNanos),
          e);
      throw new ServiceUnavailableException(
          KailashErrorCode.SERVICE_UNAVAILABLE, "control plane login failed", e);
    }
  }

  private static long elapsedMillis(long startedNanos) {
    return (System.nanoTime() - startedNanos) / 1_000_000;
  }
}
