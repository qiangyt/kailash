/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.config;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletResponse;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import tools.jackson.databind.ObjectMapper;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName(
    "RequestSizeLimitFilter: declared body over 64MB -> 413 and the Filter chain is not entered")
class RequestSizeLimitFilterTest {

  private static final ObjectMapper JSON = new ObjectMapper();

  private static final class SizedRequest extends MockHttpServletRequest {
    private final long contentLengthLong;

    private SizedRequest(long contentLengthLong) {
      this.contentLengthLong = contentLengthLong;
    }

    @Override
    public long getContentLengthLong() {
      return contentLengthLong;
    }
  }

  private static final class RecordingChain implements FilterChain {
    private boolean called;

    @Override
    public void doFilter(ServletRequest request, ServletResponse response) {
      called = true;
    }
  }

  @Test
  @DisplayName(
      "Content-Length = 64MB + 1 -> 413, chain.doFilter not called, body carries KAILASH-4001/messageKey")
  void justOverLimit_returns413AndChainNotCalled() throws Exception {
    RequestSizeLimitFilter filter = new RequestSizeLimitFilter(new ObjectMapper());
    MockHttpServletResponse response = new MockHttpServletResponse();
    RecordingChain chain = new RecordingChain();

    filter.doFilter(new SizedRequest(RequestSizeLimitFilter.MAX_BODY_BYTES + 1), response, chain);

    assertThat(response.getStatus()).isEqualTo(413);
    assertThat(chain.called).isFalse();
    assertThat(response.getContentType()).isEqualTo("application/json");
    var body = JSON.readTree(response.getContentAsString());
    assertThat(body.get("code").asText()).isEqualTo("KAILASH-4001");
    assertThat(body.get("messageKey").asText()).isEqualTo("kailash.invalid_argument");
    assertThat(body.get("message").asText()).contains("64MB");
  }

  @Test
  @DisplayName(
      "Content-Length = 67108865 (brief-verified value) -> 413 and the Filter chain is not entered")
  void overLimit_returns413AndChainNotCalled() throws Exception {
    RequestSizeLimitFilter filter = new RequestSizeLimitFilter(new ObjectMapper());
    MockHttpServletResponse response = new MockHttpServletResponse();
    RecordingChain chain = new RecordingChain();

    filter.doFilter(new SizedRequest(67108865L), response, chain);

    assertThat(response.getStatus()).isEqualTo(413);
    assertThat(chain.called).isFalse();
  }

  @Test
  @DisplayName(
      "Content-Length = 64MB (boundary exactly at the limit) -> passes, chain.doFilter called")
  void boundaryExactlyMax_passes() throws Exception {
    RequestSizeLimitFilter filter = new RequestSizeLimitFilter(new ObjectMapper());
    MockHttpServletResponse response = new MockHttpServletResponse();
    RecordingChain chain = new RecordingChain();

    filter.doFilter(new SizedRequest(RequestSizeLimitFilter.MAX_BODY_BYTES), response, chain);

    assertThat(chain.called).isTrue();
    assertThat(response.getStatus()).isEqualTo(200);
  }

  @Test
  @DisplayName(
      "Content-Length = -1 (chunked, no declared length) -> passes (a known trade-off of declared-length interception)")
  void chunkedNoDeclaredLength_passes() throws Exception {
    RequestSizeLimitFilter filter = new RequestSizeLimitFilter(new ObjectMapper());
    MockHttpServletResponse response = new MockHttpServletResponse();
    RecordingChain chain = new RecordingChain();

    filter.doFilter(new SizedRequest(-1L), response, chain);

    assertThat(chain.called).isTrue();
    assertThat(response.getStatus()).isEqualTo(200);
  }

  @Test
  @DisplayName("regular small request body (no Content-Length header; mock default -1) -> passes")
  void regularRequest_passes() throws Exception {
    RequestSizeLimitFilter filter = new RequestSizeLimitFilter(new ObjectMapper());
    MockHttpServletResponse response = new MockHttpServletResponse();
    RecordingChain chain = new RecordingChain();

    filter.doFilter(new MockHttpServletRequest(), response, chain);

    assertThat(chain.called).isTrue();
    assertThat(response.getStatus()).isEqualTo(200);
  }
}
