/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.auth;

import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.context.properties.bind.validation.BindValidationException;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.validation.autoconfigure.ValidationAutoConfiguration;
import org.springframework.context.annotation.Configuration;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("AuthProperties: root-password/mode/external key family bind-time fail-fast")
class AuthPropertiesValidationTest {

  private static ApplicationContextRunner runnerWith(String... propertyValues) {
    return new ApplicationContextRunner()
        .withUserConfiguration(MinimalConfig.class)
        .withConfiguration(
            org.springframework.boot.autoconfigure.AutoConfigurations.of(
                ValidationAutoConfiguration.class))
        .withPropertyValues(propertyValues);
  }

  @Test
  @DisplayName("missing kailash.auth.root-password -> BindValidationException fail-fast")
  void missingRootPassword_failsFast() {
    runnerWith( )
        .run(
            context -> {
              assertThat(context).hasFailed();
              assertThat(rootCauseOf(context.getStartupFailure()))
                  .isInstanceOf(BindValidationException.class)
                  .hasMessageContaining("kailash.auth.root-password");
            });
  }

  @Test
  @DisplayName("blank kailash.auth.root-password -> BindValidationException fail-fast")
  void blankRootPassword_failsFast() {
    runnerWith("kailash.auth.root-password=")
        .run(
            context -> {
              assertThat(context).hasFailed();
              assertThat(rootCauseOf(context.getStartupFailure()))
                  .isInstanceOf(BindValidationException.class)
                  .hasMessageContaining("kailash.auth.root-password")
                  .hasMessageContaining("KAILASH_ROOT_PASSWORD");
            });
  }

  @Test
  @DisplayName(
      "11-char kailash.auth.root-password -> BindValidationException fail-fast"
          + " (m1: root is the single highest-privilege account, min 12, stricter than the user"
          + " minimum of 8 -- a one-line password must not pass startup)")
  void elevenCharRootPassword_failsFast() {
    runnerWith("kailash.auth.root-password=short11char")
        .run(
            context -> {
              assertThat(context).hasFailed();
              assertThat(rootCauseOf(context.getStartupFailure()))
                  .isInstanceOf(BindValidationException.class)
                  .hasMessageContaining("kailash.auth.root-password")
                  .hasMessageContaining("at least 12 characters");
            });
  }

  @Test
  @DisplayName(
      "12-char kailash.auth.root-password -> context starts (min=12 boundary: exactly at the"
          + " lower bound passes; control group)")
  void twelveCharRootPassword_starts() {
    runnerWith("kailash.auth.root-password=exactly12chr")
        .run(
            context -> {
              assertThat(context).hasNotFailed();
              assertThat(context.getBean(AuthProperties.class).getRootPassword())
                  .isEqualTo("exactly12chr");
            });
  }

  @Test
  @DisplayName("supplied kailash.auth.root-password -> context starts (control group)")
  void suppliedRootPassword_starts() {
    runnerWith("kailash.auth.root-password=ut-root-pwd-012")
        .run(
            context -> {
              assertThat(context).hasNotFailed();
              assertThat(context.getBean(AuthProperties.class).getRootPassword())
                  .isEqualTo("ut-root-pwd-012");
            });
  }

  @Test
  @DisplayName(
      "basic-enabled: defaults to true (Basic is the routine channel across IT/registrar/e2e)"
          + " + explicit false binds")
  void basicEnabled_defaultTrue_bindsFalse() {
    runnerWith("kailash.auth.root-password=ut-root-pwd-012")
        .run(
            context -> assertThat(context.getBean(AuthProperties.class).isBasicEnabled()).isTrue());
    runnerWith("kailash.auth.root-password=ut-root-pwd-012", "kailash.auth.basic-enabled=false")
        .run(
            context ->
                assertThat(context.getBean(AuthProperties.class).isBasicEnabled()).isFalse());
  }

  @Test
  @DisplayName(
      "mode: defaults to local (local account-password mode) + explicit value binds (external"
          + " connects an external IAM, wired in a later M3 task)")
  void mode_defaultLocal_bindsExplicitValue() {
    runnerWith("kailash.auth.root-password=ut-root-pwd-012")
        .run(
            context ->
                assertThat(context.getBean(AuthProperties.class).getMode()).isEqualTo("local"));

    runnerWith("kailash.auth.root-password=ut-root-pwd-012", "kailash.auth.mode=local")
        .run(
            context ->
                assertThat(context.getBean(AuthProperties.class).getMode()).isEqualTo("local"));
  }

  @Test
  @DisplayName(
      "mode: invalid value (typo externl) -> BindValidationException fail-fast (valid values"
          + " local|external, prevents a misconfiguration from silently taking effect)")
  void invalidMode_failsFast() {
    runnerWith("kailash.auth.root-password=ut-root-pwd-012", "kailash.auth.mode=externl")
        .run(
            context -> {
              assertThat(context).hasFailed();
              assertThat(rootCauseOf(context.getStartupFailure()))
                  .isInstanceOf(BindValidationException.class)
                  .hasMessageContaining("kailash.auth.mode");
            });
  }

  @Test
  @DisplayName(
      "mode=external + missing external.issuer -> BindValidationException fail-fast (message"
          + " includes the key name and env-var guidance)")
  void externalMode_missingIssuer_failsFast() {
    runnerWith(
            "kailash.auth.root-password=ut-root-pwd-012",
            "kailash.auth.mode=external",
            "kailash.auth.external.jwks-url=http://127.0.0.1:1/jwks",
            "kailash.auth.external.iam-base-url=http://127.0.0.1:28080",
            "kailash.auth.external.iam-token=ut-iam-token",
            "kailash.auth.external.iam-tenant-code=t-ut")
        .run(
            context -> {
              assertThat(context).hasFailed();
              assertThat(rootCauseOf(context.getStartupFailure()))
                  .isInstanceOf(BindValidationException.class)
                  .hasMessageContaining("kailash.auth.external.issuer");
            });
  }

  @Test
  @DisplayName("mode=external + missing external.jwks-url -> BindValidationException fail-fast")
  void externalMode_missingJwksUrl_failsFast() {
    runnerWith(
            "kailash.auth.root-password=ut-root-pwd-012",
            "kailash.auth.mode=external",
            "kailash.auth.external.issuer=https://iam.example.test",
            "kailash.auth.external.iam-base-url=http://127.0.0.1:28080",
            "kailash.auth.external.iam-token=ut-iam-token",
            "kailash.auth.external.iam-tenant-code=t-ut")
        .run(
            context -> {
              assertThat(context).hasFailed();
              assertThat(rootCauseOf(context.getStartupFailure()))
                  .isInstanceOf(BindValidationException.class)
                  .hasMessageContaining("kailash.auth.external.jwks-url");
            });
  }

  @Test
  @DisplayName(
      "mode=external + missing external.iam-base-url -> BindValidationException"
          + " (RemoteUserDirectory cannot fetch the directory without an address)")
  void externalMode_missingIamBaseUrl_failsFast() {
    runnerWith(
            "kailash.auth.root-password=ut-root-pwd-012",
            "kailash.auth.mode=external",
            "kailash.auth.external.issuer=https://iam.example.test",
            "kailash.auth.external.jwks-url=http://127.0.0.1:1/jwks",
            "kailash.auth.external.iam-token=ut-iam-token",
            "kailash.auth.external.iam-tenant-code=t-ut")
        .run(
            context -> {
              assertThat(context).hasFailed();
              assertThat(rootCauseOf(context.getStartupFailure()))
                  .isInstanceOf(BindValidationException.class)
                  .hasMessageContaining("kailash.auth.external.iam-base-url");
            });
  }

  @Test
  @DisplayName(
      "mode=external + missing external.iam-token -> BindValidationException (every wxcount-iam"
          + " endpoint is JWT-protected; no credentials means a guaranteed 401)")
  void externalMode_missingIamToken_failsFast() {
    runnerWith(
            "kailash.auth.root-password=ut-root-pwd-012",
            "kailash.auth.mode=external",
            "kailash.auth.external.issuer=https://iam.example.test",
            "kailash.auth.external.jwks-url=http://127.0.0.1:1/jwks",
            "kailash.auth.external.iam-base-url=http://127.0.0.1:28080",
            "kailash.auth.external.iam-tenant-code=t-ut")
        .run(
            context -> {
              assertThat(context).hasFailed();
              assertThat(rootCauseOf(context.getStartupFailure()))
                  .isInstanceOf(BindValidationException.class)
                  .hasMessageContaining("kailash.auth.external.iam-token");
            });
  }

  @Test
  @DisplayName(
      "mode=external + missing external.iam-tenant-code -> BindValidationException"
          + " (tenant path parameter of the M2-P6 directory endpoint)")
  void externalMode_missingIamTenantCode_failsFast() {
    runnerWith(
            "kailash.auth.root-password=ut-root-pwd-012",
            "kailash.auth.mode=external",
            "kailash.auth.external.issuer=https://iam.example.test",
            "kailash.auth.external.jwks-url=http://127.0.0.1:1/jwks",
            "kailash.auth.external.iam-base-url=http://127.0.0.1:28080",
            "kailash.auth.external.iam-token=ut-iam-token")
        .run(
            context -> {
              assertThat(context).hasFailed();
              assertThat(rootCauseOf(context.getStartupFailure()))
                  .isInstanceOf(BindValidationException.class)
                  .hasMessageContaining("kailash.auth.external.iam-tenant-code");
            });
  }

  @Test
  @DisplayName(
      "mode=external + all five keys present (root-roles uses its default) -> context starts")
  void externalMode_allKeysPresent_starts() {
    runnerWith(
            "kailash.auth.root-password=ut-root-pwd-012",
            "kailash.auth.mode=external",
            "kailash.auth.external.issuer=https://iam.example.test",
            "kailash.auth.external.jwks-url=http://127.0.0.1:1/jwks",
            "kailash.auth.external.iam-base-url=http://127.0.0.1:28080",
            "kailash.auth.external.iam-token=ut-iam-token",
            "kailash.auth.external.iam-tenant-code=t-ut")
        .run(
            context -> {
              assertThat(context).hasNotFailed();
              assertThat(context.getBean(AuthProperties.class).getMode()).isEqualTo("external");
              assertThat(context.getBean(AuthProperties.class).getExternal().getRootRoles())
                  .containsExactly("KAILASH_ROOT");
              assertThat(context.getBean(AuthProperties.class).getExternal().getIamBaseUrl())
                  .isEqualTo("http://127.0.0.1:28080");
            });
  }

  @Test
  @DisplayName(
      "mode=local + all three keys missing -> starts (external keys are validated only in"
          + " external mode; zero burden for local deployments)")
  void localMode_missingExternalKeys_starts() {
    runnerWith("kailash.auth.root-password=ut-root-pwd-012", "kailash.auth.mode=local")
        .run(context -> assertThat(context).hasNotFailed());
  }

  @Test
  @DisplayName(
      "mode=external + valid web-authority -> starts and binds the value (allowlisted source for"
          + " CSP connect-src, consumed by SecurityHeadersFilter)")
  void externalMode_validWebAuthority_starts() {
    runnerWith(
            "kailash.auth.root-password=ut-root-pwd-012",
            "kailash.auth.mode=external",
            "kailash.auth.external.issuer=https://iam.example.test",
            "kailash.auth.external.jwks-url=http://127.0.0.1:1/jwks",
            "kailash.auth.external.iam-base-url=http://127.0.0.1:28080",
            "kailash.auth.external.iam-token=ut-iam-token",
            "kailash.auth.external.iam-tenant-code=t-ut",
            "kailash.auth.external.web-authority=http://127.0.0.1:28170")
        .run(
            context -> {
              assertThat(context).hasNotFailed();
              assertThat(context.getBean(AuthProperties.class).getExternal().getWebAuthority())
                  .isEqualTo("http://127.0.0.1:28170");
            });
  }

  @Test
  @DisplayName(
      "mode=external + invalid web-authority (localhost:28080 without a scheme) ->"
          + " BindValidationException fail-fast (same toURL() interception shape as iam-base-url:"
          + " URI.create passes, toURL throws)")
  void externalMode_invalidWebAuthority_failsFast() {
    runnerWith(
            "kailash.auth.root-password=ut-root-pwd-012",
            "kailash.auth.mode=external",
            "kailash.auth.external.issuer=https://iam.example.test",
            "kailash.auth.external.jwks-url=http://127.0.0.1:1/jwks",
            "kailash.auth.external.iam-base-url=http://127.0.0.1:28080",
            "kailash.auth.external.iam-token=ut-iam-token",
            "kailash.auth.external.iam-tenant-code=t-ut",
            "kailash.auth.external.web-authority=localhost:28080")
        .run(
            context -> {
              assertThat(context).hasFailed();
              assertThat(rootCauseOf(context.getStartupFailure()))
                  .isInstanceOf(BindValidationException.class)
                  .hasMessageContaining("kailash.auth.external.web-authority")
                  .hasMessageContaining("KAILASH_AUTH_EXTERNAL_WEB_AUTHORITY");
            });
  }

  @Test
  @DisplayName(
      "mode=external + web-authority with a non-http(s) scheme (ftp://) ->"
          + " BindValidationException fail-fast (CSP connect-src sources do not accept ftp; value"
          + " domain is restricted to http/https)")
  void externalMode_nonHttpSchemeWebAuthority_failsFast() {
    runnerWith(
            "kailash.auth.root-password=ut-root-pwd-012",
            "kailash.auth.mode=external",
            "kailash.auth.external.issuer=https://iam.example.test",
            "kailash.auth.external.jwks-url=http://127.0.0.1:1/jwks",
            "kailash.auth.external.iam-base-url=http://127.0.0.1:28080",
            "kailash.auth.external.iam-token=ut-iam-token",
            "kailash.auth.external.iam-tenant-code=t-ut",
            "kailash.auth.external.web-authority=ftp://iam.example.com")
        .run(
            context -> {
              assertThat(context).hasFailed();
              assertThat(rootCauseOf(context.getStartupFailure()))
                  .isInstanceOf(BindValidationException.class)
                  .hasMessageContaining("kailash.auth.external.web-authority");
            });
  }

  @Test
  @DisplayName(
      "mode=local + invalid web-authority -> starts (key validated/consumed only in external"
          + " mode; dead config under local, does not block startup)")
  void localMode_invalidWebAuthority_starts() {
    runnerWith(
            "kailash.auth.root-password=ut-root-pwd-012",
            "kailash.auth.mode=local",
            "kailash.auth.external.web-authority=not a url ://")
        .run(context -> assertThat(context).hasNotFailed());
  }

  private static Throwable rootCauseOf(Throwable failure) {
    Throwable root = failure;
    while (root.getCause() != null) {
      root = root.getCause();
    }
    return root;
  }

  @Configuration
  @EnableConfigurationProperties(AuthProperties.class)
  static class MinimalConfig {}

  @Test
  void agentRolesDefaultsAndAccessors() {
    AuthProperties properties = new AuthProperties();
    assertThat(properties.getExternal().getAgentRoles()).containsExactly("KAILASH_AGENT");
    properties.getExternal().setAgentRoles(List.of("IAM_AGENT"));
    assertThat(properties.getExternal().getAgentRoles()).containsExactly("IAM_AGENT");
  }
}
