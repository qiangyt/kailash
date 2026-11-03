/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.minio.driver;

import com.wxcount.kailash.sdk.dto.InstanceHandle;
import com.wxcount.kailash.sdk.dto.SlotCredentials;
import com.wxcount.kailash.sdk.slot.CredentialGroupRegistry;
import io.minio.MinioClient;
import io.minio.admin.MinioAdminClient;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.function.Function;

final class MinioInstanceClients {

  record InstanceContext(
      MinioClient dataClient, MinioAdminClient adminClient, CredentialGroupRegistry groups) {}

  private final ConcurrentMap<InstanceHandle, MinioClient> dataClientsByInstance =
      new ConcurrentHashMap<>();

  private final ConcurrentMap<InstanceHandle, MinioAdminClient> adminClientsByInstance =
      new ConcurrentHashMap<>();

  private final Function<InstanceHandle, MinioClient> dataClientFactory;

  private final Function<InstanceHandle, MinioAdminClient> adminClientFactory;

  MinioInstanceClients(
      Function<InstanceHandle, MinioClient> dataClientFactory,
      Function<InstanceHandle, MinioAdminClient> adminClientFactory) {
    this.dataClientFactory = dataClientFactory;
    this.adminClientFactory = adminClientFactory;
  }

  MinioClient dataClientFor(InstanceHandle instance) {
    return dataClientsByInstance.computeIfAbsent(instance, k -> dataClientFactory.apply(instance));
  }

  MinioAdminClient adminClientFor(InstanceHandle instance) {
    return adminClientsByInstance.computeIfAbsent(
        instance, k -> adminClientFactory.apply(instance));
  }

  static MinioClient adminDataClient(InstanceHandle instance) {
    SlotCredentials admin = instance.adminCredentials();
    MinioClient client =
        MinioClient.builder()
            .endpoint(instance.endpoint())
            .credentials(admin.username(), admin.password())
            .build();

    client.setTimeout(5_000, 10_000, 10_000);
    return client;
  }

  static MinioAdminClient adminAdminClient(InstanceHandle instance) {
    SlotCredentials admin = instance.adminCredentials();
    MinioAdminClient client =
        MinioAdminClient.builder()
            .endpoint(instance.endpoint())
            .credentials(admin.username(), admin.password())
            .build();

    client.setTimeout(5_000, 10_000, 10_000);
    return client;
  }
}
