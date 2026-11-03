/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot.facade;

import com.wxcount.kailash.engine.audit.service.AuditEventRecord;
import com.wxcount.kailash.engine.audit.service.AuditService;
import com.wxcount.kailash.engine.auth.service.Authz;
import com.wxcount.kailash.engine.config.KailashMetaJson;
import com.wxcount.kailash.engine.slot.pool.InstanceService;
import com.wxcount.kailash.engine.slot.repository.InstanceEntity;
import com.wxcount.kailash.sdk.api.InstancesApi;
import com.wxcount.kailash.sdk.audit.AuditEventType;
import com.wxcount.kailash.sdk.audit.TriggerSource;
import com.wxcount.kailash.sdk.auth.AuthContext;
import com.wxcount.kailash.sdk.dto.InstanceDescriptor;
import com.wxcount.kailash.sdk.dto.InstanceRegistration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.springframework.beans.factory.ObjectFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
public class InstanceFacade implements InstancesApi {

  private final InstanceService instanceService;
  private final ObjectFactory<InstanceFacade> self;
  private final AuditService auditService;

  public InstanceFacade(
      InstanceService instanceService,
      ObjectFactory<InstanceFacade> self,
      AuditService auditService) {
    this.instanceService = instanceService;
    this.self = self;
    this.auditService = auditService;
  }

  @Override
  public InstanceDescriptor registerInstance(
      String category, String name, InstanceRegistration registration) {
    Authz.requireRoot(AuthContext.get(), "instance registration");
    InstanceService.RegistrationPlan plan =
        instanceService.validateAndProbe(category, name, registration);
    InstanceDescriptor descriptor =
        self.getObject().registerInTransaction(category, name, registration, plan.existing());
    auditService.record(
        AuditEventRecord.builder()
            .eventType(AuditEventType.INSTANCE_REGISTER)
            .outcome(AuditEventRecord.OUTCOME_SUCCESS)
            .operator(AuthContext.get().username())
            .triggerSource(TriggerSource.API)
            .category(category)
            .detailJson(registerDetailJson(name, registration))
            .build());
    return descriptor;
  }

  @Transactional
  public InstanceDescriptor registerInTransaction(
      String category, String name, InstanceRegistration registration, InstanceEntity existing) {
    return instanceService.persistRegistration(category, name, registration, existing);
  }

  @Override
  @Transactional
  public void deregisterInstance(String category, String name) {
    Authz.requireRoot(AuthContext.get(), "instance registration");
    instanceService.deregister(category, name);
    auditService.record(
        AuditEventRecord.builder()
            .eventType(AuditEventType.INSTANCE_DEREGISTER)
            .outcome(AuditEventRecord.OUTCOME_SUCCESS)
            .operator(AuthContext.get().username())
            .triggerSource(TriggerSource.API)
            .category(category)
            .detailJson(deregisterDetailJson(name))
            .build());
  }

  @Transactional
  public int updateInstanceHealth(
      String category, String name, boolean healthy, Instant at, String detail, int failures) {
    return instanceService.updateHealth(category, name, healthy, at, detail, failures);
  }

  public void probeCycle() {
    for (InstanceService.ProbeOutcome outcome : instanceService.probeOnce()) {
      self.getObject()
          .updateInstanceHealth(
              outcome.category(),
              outcome.name(),
              outcome.healthy(),
              Instant.now(),
              outcome.health().detail(),
              outcome.failures());

      if (outcome.wasHealthy() != outcome.healthy()) {
        auditService.record(
            AuditEventRecord.builder()
                .eventType(AuditEventType.INSTANCE_HEALTH_CHANGE)
                .outcome(AuditEventRecord.OUTCOME_SUCCESS)
                .operator("system")
                .triggerSource(TriggerSource.SWEEPER)
                .category(outcome.category())
                .detailJson(
                    healthChangeDetailJson(
                        outcome.name(),
                        outcome.healthy(),
                        outcome.wasHealthy(),
                        outcome.health().detail()))
                .build());
      }
    }
  }

  @Override
  @Transactional(readOnly = true)
  public List<InstanceDescriptor> listInstances(String category) {
    return instanceService.list(category, Authz.tenantOf(AuthContext.get()));
  }

  @SuppressWarnings("PMD.UseConcurrentHashMap")
  private static String registerDetailJson(String name, InstanceRegistration registration) {
    Map<String, Object> detail = new LinkedHashMap<>();
    detail.put("name", Objects.requireNonNullElse(name, ""));
    detail.put("endpoint", Objects.requireNonNullElse(registration.endpoint(), ""));
    detail.put("version", Objects.requireNonNullElse(registration.version(), ""));
    detail.put("capacity", registration.capacity());
    return KailashMetaJson.mapper().writeValueAsString(detail);
  }

  private static String deregisterDetailJson(String name) {
    return KailashMetaJson.mapper()
        .writeValueAsString(Map.of("name", Objects.requireNonNullElse(name, "")));
  }

  @SuppressWarnings("PMD.UseConcurrentHashMap")
  private static String healthChangeDetailJson(
      String name, boolean healthy, boolean wasHealthy, String probeDetail) {
    Map<String, Object> detail = new LinkedHashMap<>();
    detail.put("name", Objects.requireNonNullElse(name, ""));
    detail.put("healthy", healthy);
    detail.put("wasHealthy", wasHealthy);
    detail.put("detail", Objects.requireNonNullElse(probeDetail, ""));
    return KailashMetaJson.mapper().writeValueAsString(detail);
  }
}
