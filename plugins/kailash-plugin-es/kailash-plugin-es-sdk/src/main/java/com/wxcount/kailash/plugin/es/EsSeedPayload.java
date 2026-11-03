/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.es;

import com.wxcount.kailash.sdk.dto.SeedPayload;
import java.util.List;
import java.util.Map;
import tools.jackson.databind.JsonNode;

public record EsSeedPayload(
    JsonNode indexConfig, List<Map<String, Object>> seedDocs, List<EsTemplateDeclaration> templates)
    implements SeedPayload {
  public EsSeedPayload {
    templates = templates == null ? List.of() : List.copyOf(templates);
  }
}
