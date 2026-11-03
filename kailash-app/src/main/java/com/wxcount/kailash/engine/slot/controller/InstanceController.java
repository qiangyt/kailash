/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot.controller;

import com.wxcount.kailash.engine.slot.facade.InstanceFacade;
import com.wxcount.kailash.sdk.api.InstancesApi;
import com.wxcount.kailash.sdk.dto.InstanceDescriptor;
import com.wxcount.kailash.sdk.dto.InstanceRegistration;
import io.swagger.v3.oas.annotations.Operation;
import java.util.List;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api")
public class InstanceController implements InstancesApi {

  private final InstanceFacade facade;

  public InstanceController(InstanceFacade facade) {
    this.facade = facade;
  }

  @Operation(operationId = "registerInstance")
  @PutMapping("/categories/{category}/instances/{name}")
  public InstanceDescriptor registerInstanceEndpoint(
      @PathVariable String category,
      @PathVariable String name,
      @RequestBody InstanceRegistration registration) {
    return registerInstance(category, name, registration);
  }

  @Operation(operationId = "deregisterInstance")
  @DeleteMapping("/categories/{category}/instances/{name}")
  public void deregisterInstanceEndpoint(@PathVariable String category, @PathVariable String name) {
    deregisterInstance(category, name);
  }

  @Operation(operationId = "listInstances")
  @GetMapping("/categories/{category}/instances")
  public List<InstanceDescriptor> listInstancesEndpoint(@PathVariable String category) {
    return listInstances(category);
  }

  @Override
  public InstanceDescriptor registerInstance(
      String category, String name, InstanceRegistration registration) {
    return facade.registerInstance(category, name, registration);
  }

  @Override
  public void deregisterInstance(String category, String name) {
    facade.deregisterInstance(category, name);
  }

  @Override
  public List<InstanceDescriptor> listInstances(String category) {
    return facade.listInstances(category);
  }
}
