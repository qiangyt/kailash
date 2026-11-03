/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.config;

import com.wxcount.common.error.ErrorResponse;
import com.wxcount.kailash.sdk.error.KailashErrorCode;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.http.MediaType;
import org.springframework.web.filter.OncePerRequestFilter;
import tools.jackson.databind.ObjectMapper;

public class RequestSizeLimitFilter extends OncePerRequestFilter {

  public static final long MAX_BODY_BYTES = 64L * 1024 * 1024;

  private final ObjectMapper objectMapper;

  public RequestSizeLimitFilter(ObjectMapper objectMapper) {
    this.objectMapper = objectMapper;
  }

  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain chain)
      throws ServletException, IOException {
    long declared = request.getContentLengthLong();
    if (declared > MAX_BODY_BYTES) {
      response.setStatus(HttpServletResponse.SC_REQUEST_ENTITY_TOO_LARGE);
      response.setContentType(MediaType.APPLICATION_JSON_VALUE);
      ErrorResponse body =
          new ErrorResponse(
              KailashErrorCode.INVALID_ARGUMENT.code(),
              "Request body exceeds the 64MB limit",
              KailashErrorCode.INVALID_ARGUMENT.messageKey(),
              null);
      response.getWriter().write(objectMapper.writeValueAsString(body));
      return;
    }
    chain.doFilter(request, response);
  }
}
