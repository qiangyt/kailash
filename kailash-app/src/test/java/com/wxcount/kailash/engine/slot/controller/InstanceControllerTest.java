/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot.controller;

import com.wxcount.common.exception.BadRequestException;
import com.wxcount.common.exception.NotFoundException;
import com.wxcount.common.json.Jackson;
import com.wxcount.framework.tenant.TenantContext;
import com.wxcount.framework.web.FrameworkExceptionProperties;
import com.wxcount.kailash.engine.slot.facade.InstanceFacade;
import com.wxcount.kailash.sdk.dto.InstanceDescriptor;
import com.wxcount.kailash.sdk.dto.InstanceRegistration;
import com.wxcount.kailash.sdk.dto.SlotCredentials;
import com.wxcount.kailash.sdk.error.SlotErrorCode;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(InstanceController.class)
@ContextConfiguration(classes = {EngineWebSliceConfig.class, InstanceController.class})
class InstanceControllerTest {

  @Autowired MockMvc mvc;

  @MockitoBean InstanceFacade facade;

  @MockitoBean Jackson jackson;
  @MockitoBean FrameworkExceptionProperties frameworkExceptionProperties;
  @MockitoBean TenantContext tenantContext;

  private final tools.jackson.databind.ObjectMapper mapper =
      new tools.jackson.databind.ObjectMapper();

  @Test
  void putReturns200WithDescriptor() throws Exception {
    InstanceDescriptor descriptor =
        new InstanceDescriptor(
            "pg-1",
            "postgresql",
            "17",
            "jdbc:postgresql://pg:5432/kailash",
            null,
            true,
            0L,
            1,
            "LOCAL",
            null);
    when(facade.registerInstance(eq("postgresql"), eq("pg-1"), any(InstanceRegistration.class)))
        .thenReturn(descriptor);

    mvc.perform(
            put("/api/categories/{category}/instances/{name}", "postgresql", "pg-1")
                .contentType(MediaType.APPLICATION_JSON)
                .content(mapper.writeValueAsString(registration())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.name").value("pg-1"))
        .andExpect(jsonPath("$.category").value("postgresql"))
        .andExpect(jsonPath("$.healthy").value(true))
        .andExpect(jsonPath("$.adminCredentials").doesNotExist());
  }

  @Test
  void putVersionMismatch400() throws Exception {
    when(facade.registerInstance(eq("postgresql"), eq("pg-1"), any(InstanceRegistration.class)))
        .thenThrow(
            new BadRequestException(
                SlotErrorCode.INSTANCE_VERSION_UNSUPPORTED,
                "category postgresql supported versions: [18.*], got: 17"));

    mvc.perform(
            put("/api/categories/{category}/instances/{name}", "postgresql", "pg-1")
                .contentType(MediaType.APPLICATION_JSON)
                .content(mapper.writeValueAsString(registration())))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.messageKey").value("kailash.slot.instance_version_unsupported"))
        .andExpect(jsonPath("$.code").value("SLOT-1011"));
  }

  @Test
  void deleteUnknown404() throws Exception {
    doThrow(
            new NotFoundException(
                SlotErrorCode.INSTANCE_NOT_FOUND, "instance postgresql/nope is not registered"))
        .when(facade)
        .deregisterInstance("postgresql", "nope");

    mvc.perform(delete("/api/categories/{category}/instances/{name}", "postgresql", "nope"))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.messageKey").value("kailash.slot.instance_not_found"))
        .andExpect(jsonPath("$.code").value("SLOT-1014"));
  }

  @Test
  void getListRedacted() throws Exception {

    when(facade.listInstances("postgresql"))
        .thenReturn(
            List.of(
                new InstanceDescriptor(
                    "pg-1",
                    "postgresql",
                    "17",
                    "jdbc:postgresql://pg:5432/kailash",
                    null,
                    true,
                    2L,
                    1,
                    "LOCAL",
                    null),
                new InstanceDescriptor(
                    "pg-2",
                    "postgresql",
                    "18",
                    "jdbc:postgresql://pg2:5432/kailash",
                    null,
                    false,
                    0L,
                    1,
                    "LOCAL",
                    null)));

    mvc.perform(get("/api/categories/{category}/instances", "postgresql"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$").isArray())
        .andExpect(jsonPath("$[0].name").value("pg-1"))
        .andExpect(jsonPath("$[0].version").value("17"))
        .andExpect(jsonPath("$[0].endpoint").value("jdbc:postgresql://pg:5432/kailash"))
        .andExpect(jsonPath("$[0].healthy").value(true))
        .andExpect(jsonPath("$[0].activeSlots").value(2))
        .andExpect(jsonPath("$[1].name").value("pg-2"))
        .andExpect(jsonPath("$[1].healthy").value(false))
        .andExpect(jsonPath("$[0].adminCredentials").doesNotExist())
        .andExpect(jsonPath("$[1].adminCredentials").doesNotExist());
  }

  @Test
  void putWithoutAuthDelegatesToFacade() throws Exception {
    mvc.perform(
            put("/api/categories/{category}/instances/{name}", "postgresql", "pg-1")
                .contentType(MediaType.APPLICATION_JSON)
                .content(mapper.writeValueAsString(registration())))
        .andExpect(status().isOk());
    verify(facade).registerInstance(eq("postgresql"), eq("pg-1"), any(InstanceRegistration.class));
  }

  @Test
  void deleteWithoutAuthDelegatesToFacade() throws Exception {
    mvc.perform(delete("/api/categories/{category}/instances/{name}", "postgresql", "pg-1"))
        .andExpect(status().isOk());
    verify(facade).deregisterInstance("postgresql", "pg-1");
  }

  private static InstanceRegistration registration() {
    return new InstanceRegistration(
        "17",
        "jdbc:postgresql://pg:5432/kailash",
        null,
        new SlotCredentials("postgres", "pg-secret", null),
        1,
        null);
  }
}
