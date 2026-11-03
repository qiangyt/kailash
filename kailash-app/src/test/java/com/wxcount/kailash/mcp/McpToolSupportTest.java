/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.mcp;

import com.wxcount.common.exception.UnauthorizedException;
import com.wxcount.kailash.sdk.auth.AuthContext;
import com.wxcount.kailash.sdk.auth.UserRole;
import com.wxcount.kailash.sdk.error.AuthErrorCode;
import io.modelcontextprotocol.server.McpSyncServerExchange;
import io.modelcontextprotocol.spec.McpSchema.CallToolResult;
import io.modelcontextprotocol.spec.McpSchema.TextContent;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

class McpToolSupportTest {

  private McpSyncServerExchange exchange;

  @BeforeEach
  void setUp() {
    exchange = mock(McpSyncServerExchange.class);

    AuthContext.set("user-1", "tester", UserRole.USER);
  }

  @AfterEach
  void tearDown() {
    AuthContext.clear();
  }

  @Test
  void unexpectedException_maskedToFixedText() {
    CallToolResult result =
        McpToolSupport.invoke(
            exchange,
            () -> {
              throw new IllegalStateException("/data/snapshots/x.snap locked");
            });

    assertThat(result.isError()).isTrue();
    String text = ((TextContent) result.content().get(0)).text();

    assertThat(text).isEqualTo("ERROR internal: unexpected failure, see server log");
    assertThat(text).doesNotContain("IllegalStateException");
    assertThat(text).doesNotContain("/data/snapshots");
    assertThat(text).doesNotContain("locked");
  }

  @Test
  void baseException_keepsErrorCodeContract() {
    CallToolResult result =
        McpToolSupport.invoke(
            exchange,
            () -> {
              throw new UnauthorizedException(AuthErrorCode.UNAUTHENTICATED, "token expired");
            });

    assertThat(result.isError()).isTrue();
    String text = ((TextContent) result.content().get(0)).text();

    assertThat(text).isEqualTo("ERROR AUTH-1001 (kailash.auth.unauthenticated): token expired");
  }
}
