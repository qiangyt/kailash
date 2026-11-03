/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.rabbitmq;

import com.wxcount.kailash.sdk.dto.SeedPayload;
import java.util.List;

public record RabbitmqSeedPayload(
    List<RabbitmqSeedSpec.ExchangeDecl> exchanges,
    List<RabbitmqSeedSpec.QueueDecl> queues,
    List<RabbitmqSeedSpec.BindingDecl> bindings)
    implements SeedPayload {}
