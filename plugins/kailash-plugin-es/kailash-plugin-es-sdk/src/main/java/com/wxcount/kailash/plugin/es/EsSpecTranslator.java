/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.es;

import com.wxcount.common.exception.BadRequestException;
import com.wxcount.kailash.sdk.dto.ShellSpec;
import com.wxcount.kailash.sdk.error.KailashErrorCode;
import java.util.List;
import java.util.Map;
import tools.jackson.databind.JsonNode;

public final class EsSpecTranslator {
  private EsSpecTranslator() {}

  public static ShellSpec toShellSpec(EsSlotSpec spec) {
    String suffix =
        spec.indexSuffix() == null || spec.indexSuffix().isEmpty()
            ? null
            : EsIndexSuffixValidator.validate(spec.indexSuffix());

    if (suffix == null && Boolean.TRUE.equals(spec.precreateResource())) {
      throw new BadRequestException(
          KailashErrorCode.INVALID_ARGUMENT,
          "elasticsearch driver: precreateResource=true requires indexSuffix (no name to materialize)");
    }
    return new ShellSpec(
        suffix, spec.precreateResource(), spec.requestedCredentials(), spec.version(), null, null);
  }

  public static EsSeedPayload toSeedPayload(EsSlotSpec spec) {

    if (spec.indexSuffix() == null
        && (spec.indexConfig() != null || (spec.seed() != null && !spec.seed().isEmpty()))) {
      throw new BadRequestException(
          KailashErrorCode.INVALID_ARGUMENT,
          spec.indexConfig() != null
              ? "elasticsearch driver: indexConfig requires indexSuffix (structure belongs to a named index)"
              : "elasticsearch driver: seed requires indexSuffix (seed belongs to a named index)");
    }
    List<EsTemplateDeclaration> templates = validatedTemplates(spec.templates());

    List<Map<String, Object>> seedDocs =
        spec.seed() == null ? List.<Map<String, Object>>of() : spec.seed().seedDocs();
    boolean noContent = spec.indexConfig() == null && seedDocs.isEmpty() && templates.isEmpty();
    if (noContent && Boolean.TRUE.equals(spec.precreateResource())) {
      return new EsSeedPayload(null, seedDocs, templates);
    }
    if (noContent) {
      return null;
    }
    return new EsSeedPayload(spec.indexConfig(), seedDocs, templates);
  }

  public static EsSeedPayload toSeedPayload(JsonNode indexConfig, EsSeedSpec seed) {
    List<Map<String, Object>> seedDocs =
        seed == null ? List.<Map<String, Object>>of() : seed.seedDocs();
    if (indexConfig == null && seedDocs.isEmpty()) {
      return null;
    }
    return new EsSeedPayload(indexConfig, seedDocs, List.of());
  }

  public static EsSeedPayload toSeedPayload(EsSlotSpec persistedSpec, EsSeedSpec requestSeed) {
    if (requestSeed == null || requestSeed.isEmpty()) {
      return null;
    }
    return toSeedPayload(persistedSpec.indexConfig(), requestSeed);
  }

  private static List<EsTemplateDeclaration> validatedTemplates(
      List<EsTemplateDeclaration> templates) {
    if (templates == null) {
      return List.of();
    }
    for (EsTemplateDeclaration template : templates) {
      EsIndexSuffixValidator.validate(template.name());
    }
    return templates;
  }
}
