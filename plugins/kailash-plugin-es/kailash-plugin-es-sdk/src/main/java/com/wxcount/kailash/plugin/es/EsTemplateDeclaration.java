/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.es;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(
    description =
        "Declarative index template installed by kailash with admin credentials on behalf of the"
            + " slot. name is a suffix (final name = kg-<group-hex>-<name>); body is the index"
            + " template JSON - every entry of its index_patterns must start with the slot group"
            + " prefix kg-<group-hex>- (validated before install). The group hex is derived"
            + " randomly at acquire time, so body may contain the literal placeholder"
            + " {GROUP_PREFIX} anywhere - the driver replaces it with the real group prefix"
            + " before validation and installs the replaced body (a body without the placeholder"
            + " must start its index_patterns literally with kg-<group-hex>-).")
public record EsTemplateDeclaration(String name, String body) {

  public static final String GROUP_PREFIX_PLACEHOLDER = "{GROUP_PREFIX}";
}
