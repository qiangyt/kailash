/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.rabbitmq;

import com.wxcount.kailash.sdk.dto.SeedPayload;
import com.wxcount.kailash.sdk.dto.SeedSpec;
import com.wxcount.kailash.sdk.dto.ShellSpec;
import com.wxcount.kailash.sdk.dto.SlotSpec;
import com.wxcount.kailash.sdk.spi.SpecModule;

/** RabbitMQ plugin DTO registration. */
public class RabbitmqSpecModule implements SpecModule {
  @Override
  public Class<? extends SlotSpec> slotSpecType() {
    return RabbitmqSlotSpec.class;
  }

  @Override
  public Class<? extends SeedSpec> seedSpecType() {
    return RabbitmqSeedSpec.class;
  }

  @Override
  public Class<? extends SeedPayload> payloadType() {
    return RabbitmqSeedPayload.class;
  }

  @Override
  public ShellSpec toShellSpec(SlotSpec spec) {
    return RabbitmqSpecTranslator.toShellSpec((RabbitmqSlotSpec) spec);
  }

  @Override
  public SeedPayload toSeedPayload(SlotSpec spec) {
    return RabbitmqSpecTranslator.toSeedPayload((RabbitmqSlotSpec) spec);
  }

  @Override
  public SeedPayload toSeedPayload(SlotSpec persistedSpec, SeedSpec requestSeed) {

    return RabbitmqSpecTranslator.toSeedPayload((RabbitmqSeedSpec) requestSeed);
  }

  @Override
  public String description() {
    return "A RabbitMQ vhost. Use when you need an isolated vhost with its own AMQP account for "
        + "messaging tests or experiments - one slot = an empty vhost shell on a shared RabbitMQ instance "
        + "+ a dedicated credential pair with full permissions on the group's vhosts.";
  }

  @Override
  public String usage() {
    return """
        Acquire example: {"spec": {"category": "rabbitmq", "vhostName": "mytest", "timeoutSeconds": 900, "callerApp": "my-suite", "callerRun": "run-1"}}
        Returns: endpoint = amqp://host:port, resourceName = the vhost name (kg-<8hex>-mytest), credentials.username/password = the group user (granted full permissions on every vhost of the group).
        Usage: connect any AMQP client to endpoint with the returned credentials; use resourceName as the vhost path.
        Notes: vhostName optional (empty = purely random name); precreateResource omitted/true creates the vhost shell (explicit false -> 400); seed = a declarative topology list (exchanges/queues/bindings, idempotently declared on provision, no messages preloaded); snapshot/restore is a structural topology snapshot (message bodies not included); single 4.x instance, no version routing (supportedVersions empty).""";
  }
}
