/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.sdk.api;

import com.wxcount.kailash.sdk.dto.ProbeResult;

public interface ProbeApi {

  ProbeResult.HealthProbe health(String slotId);

  ProbeResult.LogsProbe logs(String slotId, int page, int size, String query);

  ProbeResult.StatsProbe stats(String slotId);
}
