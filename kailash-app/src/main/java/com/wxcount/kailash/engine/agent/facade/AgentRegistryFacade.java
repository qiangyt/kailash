/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.agent.facade;

import com.wxcount.common.exception.BadRequestException;
import com.wxcount.kailash.cdprelay.remote.dto.AgentHeartbeatRequest;
import com.wxcount.kailash.cdprelay.remote.dto.AgentRegisterRequest;
import com.wxcount.kailash.cdprelay.remote.dto.AgentRegisterResponse;
import com.wxcount.kailash.engine.agent.AgentOperationProperties;
import com.wxcount.kailash.engine.agent.repository.AgentEntity;
import com.wxcount.kailash.engine.agent.service.AgentRegistryService;
import com.wxcount.kailash.engine.audit.service.AuditEventRecord;
import com.wxcount.kailash.engine.audit.service.AuditService;
import com.wxcount.kailash.engine.auth.repository.UserEntity;
import com.wxcount.kailash.engine.auth.service.Authz;
import com.wxcount.kailash.engine.auth.service.UserManagementService;
import com.wxcount.kailash.engine.config.KailashMetaJson;
import com.wxcount.kailash.engine.slot.pool.InstanceService;
import com.wxcount.kailash.engine.slot.repository.InstanceEntity;
import com.wxcount.kailash.sdk.audit.AuditEventType;
import com.wxcount.kailash.sdk.audit.TriggerSource;
import com.wxcount.kailash.sdk.auth.AuthContext;
import com.wxcount.kailash.sdk.auth.UserRole;
import com.wxcount.kailash.sdk.dto.SlotSpec;
import com.wxcount.kailash.sdk.error.KailashErrorCode;
import com.wxcount.kailash.sdk.util.SdkVersions;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
@Slf4j

@SuppressWarnings("PMD.CouplingBetweenObjects")
public class AgentRegistryFacade {

  private final AgentRegistryService agentRegistryService;
  private final InstanceService instanceService;
  private final UserManagementService userManagementService;
  private final AgentOperationProperties properties;
  private final AuditService auditService;
  private final ObjectFactory<AgentRegistryFacade> self;

  public AgentRegistryFacade(
      AgentRegistryService agentRegistryService,
      InstanceService instanceService,
      UserManagementService userManagementService,
      AgentOperationProperties properties,
      AuditService auditService,
      ObjectFactory<AgentRegistryFacade> self) {
    this.agentRegistryService = agentRegistryService;
    this.instanceService = instanceService;
    this.userManagementService = userManagementService;
    this.properties = properties;
    this.auditService = auditService;
    this.self = self;
  }

  public AgentRegisterResponse register(
      AuthContext.CurrentUser principal, AgentRegisterRequest request) {
    Authz.requireAgentOrRoot(principal, "agent register");
    PlacementDeclaration placement = resolvePlacementDeclaration(request.instances());
    AccountOwnership ownership = resolveOwnership(principal);
    requireSiteMatrix(ownership, placement.site());
    for (AgentRegisterRequest.AgentInstanceSpec spec : request.instances()) {
      instanceService.validateAgentInstance(
          spec.category(),
          spec.name(),
          spec.version(),
          spec.endpoint(),
          spec.managementUrl(),
          spec.capacity());
    }
    return self.getObject()
        .registerInTransaction(
            principal.username(),
            ownership.pool(),
            ownership.tenantId(),
            placement.site(),
            placement.weight(),
            request.instances());
  }

  @Transactional
  public AgentRegisterResponse registerInTransaction(
      String agentId,
      String pool,
      String tenantId,
      String site,
      double weight,
      List<AgentRegisterRequest.AgentInstanceSpec> instances) {
    Instant now = Instant.now();
    agentRegistryService.upsertAgent(agentId, pool, tenantId, site, weight, now);

    Set<String> reportedKeys = new HashSet<>();
    for (AgentRegisterRequest.AgentInstanceSpec spec : instances) {
      instanceService.persistAgentInstance(
          spec.category(),
          spec.name(),
          spec.version(),
          spec.endpoint(),
          spec.managementUrl(),
          spec.capacity(),
          agentId,
          tenantId,
          site);
      reportedKeys.add(instanceKey(spec.category(), spec.name()));
      auditService.record(
          AuditEventRecord.builder()
              .eventType(AuditEventType.INSTANCE_REGISTER)
              .outcome(AuditEventRecord.OUTCOME_SUCCESS)
              .operator(agentId)
              .triggerSource(TriggerSource.API)
              .category(spec.category())
              .resourceName(spec.name())
              .detailJson(registerDetailJson(spec, weight))
              .build());
    }

    List<String> retiring = new ArrayList<>();

    List<InstanceEntity> unreported =
        instanceService.listAgentInstances(agentId).stream()
            .filter(
                existing ->
                    !reportedKeys.contains(instanceKey(existing.getCategory(), existing.getName())))
            .sorted(Comparator.comparing(InstanceEntity::getName))
            .toList();
    for (InstanceEntity existing : unreported) {
      boolean deleted =
          instanceService.retireUnreportedInstance(
              existing.getCategory(), existing.getName(), agentId);
      if (!deleted) {
        retiring.add(existing.getCategory() + "/" + existing.getName());
        auditService.record(
            AuditEventRecord.builder()
                .eventType(AuditEventType.INSTANCE_HEALTH_CHANGE)
                .outcome(AuditEventRecord.OUTCOME_FAILURE)
                .operator("system")
                .triggerSource(TriggerSource.API)
                .category(existing.getCategory())
                .resourceName(existing.getName())
                .failureReason("unreported at agent register (active slots keep the row offline)")
                .detailJson(retiringDetailJson(existing, agentId))
                .build());
      }
    }
    if (!retiring.isEmpty()) {
      log.warn(
          "[agent-registry] unreported instances kept offline (active slots), agentId={},"
              + " instances={}",
          agentId,
          retiring);
    }

    @SuppressWarnings("PMD.UseProperClassLoader")
    String sdkVersion = SdkVersions.currentSdkVersion(SlotSpec.class.getClassLoader()).orElse(null);
    log.info(
        "[agent-registry] register done, agentId={}, instances={}, retired-or-offline={}",
        agentId,
        instances.size(),
        retiring);
    return new AgentRegisterResponse(agentId, properties.getHeartbeatIntervalSeconds(), sdkVersion);
  }

  public void heartbeat(AuthContext.CurrentUser principal, AgentHeartbeatRequest request) {
    Authz.requireAgentOrRoot(principal, "agent heartbeat");
    self.getObject().heartbeatInTransaction(principal.username(), request.instances());
  }

  @Transactional
  public void heartbeatInTransaction(
      String agentId, List<AgentHeartbeatRequest.AgentInstanceHealth> instances) {
    for (AgentHeartbeatRequest.AgentInstanceHealth health : instances) {
      InstanceEntity instance =
          instanceService
              .findInstance(health.category(), health.name())
              .orElseThrow(
                  () ->
                      new BadRequestException(
                          KailashErrorCode.INVALID_ARGUMENT,
                          "unknown instance in heartbeat: "
                              + health.category()
                              + "/"
                              + health.name()
                              + ", register it first"));
      if (!InstanceEntity.ORIGIN_AGENT.equals(instance.getOrigin())
          || !agentId.equals(instance.getAgentId())) {
        throw new BadRequestException(
            KailashErrorCode.INVALID_ARGUMENT,
            "instance "
                + health.category()
                + "/"
                + health.name()
                + " does not belong to agent "
                + agentId);
      }
    }

    Instant now = Instant.now();
    agentRegistryService.touchHeartbeat(agentId, now);
    for (AgentHeartbeatRequest.AgentInstanceHealth health : instances) {
      instanceService.updateAgentInstanceHealth(
          health.category(),
          health.name(),
          agentId,
          health.healthy(),
          now,
          heartbeatDetail(health));
      instanceService.reconcileHeartbeatContexts(
          health.category(), health.name(), health.discoveredContexts());
    }
    log.debug(
        "[agent-registry] heartbeat applied, agentId={}, instances={}, at={}",
        agentId,
        instances.size(),
        now);
  }

  public void sweepAgentHealth() {
    Instant now = Instant.now();
    Instant cutoff = now.minus(properties.getHeartbeatTimeout());
    for (AgentEntity stale : agentRegistryService.findAgentsStaleBefore(cutoff)) {
      self.getObject().applyStaleAgent(stale.getAgentId(), now, cutoff);
    }
    Map<String, List<InstanceEntity>> markedByAgent =
        instanceService.listStaleMarkedAgentInstances().stream()
            .filter(instance -> instance.getAgentId() != null)
            .collect(Collectors.groupingBy(InstanceEntity::getAgentId));
    for (Map.Entry<String, List<InstanceEntity>> entry : markedByAgent.entrySet()) {
      self.getObject().applyAgentRecovery(entry.getKey(), entry.getValue(), now, cutoff);
    }
  }

  @Transactional
  public void applyStaleAgent(String agentId, Instant now, Instant cutoff) {
    AgentEntity agent = agentRegistryService.findAgent(agentId).orElse(null);
    if (agent == null || !agent.getLastHeartbeatAt().isBefore(cutoff)) {
      return;
    }
    List<String> flipped = new ArrayList<>();
    for (InstanceEntity instance : instanceService.listAgentInstances(agentId)) {
      if (!instance.isHealthy()) {
        continue;
      }
      instanceService.updateAgentInstanceHealth(
          instance.getCategory(),
          instance.getName(),
          agentId,
          false,
          now,
          InstanceService.STALE_DETAIL_PREFIX
              + " since "
              + agent.getLastHeartbeatAt()
              + " (heartbeat-timeout="
              + properties.getHeartbeatTimeout()
              + ")");
      flipped.add(instance.getCategory() + "/" + instance.getName());
    }
    Duration down = Duration.between(agent.getLastHeartbeatAt(), now);
    if (!flipped.isEmpty()) {
      log.error(
          "[agent-health] agent DOWN (heartbeat stale), agentId={}, lastHeartbeatAt={},"
              + " instancesMarkedDown={}",
          agentId,
          agent.getLastHeartbeatAt(),
          flipped);
      auditService.record(
          AuditEventRecord.builder()
              .eventType(AuditEventType.AGENT_DOWN)
              .outcome(AuditEventRecord.OUTCOME_SUCCESS)
              .operator("system")
              .triggerSource(TriggerSource.SWEEPER)
              .resourceName(agentId)
              .detailJson(
                  KailashMetaJson.mapper()
                      .writeValueAsString(
                          Map.of(
                              "agentId",
                              agentId,
                              "lastHeartbeatAt",
                              agent.getLastHeartbeatAt().toString(),
                              "heartbeatTimeout",
                              properties.getHeartbeatTimeout().toString(),
                              "instancesMarkedDown",
                              flipped)))
              .build());
      return;
    }

    if (down.compareTo(properties.getDownAlertThreshold()) >= 0
        && !agentRegistryService.hasDownAlertSince(agentId, agent.getLastHeartbeatAt())) {
      log.error(
          "[agent-health] agent still DOWN past alert threshold, agentId={}, down={},"
              + " threshold={}",
          agentId,
          down,
          properties.getDownAlertThreshold());
      auditService.record(
          AuditEventRecord.builder()
              .eventType(AuditEventType.AGENT_DOWN_ALERT)
              .outcome(AuditEventRecord.OUTCOME_FAILURE)
              .operator("system")
              .triggerSource(TriggerSource.SWEEPER)
              .resourceName(agentId)
              .failureReason("agent down longer than alert threshold")
              .detailJson(
                  KailashMetaJson.mapper()
                      .writeValueAsString(
                          Map.of(
                              "agentId", agentId,
                              "down", down.toString(),
                              "downAlertThreshold", properties.getDownAlertThreshold().toString(),
                              "lastHeartbeatAt", agent.getLastHeartbeatAt().toString())))
              .build());
    }
  }

  @Transactional
  public void applyAgentRecovery(
      String agentId, List<InstanceEntity> marked, Instant now, Instant cutoff) {
    AgentEntity agent = agentRegistryService.findAgent(agentId).orElse(null);
    if (agent == null || agent.getLastHeartbeatAt().isBefore(cutoff)) {
      return;
    }
    List<String> recovered = new ArrayList<>();
    for (InstanceEntity instance : marked) {
      int updated =
          instanceService.updateAgentInstanceHealth(
              instance.getCategory(),
              instance.getName(),
              agentId,
              true,
              now,
              "heartbeat resumed at "
                  + agent.getLastHeartbeatAt()
                  + " (stale marker cleared by sweeper)",
              InstanceService.STALE_DETAIL_PREFIX);
      if (updated > 0) {
        recovered.add(instance.getCategory() + "/" + instance.getName());
      } else {
        log.debug(
            "[agent-health] recovery skipped (stale marker already overwritten): {}/{}, agentId={}",
            instance.getCategory(),
            instance.getName(),
            agentId);
      }
    }
    if (recovered.isEmpty()) {
      return;
    }
    log.info(
        "[agent-health] agent heartbeat resumed, agentId={}, instancesMarkedUp={}",
        agentId,
        recovered);
    auditService.record(
        AuditEventRecord.builder()
            .eventType(AuditEventType.AGENT_UP)
            .outcome(AuditEventRecord.OUTCOME_SUCCESS)
            .operator("system")
            .triggerSource(TriggerSource.SWEEPER)
            .resourceName(agentId)
            .detailJson(
                KailashMetaJson.mapper()
                    .writeValueAsString(
                        Map.of(
                            "agentId", agentId,
                            "lastHeartbeatAt", agent.getLastHeartbeatAt().toString(),
                            "instancesMarkedUp", recovered)))
            .build());
  }

  private static String instanceKey(String category, String name) {
    return category + "/" + name;
  }

  private static PlacementDeclaration resolvePlacementDeclaration(
      List<AgentRegisterRequest.AgentInstanceSpec> instances) {
    String site = instances.get(0).site();
    Double weight = instances.get(0).weight();
    for (AgentRegisterRequest.AgentInstanceSpec spec : instances) {
      if (!Objects.equals(site, spec.site())) {
        throw new BadRequestException(
            KailashErrorCode.INVALID_ARGUMENT,
            "all instances of one register must declare the same site: "
                + site
                + " vs "
                + spec.site());
      }
      if (!Objects.equals(weight, spec.weight())) {
        throw new BadRequestException(
            KailashErrorCode.INVALID_ARGUMENT,
            "all instances of one register must declare the same weight: "
                + weight
                + " vs "
                + spec.weight());
      }
    }
    if (weight != null && (weight <= 0 || weight > 100)) {
      throw new BadRequestException(
          KailashErrorCode.INVALID_ARGUMENT, "weight must be in (0, 100], got: " + weight);
    }
    return new PlacementDeclaration(site, weight == null ? AgentEntity.DEFAULT_WEIGHT : weight);
  }

  private AccountOwnership resolveOwnership(AuthContext.CurrentUser principal) {
    if (principal.role() == UserRole.ROOT) {
      return new AccountOwnership(AgentEntity.POOL_TENANT, null);
    }
    UserEntity account = userManagementService.requireByUsername(principal.username());
    String pool = account.getAgentPool();
    if (pool == null) {
      throw new BadRequestException(
          KailashErrorCode.INVALID_ARGUMENT,
          "agent account "
              + account.getUsername()
              + " carries no agent pool (platform infrastructure account), instance registration"
              + " not supported");
    }
    if (AgentEntity.POOL_TENANT.equals(pool)) {
      if (account.getTenantId() == null) {
        throw new BadRequestException(
            KailashErrorCode.INVALID_ARGUMENT,
            "tenant pool agent account " + account.getUsername() + " carries no tenant");
      }
      return new AccountOwnership(pool, account.getTenantId());
    }
    return new AccountOwnership(pool, null);
  }

  private static void requireSiteMatrix(AccountOwnership ownership, String site) {
    if (ownership.tenantId() == null) {
      if (site != null) {
        throw new BadRequestException(
            KailashErrorCode.INVALID_ARGUMENT,
            "site must not be declared on register for platform-level agents (PROVIDER pool or"
                + " platform account)");
      }
      return;
    }
    if (site == null || site.isBlank()) {
      throw new BadRequestException(
          KailashErrorCode.INVALID_ARGUMENT,
          "site is required for TENANT pool agent register (isolation key (tenantId, site))");
    }
  }

  private record PlacementDeclaration(String site, double weight) {}

  private record AccountOwnership(String pool, String tenantId) {}

  private static String heartbeatDetail(AgentHeartbeatRequest.AgentInstanceHealth health) {
    return "agent report: healthy="
        + health.healthy()
        + (health.discoveredContexts() == null
            ? ""
            : ", contexts=" + health.discoveredContexts().size());
  }

  @SuppressWarnings("PMD.UseConcurrentHashMap")
  private static String registerDetailJson(
      AgentRegisterRequest.AgentInstanceSpec spec, double weight) {
    Map<String, Object> detail = new LinkedHashMap<>();
    detail.put("name", Objects.requireNonNullElse(spec.name(), ""));
    detail.put("endpoint", Objects.requireNonNullElse(spec.endpoint(), ""));
    detail.put("version", Objects.requireNonNullElse(spec.version(), ""));
    detail.put("capacity", spec.capacity());
    detail.put("site", Objects.requireNonNullElse(spec.site(), ""));
    detail.put("weight", weight);
    return KailashMetaJson.mapper().writeValueAsString(detail);
  }

  @SuppressWarnings("PMD.UseConcurrentHashMap")
  private static String retiringDetailJson(InstanceEntity existing, String agentId) {
    Map<String, Object> detail = new LinkedHashMap<>();
    detail.put("name", Objects.requireNonNullElse(existing.getName(), ""));
    detail.put("agentId", agentId);
    detail.put("healthy", false);
    detail.put("wasHealthy", existing.isHealthy());
    detail.put(
        "detail",
        InstanceService.RETIRING_DETAIL_PREFIX
            + " not reported by agent register (active slots keep the row offline)");
    return KailashMetaJson.mapper().writeValueAsString(detail);
  }
}
