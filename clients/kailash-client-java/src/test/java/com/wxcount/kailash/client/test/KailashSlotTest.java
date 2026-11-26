/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: MIT
 */
package com.wxcount.kailash.client.test;

import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.common.rest.ApiClient;
import com.wxcount.kailash.client.api.SlotControllerApi;
import com.wxcount.kailash.client.api.SnapshotControllerApi;
import com.wxcount.kailash.sdk.dto.AcquireRequest;
import com.wxcount.kailash.sdk.dto.Slot;
import com.wxcount.kailash.sdk.dto.SlotCredentials;
import com.wxcount.kailash.sdk.dto.SlotSpec;
import com.wxcount.kailash.sdk.dto.SlotStatus;
import com.wxcount.kailash.sdk.dto.Snapshot;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class KailashSlotTest {

  private static final Instant FIXED_INSTANT = Instant.parse("2026-08-08T00:00:00Z");

  private static SlotSpec esSpec() {
    return ClientTestSlotSpec.of(KailashSlot.CATEGORY_ELASTICSEARCH);
  }

  private static SlotSpec pgSpec() {
    return ClientTestSlotSpec.of(KailashSlot.CATEGORY_POSTGRESQL);
  }

  private static SlotSpec hatchetSpec() {
    return ClientTestSlotSpec.of(KailashSlot.CATEGORY_HATCHET);
  }

  private static SlotSpec redisSpec() {
    return ClientTestSlotSpec.of("redis");
  }

  private static SlotCredentials userPassCredentials() {
    return new SlotCredentials("elastic", "pw", null);
  }

  private static SlotCredentials tokenCredentials() {
    return new SlotCredentials(null, null, "jwt-token");
  }

  private static KailashSlot freshKailashSlot(
      SlotControllerApi slotApi,
      SnapshotControllerApi snapshotApi,
      ApiClient apiClient,
      SlotSpec spec,
      Slot slotStub,
      Snapshot snapshotStub) {
    when(slotApi.acquire(any(AcquireRequest.class))).thenReturn(slotStub);
    when(slotApi.snapshot(eq(slotStub.slotId()), any())).thenReturn(snapshotStub);
    return KailashSlot.forTesting(apiClient, slotApi, snapshotApi, spec);
  }

  @Test
  void acquire_callsAcquireApiWithCategoryFromSpec() {
    SlotControllerApi slotApi = mock(SlotControllerApi.class);
    SnapshotControllerApi snapshotApi = mock(SnapshotControllerApi.class);
    ApiClient apiClient = mock(ApiClient.class);

    Slot slotStub =
        new Slot(
            "slot-1",
            "elasticsearch",
            "tenant_demo_kb",
            "http://es:9200",
            userPassCredentials(),
            SlotStatus.PROVISIONED,
            null,
            null,
            null);
    SlotSpec spec = esSpec();
    KailashSlot kailashSlot =
        freshKailashSlot(
            slotApi,
            snapshotApi,
            apiClient,
            spec,
            slotStub,
            new Snapshot("snap-1", "slot-1", FIXED_INSTANT, true));

    assertThat(kailashSlot.resourceName()).isEqualTo("tenant_demo_kb");

    ArgumentCaptor<AcquireRequest> captor = ArgumentCaptor.forClass(AcquireRequest.class);
    verify(slotApi).acquire(captor.capture());
    assertThat(captor.getValue().spec().category()).isEqualTo(spec.category());
  }

  @Test
  void acquire_returnsSlotWithResourceName_accessibleViaResourceNameAccessor() {
    SlotControllerApi slotApi = mock(SlotControllerApi.class);
    SnapshotControllerApi snapshotApi = mock(SnapshotControllerApi.class);
    ApiClient apiClient = mock(ApiClient.class);

    Slot slotStub =
        new Slot(
            "slot-1",
            "elasticsearch",
            "tenant_demo_resource",
            "http://es:9200",
            userPassCredentials(),
            SlotStatus.PROVISIONED,
            null,
            null,
            null);
    KailashSlot kailashSlot =
        freshKailashSlot(
            slotApi,
            snapshotApi,
            apiClient,
            esSpec(),
            slotStub,
            new Snapshot("snap-1", "slot-1", FIXED_INSTANT, true));

    assertThat(kailashSlot.resourceName()).isEqualTo("tenant_demo_resource");
    assertThat(kailashSlot.endpoint()).isEqualTo("http://es:9200");
  }

  @Test
  void acquire_failsIfEndpointMissing() {
    SlotControllerApi slotApi = mock(SlotControllerApi.class);
    SnapshotControllerApi snapshotApi = mock(SnapshotControllerApi.class);
    ApiClient apiClient = mock(ApiClient.class);

    Slot slotStub =
        new Slot(
            "slot-1",
            "elasticsearch",
            "tenant_demo_kb",
            null,
            userPassCredentials(),
            SlotStatus.PROVISIONED,
            null,
            null,
            null);

    when(slotApi.acquire(any(AcquireRequest.class))).thenReturn(slotStub);

    assertThatThrownBy(() -> KailashSlot.forTesting(apiClient, slotApi, snapshotApi, esSpec()))
        .isInstanceOf(AssertionError.class)
        .hasMessageContaining("endpoint");
  }

  @Test
  void acquire_snapshotsAfterAcquire() {
    SlotControllerApi slotApi = mock(SlotControllerApi.class);
    SnapshotControllerApi snapshotApi = mock(SnapshotControllerApi.class);
    ApiClient apiClient = mock(ApiClient.class);

    Slot slotStub =
        new Slot(
            "slot-1",
            "elasticsearch",
            "tenant_demo_kb",
            "http://es:9200",
            userPassCredentials(),
            SlotStatus.PROVISIONED,
            null,
            null,
            null);
    KailashSlot kailashSlot =
        freshKailashSlot(
            slotApi,
            snapshotApi,
            apiClient,
            esSpec(),
            slotStub,
            new Snapshot("snap-1", "slot-1", FIXED_INSTANT, true));

    assertThat(kailashSlot.snapshot().snapshotId()).isEqualTo("snap-1");
    verify(slotApi).snapshot(eq("slot-1"), any());
  }

  @Test
  void acquire_failsIfSnapshotIdMissing() {
    SlotControllerApi slotApi = mock(SlotControllerApi.class);
    SnapshotControllerApi snapshotApi = mock(SnapshotControllerApi.class);
    ApiClient apiClient = mock(ApiClient.class);

    Slot slotStub =
        new Slot(
            "slot-1",
            "elasticsearch",
            "tenant_demo_kb",
            "http://es:9200",
            userPassCredentials(),
            SlotStatus.PROVISIONED,
            null,
            null,
            null);
    when(slotApi.acquire(any(AcquireRequest.class))).thenReturn(slotStub);
    when(slotApi.snapshot(eq("slot-1"), any()))
        .thenReturn(new Snapshot(null, "slot-1", FIXED_INSTANT, true));

    assertThatThrownBy(() -> KailashSlot.forTesting(apiClient, slotApi, snapshotApi, esSpec()))
        .isInstanceOf(AssertionError.class)
        .hasMessageContaining("snapshotId");
  }

  @Test
  void restore_callsSnapshotApiRestore() throws Exception {
    SlotControllerApi slotApi = mock(SlotControllerApi.class);
    SnapshotControllerApi snapshotApi = mock(SnapshotControllerApi.class);
    ApiClient apiClient = mock(ApiClient.class);

    Slot slotStub =
        new Slot(
            "slot-1",
            "elasticsearch",
            "tenant_demo_kb",
            "http://es:9200",
            userPassCredentials(),
            SlotStatus.PROVISIONED,
            null,
            null,
            null);
    KailashSlot kailashSlot =
        freshKailashSlot(
            slotApi,
            snapshotApi,
            apiClient,
            esSpec(),
            slotStub,
            new Snapshot("snap-1", "slot-1", FIXED_INSTANT, true));
    doNothing().when(snapshotApi).restore("snap-1");

    kailashSlot.restore();

    verify(snapshotApi).restore("snap-1");
  }

  @Test
  void close_callsReleaseWithForceDropTrue() throws Exception {
    SlotControllerApi slotApi = mock(SlotControllerApi.class);
    SnapshotControllerApi snapshotApi = mock(SnapshotControllerApi.class);
    ApiClient apiClient = mock(ApiClient.class);

    Slot slotStub =
        new Slot(
            "slot-1",
            "elasticsearch",
            "tenant_demo_kb",
            "http://es:9200",
            userPassCredentials(),
            SlotStatus.PROVISIONED,
            null,
            null,
            null);
    KailashSlot kailashSlot =
        freshKailashSlot(
            slotApi,
            snapshotApi,
            apiClient,
            esSpec(),
            slotStub,
            new Snapshot("snap-1", "slot-1", FIXED_INSTANT, true));

    kailashSlot.close();

    verify(slotApi).release("slot-1", true);
  }

  @Test
  void pgSlot_usesPgCategory_acquiresAndCloses() throws Exception {
    SlotControllerApi slotApi = mock(SlotControllerApi.class);
    SnapshotControllerApi snapshotApi = mock(SnapshotControllerApi.class);
    ApiClient apiClient = mock(ApiClient.class);

    Slot slotStub =
        new Slot(
            "slot-pg-1",
            KailashSlot.CATEGORY_POSTGRESQL,
            "tenant_demo_kb",
            "jdbc:postgresql://pg:5432/tenant_demo_kb",
            userPassCredentials(),
            SlotStatus.PROVISIONED,
            null,
            null,
            null);
    KailashSlot kailashSlot =
        freshKailashSlot(
            slotApi,
            snapshotApi,
            apiClient,
            pgSpec(),
            slotStub,
            new Snapshot("snap-pg-1", "slot-pg-1", FIXED_INSTANT, true));

    assertThat(kailashSlot.resourceName()).isEqualTo("tenant_demo_kb");
    assertThat(kailashSlot.endpoint()).isEqualTo("jdbc:postgresql://pg:5432/tenant_demo_kb");
    kailashSlot.close();

    ArgumentCaptor<AcquireRequest> acquired = ArgumentCaptor.forClass(AcquireRequest.class);
    verify(slotApi).acquire(acquired.capture());

    assertThat(acquired.getValue().spec().category()).isEqualTo(KailashSlot.CATEGORY_POSTGRESQL);
    verify(slotApi).release("slot-pg-1", true);
  }

  @Test
  void categoryHatchet_constantIsHatchet() {

    assertThat(KailashSlot.CATEGORY_HATCHET).isEqualTo("hatchet");
    assertThat(hatchetSpec().category()).isEqualTo(KailashSlot.CATEGORY_HATCHET);
  }

  @Test
  void credentials_returnsAcquireResponseCredentials() {
    SlotControllerApi slotApi = mock(SlotControllerApi.class);
    SnapshotControllerApi snapshotApi = mock(SnapshotControllerApi.class);
    ApiClient apiClient = mock(ApiClient.class);

    Slot slotStub =
        new Slot(
            "slot-hatchet-1",
            "hatchet",
            "tenant-uuid-1",
            "hatchet:7077",
            tokenCredentials(),
            SlotStatus.PROVISIONED,
            null,
            null,
            null);
    KailashSlot kailashSlot =
        freshKailashSlot(
            slotApi,
            snapshotApi,
            apiClient,
            hatchetSpec(),
            slotStub,
            new Snapshot("snap-h-1", "slot-hatchet-1", FIXED_INSTANT, true));

    assertThat(kailashSlot.credentials()).isEqualTo(tokenCredentials());
    assertThat(kailashSlot.credentials().token()).isEqualTo("jwt-token");
  }

  @Test
  void credentials_returnsNullForNoAuthSlot() {
    SlotControllerApi slotApi = mock(SlotControllerApi.class);
    SnapshotControllerApi snapshotApi = mock(SnapshotControllerApi.class);
    ApiClient apiClient = mock(ApiClient.class);

    Slot slotStub =
        new Slot(
            "slot-redis-1",
            "redis",
            "0",
            "redis://redis:6379",
            null,
            SlotStatus.PROVISIONED,
            null,
            null,
            null);
    KailashSlot kailashSlot =
        freshKailashSlot(
            slotApi,
            snapshotApi,
            apiClient,
            redisSpec(),
            slotStub,
            new Snapshot("snap-redis-1", "slot-redis-1", FIXED_INSTANT, true));

    assertThat(kailashSlot.credentials()).isNull();
  }

  @Test
  void hatchetRestUrl_derivesFromGrpcEndpoint() {
    SlotControllerApi slotApi = mock(SlotControllerApi.class);
    SnapshotControllerApi snapshotApi = mock(SnapshotControllerApi.class);
    ApiClient apiClient = mock(ApiClient.class);

    Slot slotStub =
        new Slot(
            "slot-hatchet-1",
            "hatchet",
            "tenant-uuid-1",
            "hatchet:7077",
            tokenCredentials(),
            SlotStatus.PROVISIONED,
            null,
            null,
            null);
    KailashSlot kailashSlot =
        freshKailashSlot(
            slotApi,
            snapshotApi,
            apiClient,
            hatchetSpec(),
            slotStub,
            new Snapshot("snap-h-1", "slot-hatchet-1", FIXED_INSTANT, true));

    assertThat(kailashSlot.hatchetRestUrl()).isEqualTo("http://hatchet:8888");
  }

  @Test
  void hatchetRestUrl_failsIfEndpointHasNoHost() {
    SlotControllerApi slotApi = mock(SlotControllerApi.class);
    SnapshotControllerApi snapshotApi = mock(SnapshotControllerApi.class);
    ApiClient apiClient = mock(ApiClient.class);

    Slot slotStub =
        new Slot(
            "slot-hatchet-1",
            "hatchet",
            "tenant-uuid-1",
            "hatchet",
            tokenCredentials(),
            SlotStatus.PROVISIONED,
            null,
            null,
            null);
    KailashSlot kailashSlot =
        freshKailashSlot(
            slotApi,
            snapshotApi,
            apiClient,
            hatchetSpec(),
            slotStub,
            new Snapshot("snap-h-1", "slot-hatchet-1", FIXED_INSTANT, true));

    assertThatThrownBy(kailashSlot::hatchetRestUrl)
        .isInstanceOf(AssertionError.class)
        .hasMessageContaining("hatchet");
  }

  @Test
  void hatchetRestUrl_failsIfEndpointColonAtStart() {
    SlotControllerApi slotApi = mock(SlotControllerApi.class);
    SnapshotControllerApi snapshotApi = mock(SnapshotControllerApi.class);
    ApiClient apiClient = mock(ApiClient.class);

    Slot slotStub =
        new Slot(
            "slot-hatchet-1",
            "hatchet",
            "tenant-uuid-1",
            ":7077",
            tokenCredentials(),
            SlotStatus.PROVISIONED,
            null,
            null,
            null);
    KailashSlot kailashSlot =
        freshKailashSlot(
            slotApi,
            snapshotApi,
            apiClient,
            hatchetSpec(),
            slotStub,
            new Snapshot("snap-h-1", "slot-hatchet-1", FIXED_INSTANT, true));

    assertThatThrownBy(kailashSlot::hatchetRestUrl).isInstanceOf(AssertionError.class);
  }

  @Test
  void acquireWithoutSnapshot_doesNotCallSnapshot_accessorsWork() throws Exception {
    SlotControllerApi slotApi = mock(SlotControllerApi.class);
    SnapshotControllerApi snapshotApi = mock(SnapshotControllerApi.class);
    ApiClient apiClient = mock(ApiClient.class);

    Slot slotStub =
        new Slot(
            "slot-hatchet-1",
            "hatchet",
            "tenant-uuid-1",
            "172.17.0.1:47434",
            tokenCredentials(),
            SlotStatus.PROVISIONED,
            "http://172.17.0.1:47435",
            null,
            null);
    when(slotApi.acquire(any(AcquireRequest.class))).thenReturn(slotStub);

    KailashSlot kailashSlot =
        KailashSlot.forTestingWithoutSnapshot(apiClient, slotApi, snapshotApi, hatchetSpec());

    verify(slotApi, org.mockito.Mockito.never()).snapshot( any(), any());

    assertThat(kailashSlot.endpoint()).isEqualTo("172.17.0.1:47434");
    assertThat(kailashSlot.managementUrl()).isEqualTo("http://172.17.0.1:47435");
    assertThat(kailashSlot.resourceName()).isEqualTo("tenant-uuid-1");

    kailashSlot.close();
    verify(slotApi).release("slot-hatchet-1", true);
  }

  @Test
  void restore_withoutSnapshot_failsFast() {
    SlotControllerApi slotApi = mock(SlotControllerApi.class);
    SnapshotControllerApi snapshotApi = mock(SnapshotControllerApi.class);
    ApiClient apiClient = mock(ApiClient.class);

    Slot slotStub =
        new Slot(
            "slot-hatchet-1",
            "hatchet",
            "tenant-uuid-1",
            "172.17.0.1:47434",
            tokenCredentials(),
            SlotStatus.PROVISIONED,
            "http://172.17.0.1:47435",
            null,
            null);
    when(slotApi.acquire(any(AcquireRequest.class))).thenReturn(slotStub);

    KailashSlot kailashSlot =
        KailashSlot.forTestingWithoutSnapshot(apiClient, slotApi, snapshotApi, hatchetSpec());

    assertThatThrownBy(kailashSlot::restore)
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("acquireWithoutSnapshot");
  }
}
