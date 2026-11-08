/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.demo.driver;

import com.wxcount.common.error.SystemErrorCode;
import com.wxcount.common.exception.BadRequestException;
import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.kailash.plugin.demo.DemoSeedPayload;
import com.wxcount.kailash.plugin.demo.DemoSlotSpec;
import com.wxcount.kailash.plugin.demo.DemoSpecTranslator;
import com.wxcount.kailash.sdk.dto.SeedPayload;
import com.wxcount.kailash.sdk.dto.SeedRequest;
import com.wxcount.kailash.sdk.dto.ShellRequest;
import com.wxcount.kailash.sdk.dto.Slot;
import com.wxcount.kailash.sdk.dto.SlotCredentials;
import com.wxcount.kailash.sdk.dto.SlotStatus;
import com.wxcount.kailash.sdk.error.SlotErrorCode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DemoSlotDriverTest {

  private static Slot slot(String slotId) {
    return new Slot(
        slotId, "demo", "demo-" + slotId, null, null, SlotStatus.ALLOCATED, null, null, null);
  }

  private static ShellRequest shell(Slot slot, DemoSlotSpec spec) {
    return new ShellRequest(
        slot.slotId(), slot.resourceName(), null, DemoSpecTranslator.toShellSpec(spec), null);
  }

  @Test
  @DisplayName("acquire guard: requestedCredentials non-null → 400 INVALID_ARGUMENT")
  void acquire_rejectsRequestedCredentials() {
    DemoSlotDriver driver = new DemoSlotDriver(new DemoPluginProperties());
    DemoSlotSpec spec = new DemoSlotSpec(null, null);
    spec.setRequestedCredentials(new SlotCredentials("u1", "p1", null));

    assertThatThrownBy(() -> driver.acquire(shell(slot("slot-g1"), spec)))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("requestedCredentials")
        .satisfies(
            e ->
                assertThat(((BadRequestException) e).getErrorCode())
                    .isEqualTo(SystemErrorCode.INVALID_ARGUMENT));
  }

  @Test
  @DisplayName("acquire guard: precreateResource non-null → 400 INVALID_ARGUMENT")
  void acquire_rejectsPrecreateResourceOverride() {
    DemoSlotDriver driver = new DemoSlotDriver(new DemoPluginProperties());
    DemoSlotSpec spec = new DemoSlotSpec(null, null);
    spec.setPrecreateResource(Boolean.TRUE);

    assertThatThrownBy(() -> driver.acquire(shell(slot("slot-g2"), spec)))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("precreateResource")
        .satisfies(
            e ->
                assertThat(((BadRequestException) e).getErrorCode())
                    .isEqualTo(SystemErrorCode.INVALID_ARGUMENT));
  }

  @Test
  @DisplayName("provision guard: payload not DemoSeedPayload → PROVISION_FAILED")
  void provision_rejectsForeignPayloadType() {
    DemoSlotDriver driver = new DemoSlotDriver(new DemoPluginProperties());
    SeedRequest req = new SeedRequest("slot-p1", "demo-slot-p1", null, "demo://in-memory", null);

    assertThatThrownBy(() -> driver.provision(req, new SeedPayload() {}))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("SeedPayload must be DemoSeedPayload for demo")
        .satisfies(
            e ->
                assertThat(((InternalErrorException) e).getErrorCode())
                    .isEqualTo(SlotErrorCode.PROVISION_FAILED));
  }

  @Test
  @DisplayName("restore guard: unknown snapshotRef → 400 INVALID_ARGUMENT")
  void restore_rejectsUnknownSnapshotRef() {
    DemoSlotDriver driver = new DemoSlotDriver(new DemoPluginProperties());
    DemoSlotSpec spec = new DemoSlotSpec(null, null);
    ShellRequest req = shell(slot("slot-r1"), spec);

    assertThatThrownBy(() -> driver.restoreSameNamespace(req, "demo-snapshot-nonexistent"))
        .isInstanceOf(BadRequestException.class)
        .hasMessageContaining("snapshot does not exist")
        .satisfies(
            e ->
                assertThat(((BadRequestException) e).getErrorCode())
                    .isEqualTo(SystemErrorCode.INVALID_ARGUMENT));
  }
}
