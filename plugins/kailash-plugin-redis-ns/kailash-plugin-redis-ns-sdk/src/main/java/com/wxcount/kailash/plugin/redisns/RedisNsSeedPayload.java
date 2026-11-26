/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.redisns;

import com.wxcount.kailash.sdk.dto.SeedPayload;
import java.util.List;

public record RedisNsSeedPayload(List<RedisNsSeedSpec.SeedEntry> entries) implements SeedPayload {}
