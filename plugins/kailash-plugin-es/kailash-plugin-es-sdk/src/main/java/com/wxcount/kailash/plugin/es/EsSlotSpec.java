/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.es;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonSubTypes.Type;
import com.fasterxml.jackson.annotation.JsonTypeInfo;
import com.fasterxml.jackson.annotation.JsonTypeName;
import com.wxcount.kailash.sdk.dto.SlotSpec;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import java.util.List;
import tools.jackson.databind.JsonNode;

@JsonTypeName("elasticsearch")
public class EsSlotSpec extends SlotSpec {

  @Schema(
      description =
          "Index name suffix (full name = kg-<8hex>-<suffix>). Null = namespace-only slot: "
              + "no index created, resourceName returns the bare prefix. Naming and materialization "
              + "are orthogonal (see precreateResource).")
  private final String indexSuffix;

  @Schema(
      description =
          "Inline create-index body (mappings/settings). Requires indexSuffix (400 otherwise). "
              + "Default precreate resolution: materialize iff this is present; null + explicit "
              + "precreateResource=true creates a BARE index (dynamic mapping - usually a footgun).")
  private final JsonNode indexConfig;

  @Schema(description = "Optional seed: documents indexed into the index at provision.")
  @Valid
  @JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "category", defaultImpl = EsSeedSpec.class)
  @JsonSubTypes(@Type(value = EsSeedSpec.class, name = "elasticsearch"))
  private final EsSeedSpec seed;

  @Schema(
      description =
          "Declarative index templates installed by kailash (admin) on behalf of the slot. Each"
              + " name is a suffix (final name = kg-<group-hex>-<name>); each body's index_patterns"
              + " must start with the slot group prefix. The group hex is derived randomly at"
              + " acquire time, so a body may contain the literal placeholder {GROUP_PREFIX}"
              + " anywhere - the driver replaces it with the real group prefix before validation"
              + " and installs the replaced body (a body without the placeholder must start its"
              + " index_patterns literally with kg-<group-hex>-). Null/empty = no templates.")
  private final List<EsTemplateDeclaration> templates;

  @SuppressWarnings("PMD.NullAssignment")
  public EsSlotSpec(
      @JsonProperty("indexSuffix") String indexSuffix,
      @JsonProperty("indexConfig") JsonNode indexConfig,
      @JsonProperty("seed") EsSeedSpec seed,
      @JsonProperty("templates") List<EsTemplateDeclaration> templates) {
    this.indexSuffix = indexSuffix;

    this.indexConfig = indexConfig == null || indexConfig.isNull() ? null : indexConfig;
    this.seed = seed == null ? new EsSeedSpec(List.of()) : seed;
    this.templates = normalizeTemplates(templates);
  }

  public EsSlotSpec(String indexSuffix, JsonNode indexConfig, EsSeedSpec seed) {
    this(indexSuffix, indexConfig, seed, null);
  }

  @Override
  public String category() {
    return "elasticsearch";
  }

  @Override
  public String resourceName(String slotId) {
    return "es-pending-" + slotId;
  }

  @JsonProperty("indexSuffix")
  public String indexSuffix() {
    return indexSuffix;
  }

  @JsonProperty("indexConfig")
  public JsonNode indexConfig() {
    return indexConfig;
  }

  @Override
  @JsonProperty("seed")
  public EsSeedSpec seed() {
    return seed;
  }

  @JsonProperty("templates")
  public List<EsTemplateDeclaration> templates() {
    return templates;
  }

  @SuppressWarnings("PMD.ReturnEmptyCollectionRatherThanNull")
  private static List<EsTemplateDeclaration> normalizeTemplates(
      List<EsTemplateDeclaration> templates) {
    if (templates == null) {
      return null;
    }
    for (int i = 0; i < templates.size(); i++) {
      if (templates.get(i) == null) {
        throw new IllegalArgumentException("templates must not contain null elements: index=" + i);
      }
    }
    return List.copyOf(templates);
  }
}
