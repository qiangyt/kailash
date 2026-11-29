/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.agent.facade;

import com.wxcount.common.exception.BadRequestException;
import com.wxcount.kailash.agentcore.contract.AgentMessages;
import com.wxcount.kailash.engine.agent.AgentOperationProperties;
import com.wxcount.kailash.engine.agent.dispatch.EmbeddedAgentProperties;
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
import com.wxcount.kailash.engine.tenant.service.TenantRegistryService;
import com.wxcount.kailash.sdk.audit.AuditEventType;
import com.wxcount.kailash.sdk.audit.TriggerSource;
import com.wxcount.kailash.sdk.auth.AuthContext;
import com.wxcount.kailash.sdk.auth.UserRole;
import com.wxcount.kailash.sdk.error.KailashErrorCode;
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

  private static final int PROBE_DETAIL_MAX_LENGTH = 256;

  private final AgentRegistryService agentRegistryService;
  private final InstanceService instanceService;
  private final UserManagementService userManagementService;
  private final AgentOperationProperties properties;
  private final EmbeddedAgentProperties embeddedProperties;
  private final AuditService auditService;
  private final ObjectFactory<AgentRegistryFacade> self;

  public AgentRegistryFacade(
      AgentRegistryService agentRegistryService,
      InstanceService instanceService,
      UserManagementService userManagementService,
      AgentOperationProperties properties,
      EmbeddedAgentProperties embeddedProperties,
      AuditService auditService,
      ObjectFactory<AgentRegistryFacade> self) {
    this.agentRegistryService = agentRegistryService;
    this.instanceService = instanceService;
    this.userManagementService = userManagementService;
    this.properties = properties;
    this.embeddedProperties = embeddedProperties;
    this.auditService = auditService;
    this.self = self;
  }

  public void register(AuthContext.CurrentUser principal, AgentMessages.RegisterRequest request) {
    Authz.requireAgentOrRoot(principal, "agent register");
    PlacementDeclaration placement = resolvePlacementDeclaration(request.instances());
    AccountOwnership ownership = resolveOwnership(principal);
    requireSiteMatrix(ownership, placement.site());
    for (AgentMessages.RegisterRequest.AgentInstanceSpec spec : request.instances()) {
      instanceService.validateAgentInstance(
          spec.category(),
          spec.name(),
          spec.version(),
          spec.endpoint(),
          spec.managementUrl(),
          spec.capacity(),
          spec.supportedVersions());
    }
    self.getObject()
        .registerInTransaction(
            principal.username(),
            ownership.pool(),
            ownership.tenantId(),
            placement.site(),
            placement.weight(),
            request.instances());
  }

  public void registerEmbedded(AgentMessages.RegisterRequest request) {
    PlacementDeclaration placement = resolvePlacementDeclaration(request.instances());
    AccountOwnership ownership =
        new AccountOwnership(AgentEntity.POOL_TENANT, TenantRegistryService.DEFAULT_TENANT_ID);
    requireSiteMatrix(ownership, placement.site());
    for (AgentMessages.RegisterRequest.AgentInstanceSpec spec : request.instances()) {
      instanceService.validateAgentInstance(
          spec.category(),
          spec.name(),
          spec.version(),
          spec.endpoint(),
          spec.managementUrl(),
          spec.capacity(),
          spec.supportedVersions());
    }
    self.getObject()
        .registerInTransaction(
            embeddedProperties.getEmbeddedId(),
            ownership.pool(),
            ownership.tenantId(),
            placement.site(),
            placement.weight(),
            request.instances());
  }

  @Transactional
  public void registerInTransaction(
      String agentId,
      String pool,
      String tenantId,
      String site,
      double weight,
      List<AgentMessages.RegisterRequest.AgentInstanceSpec> instances) {
    Instant now = Instant.now();

    Set<String> staleBefore =
        instanceService.listStaleMarkedAgentInstances().stream()
            .filter(instance -> agentId.equals(instance.getAgentId()))
            .map(instance -> instanceKey(instance.getCategory(), instance.getName()))
            .collect(Collectors.toCollection(HashSet::new));
    agentRegistryService.upsertAgent(agentId, pool, tenantId, site, weight, now);

    Set<String> reportedKeys = new HashSet<>();
    for (AgentMessages.RegisterRequest.AgentInstanceSpec spec : instances) {
      instanceService.persistAgentInstance(
          spec.category(),
          spec.name(),
          spec.version(),
          spec.endpoint(),
          spec.managementUrl(),
          spec.capacity(),
          spec.supportedVersions(),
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

    List<InstanceEntity> unreported =
        instanceService.listAgentInstances(agentId).stream()
            .filter(
                existing ->
                    !reportedKeys.contains(instanceKey(existing.getCategory(), existing.getName())))
            .sorted(Comparator.comparing(InstanceEntity::getName))
            .toList();
    for (InstanceEntity existing : unreported) {
      instanceService.retireUnreportedInstance(existing.getCategory(), existing.getName(), agentId);
    }
    log.info(
        "[agent-registry] register done (full replacement), agentId={}, instances={}, removed={}",
        agentId,
        instances.size(),
        unreported.size());
    auditRecoveryIfNeeded(agentId, staleBefore);
  }

  private void auditRecoveryIfNeeded(String agentId, Set<String> staleBefore) {
    if (staleBefore.isEmpty()) {
      return;
    }
    List<String> recovered =
        instanceService.listAgentInstances(agentId).stream()
            .filter(InstanceEntity::isHealthy)
            .map(instance -> instanceKey(instance.getCategory(), instance.getName()))
            .filter(staleBefore::contains)
            .sorted()
            .toList();
    if (recovered.isEmpty()) {
      return;
    }
    log.info(
        "[agent-health] agent recovered by register, agentId={}, instancesMarkedUp={}",
        agentId,
        recovered);
    auditService.record(
        AuditEventRecord.builder()
            .eventType(AuditEventType.AGENT_UP)
            .outcome(AuditEventRecord.OUTCOME_SUCCESS)
            .operator(agentId)
            .triggerSource(TriggerSource.API)
            .resourceName(agentId)
            .detailJson(
                KailashMetaJson.mapper()
                    .writeValueAsString(Map.of("agentId", agentId, "instancesMarkedUp", recovered)))
            .build());
  }

  public void heartbeat(AuthContext.CurrentUser principal, AgentMessages.HeartbeatRequest request) {
    Authz.requireAgentOrRoot(principal, "agent heartbeat");
    self.getObject().heartbeatInTransaction(principal.username(), request.instances());
  }

  public void heartbeatEmbedded(AgentMessages.HeartbeatRequest request) {
    self.getObject()
        .heartbeatInTransaction(embeddedProperties.getEmbeddedId(), request.instances());
  }

  @Transactional
  public void heartbeatInTransaction(
      String agentId, List<AgentMessages.HeartbeatRequest.AgentInstanceHealth> instances) {

    List<InstanceEntity> owned = new ArrayList<>(instances.size());
    for (AgentMessages.HeartbeatRequest.AgentInstanceHealth health : instances) {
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
      if (!agentId.equals(instance.getAgentId())) {
        throw new BadRequestException(
            KailashErrorCode.INVALID_ARGUMENT,
            "instance "
                + health.category()
                + "/"
                + health.name()
                + " does not belong to agent "
                + agentId);
      }
      owned.add(instance);
    }

    Instant now = Instant.now();
    agentRegistryService.touchHeartbeat(agentId, now);
    int threshold = properties.getHeartbeatUnhealthyStrikes();
    for (int i = 0; i < instances.size(); i++) {
      AgentMessages.HeartbeatRequest.AgentInstanceHealth health = instances.get(i);
      InstanceEntity instance = owned.get(i);
      InstanceService.HealthVerdict verdict =
          InstanceService.resolveHeartbeatHealth(
              instance.isHealthy(), instance.getProbeFailures(), health.healthy(), threshold);

      int applied =
          instanceService.updateAgentInstanceHealthGuarded(
              health.category(),
              health.name(),
              agentId,
              verdict.healthy(),
              now,
              heartbeatDetail(health),
              verdict.probeFailures(),
              instance.isHealthy(),
              instance.getProbeFailures());

      instanceService.updateAgentInstanceGauges(
          health.category(), health.name(), agentId, health.gauges());
      if (applied == 0) {

        log.warn(
            "[agent-registry] heartbeat superseded by concurrent state change (verdict dropped,"
                + " next beat re-evaluates), instance={}/{}, agentId={},"
                + " readState=(healthy={}, probeFailures={}), reported={},"
                + " droppedVerdict=(healthy={}, probeFailures={})",
            health.category(),
            health.name(),
            agentId,
            instance.isHealthy(),
            instance.getProbeFailures(),
            health.healthy(),
            verdict.healthy(),
            verdict.probeFailures());
        continue;
      }
      instanceService.reconcileHeartbeatContexts(
          health.category(), health.name(), health.discoveredContexts());
      logHeartbeatVerdict(instance, health, verdict, threshold);
    }
    log.debug(
        "[agent-registry] heartbeat applied, agentId={}, instances={}, at={}",
        agentId,
        instances.size(),
        now);
  }

  private void logHeartbeatVerdict(
      InstanceEntity instance,
      AgentMessages.HeartbeatRequest.AgentInstanceHealth health,
      InstanceService.HealthVerdict verdict,
      int threshold) {
    boolean flipped = verdict.healthy() != instance.isHealthy();
    if (flipped && !verdict.healthy()) {
      log.warn(
          "[agent-registry] instance marked unhealthy by heartbeat, category={}, name={},"
              + " probeFailures={} (threshold {}), detail={}",
          instance.getCategory(),
          instance.getName(),
          verdict.probeFailures(),
          threshold,
          heartbeatDetail(health));
      return;
    }
    if (flipped) {
      log.info(
          "[agent-registry] instance marked healthy by heartbeat, category={}, name={},"
              + " probeFailures cleared (was {}), detail={}",
          instance.getCategory(),
          instance.getName(),
          instance.getProbeFailures(),
          heartbeatDetail(health));
      return;
    }
    if (!health.healthy() && instance.isHealthy()) {
      log.info(
          "[agent-registry] probe strike {}/{} (still in placement), instance={}/{}, detail={}",
          verdict.probeFailures(),
          threshold,
          instance.getCategory(),
          instance.getName(),
          heartbeatDetail(health));
    }
  }

  public void sweepLongDownAlerts(Set<String> connectedAgentIds) {
    Instant now = Instant.now();
    for (AgentEntity agent : agentRegistryService.listAgents()) {
      if (!connectedAgentIds.contains(agent.getAgentId())) {
        self.getObject().alertLongDownAgent(agent.getAgentId(), now);
      }
    }
  }

  public boolean isAgentIdentityValid(AuthContext.CurrentUser principal) {
    return userManagementService
        .findAccount(principal.username())
        .map(account -> account.getRole() == UserRole.AGENT || account.getRole() == UserRole.ROOT)
        .orElse(false);
  }

  @Transactional
  public void alertLongDownAgent(String agentId, Instant now) {
    AgentEntity agent = agentRegistryService.findAgent(agentId).orElse(null);
    if (agent == null) {
      return;
    }
    Duration down = Duration.between(agent.getLastHeartbeatAt(), now);
    if (down.compareTo(properties.getDownAlertThreshold()) < 0
        || agentRegistryService.hasDownAlertSince(agentId, agent.getLastHeartbeatAt())) {
      return;
    }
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

  @Transactional
  public void applyAgentDown(String agentId, String reason) {
    AgentEntity agent = agentRegistryService.findAgent(agentId).orElse(null);
    if (agent == null) {
      return;
    }
    Instant now = Instant.now();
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
              + " ("
              + reason
              + ")",
          0);
      flipped.add(instance.getCategory() + "/" + instance.getName());
    }
    if (flipped.isEmpty()) {
      return;
    }
    log.error(
        "[agent-health] agent DOWN (ws disconnected), agentId={}, reason={}, lastHeartbeatAt={},"
            + " instancesMarkedDown={}",
        agentId,
        reason,
        agent.getLastHeartbeatAt(),
        flipped);
    auditService.record(
        AuditEventRecord.builder()
            .eventType(AuditEventType.AGENT_DOWN)
            .outcome(AuditEventRecord.OUTCOME_SUCCESS)
            .operator("system")
            .triggerSource(TriggerSource.API)
            .resourceName(agentId)
            .detailJson(
                KailashMetaJson.mapper()
                    .writeValueAsString(
                        Map.of(
                            "agentId", agentId,
                            "reason", reason,
                            "lastHeartbeatAt", agent.getLastHeartbeatAt().toString(),
                            "instancesMarkedDown", flipped)))
            .build());
  }

  private static String instanceKey(String category, String name) {
    return category + "/" + name;
  }

  private static PlacementDeclaration resolvePlacementDeclaration(
      List<AgentMessages.RegisterRequest.AgentInstanceSpec> instances) {
    String site = instances.get(0).site();
    Double weight = instances.get(0).weight();
    for (AgentMessages.RegisterRequest.AgentInstanceSpec spec : instances) {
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

  private static String heartbeatDetail(AgentMessages.HeartbeatRequest.AgentInstanceHealth health) {
    if (health.detail() != null && !health.detail().isBlank()) {
      String prefixed = "agent report: " + health.detail();
      return prefixed.length() <= PROBE_DETAIL_MAX_LENGTH
          ? prefixed
          : prefixed.substring(0, PROBE_DETAIL_MAX_LENGTH - 3) + "...";
    }
    return "agent report: healthy="
        + health.healthy()
        + (health.discoveredContexts() == null
            ? ""
            : ", contexts=" + health.discoveredContexts().size());
  }

  @SuppressWarnings("PMD.UseConcurrentHashMap")
  private static String registerDetailJson(
      AgentMessages.RegisterRequest.AgentInstanceSpec spec, double weight) {
    Map<String, Object> detail = new LinkedHashMap<>();
    detail.put("name", Objects.requireNonNullElse(spec.name(), ""));
    detail.put("endpoint", Objects.requireNonNullElse(spec.endpoint(), ""));
    detail.put("version", Objects.requireNonNullElse(spec.version(), ""));
    detail.put("capacity", spec.capacity());
    detail.put("site", Objects.requireNonNullElse(spec.site(), ""));
    detail.put("weight", weight);
    return KailashMetaJson.mapper().writeValueAsString(detail);
  }
}
