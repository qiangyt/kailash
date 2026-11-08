/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: MIT
 */
package com.wxcount.kailash.client.api;

import com.wxcount.common.rest.ApiClient;
import com.wxcount.kailash.sdk.dto.InstanceRegistration;
import java.util.List;
import tools.jackson.core.type.TypeReference;

@SuppressWarnings("PMD.ExcessiveParameterList")
public class InstanceControllerApi implements com.wxcount.kailash.sdk.api.InstancesApi {

  private final ApiClient apiClient;

  public InstanceControllerApi(ApiClient apiClient) {
    this.apiClient = apiClient;
  }

  @Override
  public void deregisterInstance(String category, String name) {
    String path =
        "/api/categories/{category}/instances/{name}"
            .replace("{" + "category" + "}", String.valueOf(category))
            .replace("{" + "name" + "}", String.valueOf(name));

    apiClient.exchange().delete(path, Void.class);
  }

  @Override

  @SuppressWarnings("PMD.UseDiamondOperator")
  public List<com.wxcount.kailash.sdk.dto.InstanceDescriptor> listInstances(String category) {
    String path =
        "/api/categories/{category}/instances"
            .replace("{" + "category" + "}", String.valueOf(category));

    return apiClient
        .exchange()
        .get(path, new TypeReference<List<com.wxcount.kailash.sdk.dto.InstanceDescriptor>>() {});
  }

  @Override
  public com.wxcount.kailash.sdk.dto.InstanceDescriptor registerInstance(
      String category, String name, InstanceRegistration instanceRegistration) {
    String path =
        "/api/categories/{category}/instances/{name}"
            .replace("{" + "category" + "}", String.valueOf(category))
            .replace("{" + "name" + "}", String.valueOf(name));

    return apiClient
        .exchange()
        .put(path, instanceRegistration, com.wxcount.kailash.sdk.dto.InstanceDescriptor.class);
  }
}
