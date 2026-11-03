/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.dto.audit;

import java.util.List;

public record AuditEventPage(List<AuditEventView> items, int page, int size, long total) {}
