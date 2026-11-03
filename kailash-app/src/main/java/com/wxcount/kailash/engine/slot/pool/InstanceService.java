/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot.pool;

import com.wxcount.common.exception.BadRequestException;
import com.wxcount.common.exception.ConflictException;
import com.wxcount.common.exception.NotFoundException;
import com.wxcount.common.exception.ServiceUnavailableException;
import com.wxcount.kailash.engine.config.SlotDriverRegistry;
import com.wxcount.kailash.engine.placement.service.PlacementDecision;
import com.wxcount.kailash.engine.placement.service.PlacementEngine;
import com.wxcount.kailash.engine.placement.service.PlacementIdentity;
import com.wxcount.kailash.engine.placement.service.PlacementInputs;
import com.wxcount.kailash.engine.slot.InstancePoolProperties;
import com.wxcount.kailash.engine.slot.repository.InstanceEntity;
import com.wxcount.kailash.engine.slot.repository.InstanceRepository;
import com.wxcount.kailash.engine.slot.repository.SlotRepository;
import com.wxcount.kailash.engine.slot.service.CategoryEnablement;
import com.wxcount.kailash.engine.tenant.service.TenantRegistryService;
import com.wxcount.kailash.sdk.driver.SlotDriver;
import com.wxcount.kailash.sdk.dto.InstanceDescriptor;
import com.wxcount.kailash.sdk.dto.InstanceHandle;
import com.wxcount.kailash.sdk.dto.InstanceHealth;
import com.wxcount.kailash.sdk.dto.InstanceRegistration;
import com.wxcount.kailash.sdk.dto.SlotStatus;
import com.wxcount.kailash.sdk.error.KailashErrorCode;
import com.wxcount.kailash.sdk.error.SlotErrorCode;
import com.wxcount.kailash.sdk.slot.CredentialGroupStore;
import com.wxcount.kailash.sdk.slot.VersionMatcher;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

@Slf4j
@Service

@SuppressWarnings("PMD.CouplingBetweenObjects")
public class InstanceService {

  public static final String STALE_DETAIL_PREFIX = "heartbeat stale";

  public static final String RETIRING_DETAIL_PREFIX = "retiring";

  private final InstanceRepository instanceRepository;
  private final SlotDriverRegistry registry;
  private final SlotRepository slotRepository;
  private final CredentialGroupStore groupStore;
  private final CategoryEnablement enablement;
  private final InstancePoolProperties properties;
  private final PlacementInputs placementInputs;

  public InstanceService(
      InstanceRepository instanceRepository,
      SlotDriverRegistry registry,
      SlotRepository slotRepository,
      CredentialGroupStore groupStore,
      CategoryEnablement enablement,
      InstancePoolProperties properties,
      PlacementInputs placementInputs) {
    this.instanceRepository = instanceRepository;
    this.registry = registry;
    this.slotRepository = slotRepository;
    this.groupStore = groupStore;
    this.enablement = enablement;
    this.properties = properties;
    this.placementInputs = placementInputs;
  }

  public record RegistrationPlan(InstanceEntity existing) {}

  public RegistrationPlan validateAndProbe(String category, String name, InstanceRegistration reg) {
    SlotDriver driver = requireInstanceDriver(category);
    if (driver.requiresAdminCredentials() && reg.adminCredentials() == null) {
      throw new BadRequestException(
          KailashErrorCode.INVALID_ARGUMENT,
          "category " + category + " requires adminCredentials on registration, got none");
    }
    requireSupportedVersion(driver, category, reg.version());
    requireCapacityInRange(driver, category, reg.capacity());
    InstanceEntity existing = instanceRepository.findByCategoryAndName(category, name).orElse(null);
    if (existing != null
        && slotRepository.countByInstanceName(category, name) > 0
        && !Objects.equals(existing.getVersion(), reg.version())) {
      throw new ConflictException(
          SlotErrorCode.INSTANCE_HAS_ACTIVE_SLOTS,
          "instance "
              + category
              + "/"
              + name
              + " has active slots, version change rejected: "
              + existing.getVersion()
              + " -> "
              + reg.version());
    }

    EndpointGuard.check(reg.endpoint());
    checkManagementUrlIfPresent(reg.managementUrl());

    InstanceHandle probe =
        new InstanceHandle(
            name,
            category,
            reg.version(),
            reg.endpoint(),
            reg.managementUrl(),
            reg.adminCredentials(),
            reg.attributes());
    InstanceHealth health = driver.probeInstanceHealth(probe);
    if (!health.up()) {
      throw new BadRequestException(
          SlotErrorCode.INSTANCE_UNREACHABLE,
          "instance " + category + "/" + name + " probe failed: " + health.detail());
    }
    return new RegistrationPlan(existing);
  }

  public void validateAgentInstance(
      String category,
      String name,
      String version,
      String endpoint,
      String managementUrl,
      Integer capacity) {
    SlotDriver driver = requireInstanceDriver(category);
    requireSupportedVersion(driver, category, version);
    requireCapacityInRange(driver, category, capacity);
    EndpointGuard.check(endpoint);
    checkManagementUrlIfPresent(managementUrl);
  }

  private SlotDriver requireInstanceDriver(String category) {
    SlotDriver driver =
        registry
            .tryGet(category)
            .orElseThrow(() -> new NotFoundException(SlotErrorCode.CATEGORY_NOT_FOUND));
    if (!driver.requiresInstances()) {
      throw new BadRequestException(
          KailashErrorCode.INVALID_ARGUMENT,
          "category " + category + " is instanceless, instances not accepted");
    }
    return driver;
  }

  private static void requireSupportedVersion(SlotDriver driver, String category, String version) {
    List<String> supported = driver.supportedVersions();
    if (supported.isEmpty()) {
      if (version != null) {
        throw new BadRequestException(
            SlotErrorCode.INSTANCE_VERSION_UNSUPPORTED,
            "category "
                + category
                + " has no version concept, version must be null, got: "
                + version);
      }
      return;
    }
    if (version == null) {
      throw new BadRequestException(
          KailashErrorCode.INVALID_ARGUMENT,
          "category "
              + category
              + " requires concrete instance version (supported: "
              + supported
              + ")");
    }
    if (!VersionMatcher.matches(supported, version)) {
      throw new BadRequestException(
          SlotErrorCode.INSTANCE_VERSION_UNSUPPORTED,
          "category " + category + " supported versions: " + supported + ", got: " + version);
    }
  }

  private static void requireCapacityInRange(SlotDriver driver, String category, Integer capacity) {
    if (capacity == null || capacity < 1 || capacity > driver.maxCapacity()) {
      throw new BadRequestException(
          KailashErrorCode.INVALID_ARGUMENT,
          "capacity must be in [1, "
              + driver.maxCapacity()
              + "] for category "
              + category
              + " (driver maxCapacity), got: "
              + capacity);
    }
  }

  public void persistAgentInstance(
      String category,
      String name,
      String version,
      String endpoint,
      String managementUrl,
      Integer capacity,
      String agentId,
      String tenantId,
      String site) {
    InstanceEntity entity =
        instanceRepository.findByCategoryAndName(category, name).orElseGet(InstanceEntity::new);
    entity.setCategory(category);
    entity.setName(name);
    entity.setOrigin(InstanceEntity.ORIGIN_AGENT);
    entity.setAgentId(agentId);
    entity.setTenantId(tenantId);
    entity.setSite(site);
    entity.setVersion(version);
    entity.setEndpoint(endpoint);
    entity.setManagementUrl(managementUrl);

    entity.setAdminCredentials(null);
    entity.setAttributes(null);
    entity.setCapacity(capacity);
    entity.setHealthy(true);
    entity.setProbeFailures(0);
    if (entity.getRegisteredAt() == null) {
      entity.setRegisteredAt(Instant.now());
    }
    instanceRepository.save(entity);
    log.info(
        "[instance-pool] agent register category={}, name={}, version={}, endpoint={}, capacity={},"
            + " agentId={}, tenantId={}, site={}",
        category,
        name,
        version,
        endpoint,
        capacity,
        agentId,
        tenantId,
        site);
  }

  public List<InstanceEntity> listAgentInstances(String agentId) {
    return instanceRepository.findByOriginAndAgentId(InstanceEntity.ORIGIN_AGENT, agentId);
  }

  public boolean retireUnreportedInstance(String category, String name, String agentId) {
    InstanceEntity locked =
        instanceRepository.findByCategoryAndNameForUpdate(category, name).orElse(null);
    if (locked == null) {
      return true;
    }
    long active = slotRepository.countByInstanceName(category, name);
    if (active == 0) {
      instanceRepository.deleteByCategoryAndName(category, name);
      log.info(
          "[instance-pool] agent instance retired (unreported, no active slots): {}/{}, agentId={}",
          category,
          name,
          agentId);
      return true;
    }
    instanceRepository.updateAgentHealth(
        category,
        name,
        agentId,
        false,
        Instant.now(),
        RETIRING_DETAIL_PREFIX
            + " not reported by agent register ("
            + active
            + " active slots); unreported instances are kept offline until slots are released");
    log.warn(
        "[instance-pool] agent instance unreported but has active slots, marked offline: {}/{},"
            + " agentId={}, activeSlots={}",
        category,
        name,
        agentId,
        active);
    return false;
  }

  public int updateAgentInstanceHealth(
      String category, String name, String agentId, boolean healthy, Instant at, String detail) {
    return instanceRepository.updateAgentHealth(category, name, agentId, healthy, at, detail);
  }

  public int updateAgentInstanceHealth(
      String category,
      String name,
      String agentId,
      boolean healthy,
      Instant at,
      String detail,
      String stalePrefix) {
    return instanceRepository.updateAgentHealth(
        category, name, agentId, healthy, at, detail, stalePrefix);
  }

  public List<InstanceEntity> listStaleMarkedAgentInstances() {
    return instanceRepository.findByOriginAndHealthyFalseAndLastProbeDetailStartingWith(
        InstanceEntity.ORIGIN_AGENT, STALE_DETAIL_PREFIX);
  }

  public void reconcileHeartbeatContexts(String category, String name, Set<String> discovered) {
    if (discovered == null || discovered.isEmpty()) {
      return;
    }
    reconcileDiscoveredContexts(category, name, discovered);
  }

  private static void checkManagementUrlIfPresent(String managementUrl) {
    if (managementUrl != null) {
      EndpointGuard.check(managementUrl);
    }
  }

  public InstanceDescriptor persistRegistration(
      String category, String name, InstanceRegistration reg, InstanceEntity existing) {

    InstanceEntity entity = existing != null ? existing : new InstanceEntity();
    entity.setCategory(category);
    entity.setName(name);
    entity.setVersion(reg.version());
    entity.setEndpoint(reg.endpoint());
    entity.setManagementUrl(reg.managementUrl());
    entity.setAdminCredentials(reg.adminCredentials());
    entity.setAttributes(reg.attributes());
    entity.setCapacity(reg.capacity());
    entity.setHealthy(true);

    entity.setProbeFailures(0);
    if (entity.getRegisteredAt() == null) {
      entity.setRegisteredAt(Instant.now());
    }
    if (existing == null) {

      entity.setTenantId(TenantRegistryService.DEFAULT_TENANT_ID);
    }
    instanceRepository.save(entity);
    log.info(
        "[instance-pool] register category={}, name={}, version={}, endpoint={}, capacity={}",
        category,
        name,
        reg.version(),
        reg.endpoint(),
        reg.capacity());
    return new InstanceDescriptor(
        entity.getName(),
        entity.getCategory(),
        entity.getVersion(),
        entity.getEndpoint(),
        entity.getManagementUrl(),
        true,
        slotRepository.countByInstanceName(category, name),
        entity.getCapacity(),
        entity.getOrigin(),
        entity.getAgentId(),
        entity.getTenantId(),
        entity.getSite());
  }

  public void deregister(String category, String name) {
    instanceRepository
        .findByCategoryAndNameForUpdate(category, name)
        .orElseThrow(
            () ->
                new NotFoundException(
                    SlotErrorCode.INSTANCE_NOT_FOUND,
                    "instance " + category + "/" + name + " is not registered"));
    long active = slotRepository.countByInstanceName(category, name);
    if (active > 0) {
      throw new ConflictException(
          SlotErrorCode.INSTANCE_HAS_ACTIVE_SLOTS,
          "instance "
              + category
              + "/"
              + name
              + " has "
              + active
              + " active slots, release them first");
    }
    instanceRepository.deleteByCategoryAndName(category, name);
    log.info("[instance-pool] deregister category={}, name={}", category, name);
  }

  public List<InstanceDescriptor> list(String category) {
    return list(category, null);
  }

  public List<InstanceDescriptor> list(String category, String tenantFilter) {
    registry
        .tryGet(category)
        .orElseThrow(
            () ->
                new NotFoundException(
                    SlotErrorCode.CATEGORY_NOT_FOUND, "category " + category + " not found"));
    List<InstanceEntity> rows =
        tenantFilter == null
            ? instanceRepository.findByCategory(category)
            : instanceRepository.findByCategoryAndTenantId(category, tenantFilter);
    return rows.stream().map(this::toDescriptor).toList();
  }

  private InstanceDescriptor toDescriptor(InstanceEntity entity) {
    return new InstanceDescriptor(
        entity.getName(),
        entity.getCategory(),
        entity.getVersion(),
        entity.getEndpoint(),
        entity.getManagementUrl(),
        entity.isHealthy(),
        slotRepository.countByInstanceName(entity.getCategory(), entity.getName()),
        entity.getCapacity(),
        entity.getOrigin(),
        entity.getAgentId(),
        entity.getTenantId(),
        entity.getSite());
  }

  public Optional<InstanceEntity> findInstance(String category, String name) {
    return instanceRepository.findByCategoryAndName(category, name);
  }

  public record InstanceOrigin(String origin, String agentId) {

    public boolean isAgent() {
      return InstanceEntity.ORIGIN_AGENT.equals(origin);
    }
  }

  public Optional<InstanceOrigin> findOrigin(String category, String name) {
    if (name == null) {
      return Optional.empty();
    }
    return instanceRepository
        .findByCategoryAndName(category, name)
        .map(row -> new InstanceOrigin(row.getOrigin(), row.getAgentId()));
  }

  public int updateHealth(
      String category, String name, boolean healthy, Instant at, String detail, int failures) {
    return instanceRepository.updateHealth(category, name, healthy, at, detail, failures);
  }

  public record ProbeOutcome(
      String category,
      String name,
      boolean wasHealthy,
      boolean healthy,
      int failures,
      InstanceHealth health) {}

  private record HealthDecision(boolean healthy, int failures) {}

  private HealthDecision resolveHealth(
      boolean wasHealthy, int failures, boolean probeUp, int threshold) {
    if (probeUp) {
      return new HealthDecision(true, 0);
    }
    int next = failures + 1;
    return new HealthDecision(wasHealthy && next < threshold, next);
  }

  public List<ProbeOutcome> probeOnce() {
    List<ProbeOutcome> outcomes = new ArrayList<>();
    int threshold = properties.getProbeFailureThreshold();
    for (InstanceEntity entity : instanceRepository.findAll()) {

      if (InstanceEntity.ORIGIN_AGENT.equals(entity.getOrigin())) {
        log.debug(
            "[instance-pool] skip control-plane probe on AGENT instance {}/{} (health is"
                + " heartbeat-owned, see AgentHealthSweeper)",
            entity.getCategory(),
            entity.getName());
        continue;
      }
      String category = entity.getCategory();
      SlotDriver driver = registry.tryGet(category).orElse(null);
      if (driver == null) {
        log.debug("[instance-pool] skip health probe, no driver for category: {}", category);
        continue;
      }
      InstanceHandle handle = InstanceCatalogAdapter.toHandle(entity);
      InstanceHealth health = probeSafely(driver, handle);

      boolean wasHealthy = entity.isHealthy();
      HealthDecision decision =
          resolveHealth(wasHealthy, entity.getProbeFailures(), health.up(), threshold);
      logProbe(category, entity.getName(), wasHealthy, decision, health);
      if (health.up() && !health.discoveredContexts().isEmpty()) {
        reconcileDiscoveredContexts(category, entity.getName(), health.discoveredContexts());
      }
      outcomes.add(
          new ProbeOutcome(
              category,
              entity.getName(),
              wasHealthy,
              decision.healthy(),
              decision.failures(),
              health));
    }
    return outcomes;
  }

  public PlacedInstance selectAndLock(
      String category,
      String requestedVersion,
      String groupUsername,
      SnapshotAffinity snapshotAffinity,
      PlacementIdentity identity) {
    String pinnedInstance = pinnedInstanceOf(snapshotAffinity);

    List<InstanceEntity> allInstances = instanceRepository.findByCategory(category);
    List<InstanceEntity> candidates = allInstances;
    candidates = narrowToSnapshotPinned(candidates, pinnedInstance, category);
    candidates = narrowToSnapshotAgent(candidates, snapshotAffinity, category);
    Set<String> groupBound = groupBoundOf(category, groupUsername, identity, allInstances);
    PlacementDecision decision =
        PlacementEngine.select(
            placementInputs.build(identity, category, requestedVersion, groupBound, candidates));
    if (decision.failed()) {
      throw rejectionOf(decision.rejection(), category, requestedVersion, pinnedInstance);
    }
    List<InstanceEntity> ranked = decision.rankedTargets();

    @SuppressWarnings("PMD.UseConcurrentHashMap")
    Map<String, Integer> rankOf = new HashMap<>();
    for (int i = 0; i < ranked.size(); i++) {
      rankOf.put(ranked.get(i).getName(), i);
    }

    List<InstanceEntity> lockOrder =
        ranked.stream().sorted(Comparator.comparing(InstanceEntity::getName)).toList();
    ChosenRank chosen = null;
    for (InstanceEntity candidate : lockOrder) {

      InstanceEntity locked =
          instanceRepository
              .findByCategoryAndNameForUpdate(category, candidate.getName())
              .orElseThrow(
                  () ->
                      new ServiceUnavailableException(
                          SlotErrorCode.NO_AVAILABLE_INSTANCE,
                          "instance "
                              + category
                              + "/"
                              + candidate.getName()
                              + " disappeared during placement (re-register and retry)"));

      if (!enablement.isEnabled(category)) {
        throw new BadRequestException(
            SlotErrorCode.CATEGORY_DISABLED,
            "category "
                + category
                + " is disabled (kailash.plugin."
                + category
                + ".enabled=false or disabled at runtime)");
      }
      if (!locked.isHealthy()) {

        requirePinnedHealthy(locked, pinnedInstance, category);
        continue;
      }
      if (requestedVersion != null
          && !VersionMatcher.matches(List.of(requestedVersion), locked.getVersion())) {
        continue;
      }

      long used = slotRepository.countByInstanceName(category, locked.getName());
      if (used >= locked.getCapacity()) {
        continue;
      }
      int rank = rankOf.get(locked.getName());
      if (chosen == null || rank < chosen.rank()) {
        chosen = new ChosenRank(rank, locked);
        if (rank == 0) {
          break;
        }
      }
    }
    if (chosen == null) {
      throw new ServiceUnavailableException(
          SlotErrorCode.NO_CAPACITY,
          "all capacity of category "
              + category
              + " is in use"
              + (pinnedInstance == null
                  ? ""
                  : " (snapshot-pinned instance " + pinnedInstance + " full)")
              + " (release a slot or register a new instance, or wait with whenFull=WAIT)");
    }
    boolean affinityHit =
        decision.affinityTarget() != null
            && decision.affinityTarget().equals(chosen.entity().getName());
    return new PlacedInstance(
        chosen.entity(),
        slotRepository.findResourceNames(category, chosen.entity().getName()),
        decision.providerFallback(),
        affinityHit);
  }

  private Set<String> groupBoundOf(
      String category,
      String groupUsername,
      PlacementIdentity identity,
      List<InstanceEntity> allInstances) {
    if (groupUsername == null) {
      return Set.of();
    }
    Set<String> pinned = groupStore.findInstanceNames(category, groupUsername);
    if (pinned.isEmpty() || identity.platform()) {
      return pinned;
    }
    Set<String> providerMembers = placementInputs.providerPoolMemberNames(allInstances);
    Set<String> narrowed = new LinkedHashSet<>();
    for (String name : pinned) {
      InstanceEntity instance = findByName(allInstances, name);
      if (instance == null
          || identity.tenantId().equals(instance.getTenantId())
          || providerMembers.contains(name)) {
        narrowed.add(name);
      }
    }
    return narrowed;
  }

  private static InstanceEntity findByName(List<InstanceEntity> instances, String name) {
    for (InstanceEntity instance : instances) {
      if (instance.getName().equals(name)) {
        return instance;
      }
    }
    return null;
  }

  private static RuntimeException rejectionOf(
      PlacementDecision.Rejection rejection,
      String category,
      String requestedVersion,
      String pinnedInstance) {
    return switch (rejection.reason()) {
      case NO_HEALTHY ->
          new ServiceUnavailableException(
              SlotErrorCode.NO_AVAILABLE_INSTANCE,
              "no healthy instance for category "
                  + category
                  + (requestedVersion == null ? "" : " version " + requestedVersion)
                  + " (see registered instances at GET /api/categories/"
                  + category
                  + "/instances)");
      case ALL_AT_CAPACITY ->
          new ServiceUnavailableException(
              SlotErrorCode.NO_CAPACITY,
              "all capacity of category "
                  + category
                  + " is in use"
                  + (pinnedInstance == null
                      ? ""
                      : " (snapshot-pinned instance " + pinnedInstance + " full)")
                  + " (release a slot or register a new instance, or wait with whenFull=WAIT)");
      case SITES_EXHAUSTED_FALLBACK_DISABLED, GROUP_BOUND_UNAVAILABLE, PROVIDER_QUOTA_EXHAUSTED ->
          new ConflictException(SlotErrorCode.SLOT_PLACEMENT_CONFLICT, rejection.message());
    };
  }

  private record ChosenRank(int rank, InstanceEntity entity) {}

  public record SnapshotAffinity(String sourceInstanceName, String agentId) {}

  private static String pinnedInstanceOf(SnapshotAffinity affinity) {
    return affinity == null ? null : affinity.sourceInstanceName();
  }

  private static List<InstanceEntity> narrowToSnapshotAgent(
      List<InstanceEntity> candidates, SnapshotAffinity affinity, String category) {
    if (affinity == null) {
      return candidates;
    }
    String agentId = affinity.agentId();
    List<InstanceEntity> narrowed =
        candidates.stream().filter(i -> Objects.equals(i.getAgentId(), agentId)).toList();
    if (narrowed.isEmpty()) {
      throw new ConflictException(
          SlotErrorCode.SNAPSHOT_AGENT_UNAVAILABLE,
          "snapshot was taken on "
              + (agentId == null ? "a control-plane (LOCAL) instance" : "agent " + agentId)
              + " but category "
              + category
              + " has no eligible instance of that ownership (snapshot-affinity placement"
              + " refuses other agents; register an instance owned by the snapshot's agent)");
    }
    return narrowed;
  }

  private List<InstanceEntity> narrowToSnapshotPinned(
      List<InstanceEntity> candidates, String pinnedInstance, String category) {
    if (pinnedInstance == null) {
      return candidates;
    }
    List<InstanceEntity> narrowed =
        candidates.stream().filter(i -> pinnedInstance.equals(i.getName())).toList();
    if (narrowed.isEmpty()) {
      throw new NotFoundException(
          SlotErrorCode.INSTANCE_NOT_FOUND,
          "snapshot was taken on instance "
              + pinnedInstance
              + " which is not registered for category "
              + category
              + " (template distribution refuses to place elsewhere; register the instance or"
              + " re-snapshot)");
    }
    requirePinnedHealthy(narrowed.get(0), pinnedInstance, category);
    return narrowed;
  }

  private void requirePinnedHealthy(
      InstanceEntity instance, String pinnedInstance, String category) {
    if (pinnedInstance != null && !instance.isHealthy()) {
      throw new BadRequestException(
          SlotErrorCode.INSTANCE_UNREACHABLE,
          "snapshot was taken on instance "
              + pinnedInstance
              + " which is currently unhealthy for category "
              + category
              + " (template distribution refuses to place elsewhere; wait for the instance to"
              + " recover or re-snapshot)");
    }
  }

  public Optional<InstanceEntity> lockInstance(String category, String name) {
    return instanceRepository.findByCategoryAndNameForUpdate(category, name);
  }

  public List<InstanceEntity> lockAllForCategory(String category) {
    return instanceRepository.findByCategoryForUpdate(category);
  }

  private void reconcileDiscoveredContexts(
      String category, String instanceName, Set<String> discovered) {

    if (slotRepository.existsByCategoryAndInstanceNameAndStatusIn(
        category, instanceName, EnumSet.of(SlotStatus.ALLOCATING, SlotStatus.PROVISIONING))) {
      log.debug(
          "[instance-pool] skip context reconciliation on {}/{}: in-flight acquire/provision"
              + " slot row detected (ALLOCATING/PROVISIONING), retry next probe cycle",
          category,
          instanceName);
      return;
    }
    Set<String> ledgered = Set.copyOf(slotRepository.findResourceNames(category, instanceName));
    Set<String> orphans = new HashSet<>(discovered);
    orphans.removeAll(ledgered);
    if (!orphans.isEmpty()) {
      log.warn(
          "[instance-pool] orphan browser contexts on {}/{} outside the slot ledger (manual"
              + " disposal needed): {}",
          category,
          instanceName,
          orphans);
    }
  }

  private void logProbe(
      String category,
      String name,
      boolean wasHealthy,
      HealthDecision decision,
      InstanceHealth health) {
    if (decision.healthy() != wasHealthy) {
      if (decision.healthy()) {
        log.info("[instance-pool] instance {}/{} is back UP ({})", category, name, health.detail());
      } else {
        log.warn(
            "[instance-pool] instance {}/{} went DOWN ({}; {} consecutive probe failures,"
                + " threshold {}) - excluded from placement, not deregistered",
            category,
            name,
            health.detail(),
            decision.failures(),
            properties.getProbeFailureThreshold());
      }
      return;
    }

    if (health.up() || !wasHealthy) {
      return;
    }
    log.info(
        "[instance-pool] instance {}/{} probe failed (strike {}/{} - still in placement): {}",
        category,
        name,
        decision.failures(),
        properties.getProbeFailureThreshold(),
        health.detail());
  }

  private static InstanceHealth probeSafely(SlotDriver driver, InstanceHandle handle) {
    try {
      return driver.probeInstanceHealth(handle);
    } catch (RuntimeException e) {
      return InstanceHealth.down(e.getMessage() == null ? e.toString() : e.getMessage());
    }
  }
}
