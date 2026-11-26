/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.config;

import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.kailash.engine.auth.AuthProperties;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName(
    "SecurityHeadersFilter: mode-aware CSP (external allowlists the iam connect-src, local unchanged)")
class SecurityHeadersFilterTest {

  private static String contentSecurityPolicyOf(AuthProperties props) throws Exception {
    SecurityHeadersFilter filter = new SecurityHeadersFilter(props);
    MockHttpServletResponse response = new MockHttpServletResponse();
    filter.doFilter(new MockHttpServletRequest(), response, new MockFilterChain());
    assertThat(response.getHeader("X-Content-Type-Options")).isEqualTo("nosniff");
    assertThat(response.getHeader("X-Frame-Options")).isEqualTo("DENY");
    return response.getHeader("Content-Security-Policy");
  }

  private static AuthProperties props(String mode, String webAuthority) {
    AuthProperties props = new AuthProperties();
    props.setMode(mode);
    if (webAuthority != null) {
      props.getExternal().setWebAuthority(webAuthority);
    }
    return props;
  }

  @Test
  @DisplayName("local mode -> CSP verbatim original value (zero behavior change)")
  void localMode_cspExactOriginal() throws Exception {
    assertThat(contentSecurityPolicyOf(props("local", null))).isEqualTo(SecurityHeadersFilter.CSP);
  }

  @Test
  @DisplayName("default mode (unset) -> CSP verbatim original value")
  void defaultMode_cspExactOriginal() throws Exception {
    assertThat(contentSecurityPolicyOf(props(null, null))).isEqualTo(SecurityHeadersFilter.CSP);
  }

  @Test
  @DisplayName(
      "external + web-authority (explicit port) -> appends connect-src 'self' + origin (the main"
          + " assertion of the M3-P3 fix)")
  void externalWithWebAuthority_appendsConnectSrc() throws Exception {
    assertThat(contentSecurityPolicyOf(props("external", "http://127.0.0.1:28170")))
        .isEqualTo(SecurityHeadersFilter.CSP + "; connect-src 'self' http://127.0.0.1:28170");
  }

  @Test
  @DisplayName(
      "external + web-authority (no port) -> origin = scheme://host (an omitted port is not written as :-1)")
  void externalWithWebAuthorityNoPort_originOmitsPort() throws Exception {
    assertThat(contentSecurityPolicyOf(props("external", "https://iam.example.com")))
        .isEqualTo(SecurityHeadersFilter.CSP + "; connect-src 'self' https://iam.example.com");
  }

  @Test
  @DisplayName(
      "external + web-authority (with a path) -> origin drops the path (a CSP source takes scheme+host+port only)")
  void externalWithWebAuthorityPath_originDropsPath() throws Exception {
    assertThat(contentSecurityPolicyOf(props("external", "http://iam.example.com:28080/base/path")))
        .isEqualTo(SecurityHeadersFilter.CSP + "; connect-src 'self' http://iam.example.com:28080");
  }

  @Test
  @DisplayName(
      "external + web-authority unset -> CSP unchanged (a legitimate state for pure-API deployments)")
  void externalWithoutWebAuthority_cspUnchanged() throws Exception {
    assertThat(contentSecurityPolicyOf(props("external", null)))
        .isEqualTo(SecurityHeadersFilter.CSP);
  }

  @Test
  @DisplayName(
      "local + web-authority configured -> CSP still verbatim original (zero behavior change in"
          + " local; the key is consumed only under external)")
  void localModeWithWebAuthority_cspUnchanged() throws Exception {
    assertThat(contentSecurityPolicyOf(props("local", "http://127.0.0.1:28170")))
        .isEqualTo(SecurityHeadersFilter.CSP);
  }

  @Test
  @DisplayName(
      "external + web-authority invalid URL -> filter-construction InternalErrorException"
          + " (defensive fail-fast -- the bind phase already intercepts)")
  void externalWithInvalidWebAuthority_failsFastAtConstruction() {

    assertThatThrownBy(() -> new SecurityHeadersFilter(props("external", "localhost:28080")))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("kailash.auth.external.web-authority");
  }

  @Test
  @DisplayName(
      "external + web-authority valid URL but no host (http:///path) -> construction-time"
          + " fail-fast (missing-host branch)")
  void externalWithWebAuthorityMissingHost_failsFast() {

    assertThatThrownBy(() -> new SecurityHeadersFilter(props("external", "http:///base/path")))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("missing host")
        .hasMessageContaining("kailash.auth.external.web-authority");
  }

  @Test
  @DisplayName(
      "external + web-authority relative path (no scheme) -> construction-time fail-fast (the"
          + " toURL IllegalArgumentException leg)")
  void externalWithRelativeWebAuthority_failsFast() {

    assertThatThrownBy(() -> new SecurityHeadersFilter(props("external", "/base/path")))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("kailash.auth.external.web-authority");
  }
}
