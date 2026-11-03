/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.minio;

import com.wxcount.kailash.sdk.dto.SeedPayload;
import java.util.List;

public record MinioSeedPayload(List<MinioSeedSpec.Entry> entries) implements SeedPayload {}
