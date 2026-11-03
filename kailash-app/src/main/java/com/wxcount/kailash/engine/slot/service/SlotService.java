/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.engine.slot.service;

import com.wxcount.common.exception.BadRequestException;
import com.wxcount.common.exception.ConflictException;
import com.wxcount.common.exception.NotFoundException;
import com.wxcount.common.exception.ServiceUnavailableException;
import com.wxcount.common.misc.NanoIdGenerator;
import com.wxcount.kailash.cdprelay.seam.RelayLifecycle;
import com.wxcount.kailash.engine.agent.service.AgentOperationService;
import com.wxcount.kailash.engine.audit.service.AuditEventRecord;
import com.wxcount.kailash.engine.audit.service.AuditService;
import com.wxcount.kailash.engine.config.KailashMetaJson;
import com.wxcount.kailash.engine.config.SlotDriverRegistry;
import com.wxcount.kailash.engine.config.SpecModuleRegistry;
import com.wxcount.kailash.engine.placement.service.AffinityService;
import com.wxcount.kailash.engine.placement.service.PlacementIdentity;
import com.wxcount.kailash.engine.slot.SlotTimeoutProperties;
import com.wxcount.kailash.engine.slot.pool.InstanceService;
import com.wxcount.kailash.engine.slot.pool.InstanceService.InstanceOrigin;
import com.wxcount.kailash.engine.slot.pool.PlacedInstance;
import com.wxcount.kailash.engine.slot.repository.InstanceRepository;
import com.wxcount.kailash.engine.slot.repository.SlotEntity;
import com.wxcount.kailash.engine.slot.repository.SlotRepository;
import com.wxcount.kailash.engine.slot.repository.SnapshotEntity;
import com.wxcount.kailash.engine.slot.repository.SnapshotRepository;
import com.wxcount.kailash.sdk.audit.AuditEventType;
import com.wxcount.kailash.sdk.audit.TriggerSource;
import com.wxcount.kailash.sdk.auth.AuthContext;
import com.wxcount.kailash.sdk.driver.AcquireResult;
import com.wxcount.kailash.sdk.driver.SlotDriver;
import com.wxcount.kailash.sdk.dto.AcquireRequest;
import com.wxcount.kailash.sdk.dto.ProbeResult;
import com.wxcount.kailash.sdk.dto.ProvisionRequest;
import com.wxcount.kailash.sdk.dto.SeedPayload;
import com.wxcount.kailash.sdk.dto.SeedSpec;
import com.wxcount.kailash.sdk.dto.ShellRequest;
import com.wxcount.kailash.sdk.dto.Slot;
import com.wxcount.kailash.sdk.dto.SlotCredentials;
import com.wxcount.kailash.sdk.dto.SlotSpec;
import com.wxcount.kailash.sdk.dto.SlotStatus;
import com.wxcount.kailash.sdk.error.KailashErrorCode;
import com.wxcount.kailash.sdk.error.SlotErrorCode;
import com.wxcount.kailash.sdk.slot.VersionMatcher;
import com.wxcount.kailash.sdk.spi.SnapshotStore;
import com.wxcount.kailash.sdk.spi.SnapshotStoreException;
import java.time.Duration;
import java.time.Instant;
import java.util.Collection;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.stream.Collectors;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

@Service
@Slf4j

@SuppressWarnings({"PMD.CouplingBetweenObjects", "PMD.ExcessivePublicCount"})
public class SlotService {

  private static final String OP_ACQUIRE = "ACQUIRE";

  private static final String OP_PROVISION = "PROVISION";

  private static final String OP_DEPROVISION = "DEPROVISION";

  private static final String OP_SNAPSHOT = "SNAPSHOT";

  private static final String OP_RESTORE = "RESTORE";

  private final SlotDriverRegistry registry;
  private final SlotRepository slotRepository;
  private final SnapshotRepository snapshotRepository;
  private final SnapshotStore snapshotStore;
  private final CategoryEnablement enablement;
  private final SlotTimeoutProperties timeoutProperties;
  private final InstanceService instanceService;
  private final Environment environment;
  private final AuditService auditService;
  private final ObjectProvider<RelayLifecycle> relayLifecycleProvider;
  private final SlotRequestAssembler assembler;
  private final SnapshotQuotaGuard snapshotQuotaGuard;
  private final AgentOperationService agentOperationService;
  private final InstanceRepository instanceRepository;
  private final AffinityService affinityService;

  @SuppressWarnings("PMD.ExcessiveParameterList")
  public SlotService(
      SlotDriverRegistry registry,
      SpecModuleRegistry specModules,
      SlotRepository slotRepository,
      SnapshotRepository snapshotRepository,
      SnapshotStore snapshotStore,
      CategoryEnablement enablement,
      SlotTimeoutProperties timeoutProperties,
      InstanceService instanceService,
      InstanceRepository instanceRepository,
      Environment environment,
      AuditService auditService,
      AgentOperationService agentOperationService,
      ObjectProvider<RelayLifecycle> relayLifecycleProvider,
      SnapshotQuotaGuard snapshotQuotaGuard,
      AffinityService affinityService) {
    this.registry = registry;
    this.slotRepository = slotRepository;
    this.snapshotRepository = snapshotRepository;
    this.snapshotStore = snapshotStore;
    this.enablement = enablement;
    this.timeoutProperties = timeoutProperties;
    this.instanceService = instanceService;
    this.environment = environment;
    this.auditService = auditService;
    this.agentOperationService = agentOperationService;
    this.relayLifecycleProvider = relayLifecycleProvider;
    this.snapshotQuotaGuard = snapshotQuotaGuard;
    this.affinityService = affinityService;
    this.instanceRepository = instanceRepository;
    this.assembler = new SlotRequestAssembler(specModules, instanceRepository, instanceService);
  }

  private void checkEnabled(String category) {
    if (!enablement.isEnabled(category)) {
      throw new BadRequestException(
          SlotErrorCode.CATEGORY_DISABLED,
          "category "
              + category
              + " is disabled (kailash.plugin."
              + category
              + ".enabled=false or disabled at runtime)");
    }
  }

  public SlotEntity assembleAndPersistAllocating(
      AcquireRequest request,
      String owner,
      InstanceService.SnapshotAffinity snapshotAffinity,
      PlacementIdentity identity) {

    SlotSpec spec = request.spec();
    if (spec == null) {
      throw new BadRequestException(
          KailashErrorCode.INVALID_ARGUMENT, "acquire request must contain spec");
    }

    String category = spec.category();
    validateTimeout(spec);
    SlotDriver driver = registry.get(category);
    validateVersion(spec, category, driver);
    checkTotalCapacity(category);

    PlacedInstance placed = null;
    if (driver.requiresInstances()) {
      String groupUsername =
          spec.requestedCredentials() == null ? null : spec.requestedCredentials().username();
      placed =
          instanceService.selectAndLock(
              category, spec.version(), groupUsername, snapshotAffinity, identity);
    } else {
      checkEnabled(category);
    }

    SlotCredentials requested = spec.requestedCredentials();
    SlotCredentials instanceAdmin = placed == null ? null : placed.entity().getAdminCredentials();
    if (requested != null
        && requested.username() != null
        && instanceAdmin != null
        && requested.username().equals(instanceAdmin.username())) {
      throw new BadRequestException(
          KailashErrorCode.INVALID_ARGUMENT,
          "requestedCredentials.username is reserved (instance admin account)");
    }
    SlotEntity slot = assembleSlot(spec, placed, driver, owner, identity);
    slot.setStatus(SlotStatus.ALLOCATING);
    slot.setStateChangedAt(Instant.now());
    slotRepository.save(slot);
    if (placed != null && placed.providerFallback() && !identity.platform()) {

      auditService.record(
          AuditEventRecord.builder()
              .eventType(AuditEventType.TENANT_FALLBACK_PROVIDER)
              .outcome(AuditEventRecord.OUTCOME_SUCCESS)
              .slotId(slot.getSlotId())
              .category(slot.getCategory())
              .callerApp(slot.getCallerApp())
              .callerRun(slot.getCallerRun())
              .operator(operatorOf(TriggerSource.API))
              .triggerSource(TriggerSource.API)
              .resourceName(slot.getResourceName())
              .detailJson(fallbackDetailJson(identity.tenantId(), slot))
              .build());
    }
    return slot;
  }

  @SuppressWarnings("PMD.UseConcurrentHashMap")
  private String fallbackDetailJson(String tenantId, SlotEntity slot) {
    Map<String, Object> detail = new LinkedHashMap<>();
    detail.put("tenantId", tenantId);
    detail.put("slotId", slot.getSlotId());
    detail.put("category", slot.getCategory());
    return KailashMetaJson.mapper().writeValueAsString(detail);
  }

  public AcquireResult driverAcquire(SlotEntity slot, String snapshotRef) {
    InstanceOrigin origin = originOf(slot);
    if (origin != null && origin.isAgent()) {
      ObjectNode payload = agentPayload(slot);
      if (snapshotRef != null) {
        payload.put("snapshotRef", snapshotRef);
      }
      String resultJson = dispatchToAgent(OP_ACQUIRE, slot, origin, payload);
      AcquireResult out = agentJson(resultJson, AcquireResult.class);

      slot.setCredentials(out.credentials());
      slot.setResourceName(out.resourceName());
      slot.setChannelPrefix(out.channelPrefix());
      assembler.applyEndpoints(slot, out);
      return out;
    }
    SlotDriver driver = registry.get(slot.getCategory());

    SeedPayload payload = assembler.payloadOf(slot.getSpec());
    ShellRequest shellReq = assembler.shellRequestOf(slot);
    log.info(
        "[slot-service] driver acquire slotId={}, category={}, instance={}, identity=admin",
        slot.getSlotId(),
        slot.getCategory(),
        shellReq.instance() == null ? "-" : shellReq.instance().name());
    AcquireResult out =
        snapshotRef != null
            ? driver.acquireWithSnapshot(shellReq, payload, snapshotRef)
            : driver.acquire(shellReq);
    slot.setCredentials(out.credentials());
    slot.setResourceName(out.resourceName());

    slot.setChannelPrefix(out.channelPrefix());
    assembler.applyEndpoints(slot, out);

    if (snapshotRef == null && payload != null) {
      log.info(
          "[slot-service] driver provision slotId={}, category={}, resource={}, identity=slot",
          slot.getSlotId(),
          slot.getCategory(),
          slot.getResourceName());
      driver.provision(assembler.seedRequestOf(slot, out, shellReq.instance()), payload);
    }
    return out;
  }

  public SlotEntity finalizeAcquire(
      String slotId,
      AcquireResult out,
      boolean seeded,
      String snapshotId,
      long startMillis,
      PlacementIdentity identity) {
    SlotEntity slot = requireStatus(slotId, SlotStatus.ALLOCATING, "finalize");
    slot.setCredentials(out.credentials());
    slot.setResourceName(out.resourceName());

    slot.setChannelPrefix(out.channelPrefix());
    assembler.applyEndpoints(slot, out);
    slot.setStatus(seeded ? SlotStatus.PROVISIONED : SlotStatus.ALLOCATED);
    slot.setPrevStatus(null);
    slot.setStateChangedAt(Instant.now());
    slotRepository.save(slot);

    auditService.record(
        auditRecord(
                AuditEventType.ACQUIRE,
                AuditEventRecord.OUTCOME_SUCCESS,
                slot,
                TriggerSource.API,
                startMillis)
            .detailJson(acquireDetailJson(slot.getSpec(), slot, snapshotId))
            .build());

    if (!identity.platform() && identity.clientId() != null && slot.getInstanceName() != null) {
      affinityService.remember(
          identity.tenantId(),
          identity.clientId(),
          slot.getCategory(),
          slot.getInstanceName(),
          operatorOf(TriggerSource.API));
    }
    log.info(
        "[slot-service] acquire slotId={}, category={}, status={}, resource={}",
        slot.getSlotId(),
        slot.getCategory(),
        slot.getStatus(),
        slot.getResourceName());
    return slot;
  }

  public void abortAcquire(SlotEntity slot, RuntimeException cause, long startMillis) {

    auditService.record(
        auditRecord(
                AuditEventType.ACQUIRE,
                AuditEventRecord.OUTCOME_FAILURE,
                slot,
                TriggerSource.API,
                startMillis)
            .failureReason(cause.toString())
            .detailJson(acquireDetailJson(slot.getSpec(), slot, null))
            .build());
    slotRepository.deleteById(slot.getSlotId());
  }

  private void validateTimeout(SlotSpec spec) {
    Integer timeoutSeconds = spec.timeoutSeconds();
    if (timeoutSeconds != null
        && (timeoutSeconds < 1 || timeoutSeconds > timeoutProperties.getMaxTimeout().toSeconds())) {
      throw new BadRequestException(
          KailashErrorCode.INVALID_ARGUMENT,
          "timeoutSeconds must be in [1, "
              + timeoutProperties.getMaxTimeout().toSeconds()
              + "], got: "
              + timeoutSeconds);
    }
  }

  private void validateVersion(SlotSpec spec, String category, SlotDriver driver) {
    List<String> supported = driver.supportedVersions();
    if (supported.isEmpty()) {
      if (spec.version() != null) {
        throw new BadRequestException(
            KailashErrorCode.INVALID_ARGUMENT,
            "category " + category + " does not support version selection");
      }
    } else if (!VersionMatcher.matches(supported, spec.version())) {
      throw new BadRequestException(
          KailashErrorCode.INVALID_ARGUMENT,
          "category "
              + category
              + " supported versions: "
              + supported
              + ", received: "
              + spec.version());
    }
  }

  private void checkTotalCapacity(String category) {
    Integer maxTotal =
        environment.getProperty("kailash.slot." + category + ".max-total", Integer.class);
    if (maxTotal == null) {
      return;
    }
    instanceService.lockAllForCategory(category);
    long total = slotRepository.countByCategory(category);
    if (total >= maxTotal) {
      throw new ServiceUnavailableException(
          SlotErrorCode.NO_CAPACITY,
          "category "
              + category
              + " total slots "
              + total
              + " reached max-total limit "
              + maxTotal
              + " (kailash.slot."
              + category
              + ".max-total) (release a slot, or wait with whenFull=WAIT)");
    }
  }

  private SlotEntity assembleSlot(
      SlotSpec spec,
      PlacedInstance placed,
      SlotDriver driver,
      String owner,
      PlacementIdentity identity) {
    String slotId = NanoIdGenerator.next("slot-");
    SlotEntity slot = new SlotEntity();
    slot.setSlotId(slotId);
    slot.setCategory(spec.category());

    slot.setCallerApp(spec.callerApp());
    slot.setCallerRun(spec.callerRun());

    slot.setOwner(owner);

    slot.setTenantId(identity.tenantId());
    if (placed != null) {
      slot.setSite(placed.entity().getSite());
      slot.setProvider(placed.providerFallback());
    }
    slot.setCreatedAt(Instant.now());

    slot.setExpiresAt(slot.getCreatedAt().plus(Duration.ofSeconds(spec.timeoutSeconds())));
    slot.setResourceName(spec.resourceName(slotId));
    slot.setSpec(spec);
    if (placed != null) {
      slot.setInstanceName(placed.entity().getName());

      OptionalInt slotPos = driver.pickResourceSlot(placed.existingResourceNames());
      if (slotPos.isPresent()) {
        slot.setResourceName(String.valueOf(slotPos.getAsInt()));
      }
    }
    return slot;
  }

  public void claimProvisioning(SlotEntity slot, ProvisionRequest request) {
    String slotId = slot.getSlotId();
    checkEnabled(slot.getCategory());

    SeedSpec seed = request == null ? null : request.spec();
    if (seed != null && !seed.category().equals(slot.getCategory())) {
      throw new BadRequestException(
          KailashErrorCode.INVALID_ARGUMENT,
          "provision seed category ["
              + seed.category()
              + "] does not match slot category ["
              + slot.getCategory()
              + "]");
    }
    if (slotRepository.claimTransition(
            slotId, SlotStatus.ALLOCATED, SlotStatus.PROVISIONING, Instant.now())
        == 0) {
      requireClaimable(slotId, SlotStatus.ALLOCATED);
    }
  }

  public void driverProvision(SlotEntity slot, SeedSpec seed) {
    InstanceOrigin origin = originOf(slot);
    if (origin != null && origin.isAgent()) {
      if (seed == null) {
        return;
      }
      ObjectNode payload = agentPayloadWithSlotSecrets(slot);
      payload.set("seed", polymorphicTree(seed, SeedSpec.class));
      dispatchToAgent(OP_PROVISION, slot, origin, payload);
      return;
    }

    SeedPayload payload = assembler.payloadOf(slot, seed);
    if (payload == null) {
      return;
    }
    log.info(
        "[slot-service] driver provision slotId={}, category={}, resource={}, identity=slot",
        slot.getSlotId(),
        slot.getCategory(),
        slot.getResourceName());
    registry.get(slot.getCategory()).provision(assembler.seedRequestOf(slot), payload);
  }

  public void finalizeProvision(String slotId, SeedSpec seed, long startMillis) {
    SlotEntity slot = requireStatus(slotId, SlotStatus.PROVISIONING, "finalize");
    slot.setStatus(SlotStatus.PROVISIONED);
    slot.setPrevStatus(null);
    slot.setStateChangedAt(Instant.now());
    slotRepository.save(slot);
    auditService.record(
        auditRecord(
                AuditEventType.PROVISION,
                AuditEventRecord.OUTCOME_SUCCESS,
                slot,
                TriggerSource.API,
                startMillis)
            .detailJson(provisionDetailJson(seed, false))
            .build());
    log.info("[slot-service] provision slotId={}", slotId);
  }

  public void failProvision(
      SlotEntity slot, SeedSpec seed, RuntimeException cause, long startMillis) {
    String slotId = slot.getSlotId();
    slotRepository
        .findBySlotIdForUpdate(slotId)
        .ifPresentOrElse(
            row -> {
              markFailedAndSave(row);
              log.warn(
                  "[slot-failure] slot {} marked FAILED (independent provision failure)", slotId);
            },
            () ->
                log.info(
                    "[slot-failure] slot {} already deleted by concurrent return, skip FAILED"
                        + " marking",
                    slotId));

    auditService.record(
        auditRecord(
                AuditEventType.PROVISION,
                AuditEventRecord.OUTCOME_FAILURE,
                slot,
                TriggerSource.API,
                startMillis)
            .failureReason(cause.toString())
            .detailJson(provisionDetailJson(seed, true))
            .build());
  }

  public void claimRelease(SlotEntity slot) {
    checkEnabled(slot.getCategory());
    logIfFailedRelease(slot);
    if (slotRepository.claimRelease(
            slot.getSlotId(), SlotStatus.RELEASING, transitionalStates(), Instant.now())
        == 0) {
      requireClaimable(slot.getSlotId(), null);
    }
  }

  public void closeRelayBridge(String slotId, TriggerSource triggerSource) {
    RelayLifecycle relay = relayLifecycleProvider.getIfAvailable();
    if (relay != null) {
      relay.closeSlot(
          slotId, triggerSource == TriggerSource.SWEEPER ? "slot ttl expired" : "slot returned");
    }
  }

  public void driverDeprovision(SlotEntity slot) {
    InstanceOrigin origin = originOf(slot);
    if (origin != null && origin.isAgent()) {
      dispatchToAgent(OP_DEPROVISION, slot, origin, agentPayload(slot));
      return;
    }
    registry.get(slot.getCategory()).deprovision(assembler.shellRequestOf(slot));
  }

  public void revertRelease(
      String slotId, RuntimeException cause, TriggerSource triggerSource, long startMillis) {
    SlotEntity slot = lockSlotOrThrow(slotId);
    reinstatePrevStatus(slot);

    slot.setExpiresAt(Instant.now().plus(timeoutProperties.getScanInterval()));
    slotRepository.save(slot);

    log.error(
        "[slot-service] cleanup threw, slot {} resource {} may still exist",
        slot.getSlotId(),
        slot.getResourceName(),
        cause);
    auditService.record(
        auditRecord(
                AuditEventType.RELEASE,
                AuditEventRecord.OUTCOME_FAILURE,
                slot,
                triggerSource,
                startMillis)
            .failureReason(cause.toString())
            .detailJson(releaseDetailJson(slot, true))
            .build());
  }

  public void finalizeRelease(String slotId, TriggerSource triggerSource, long startMillis) {
    SlotEntity slot = requireStatus(slotId, SlotStatus.RELEASING, "finalize");
    deleteSlotRow(slot);
    recordReleaseSuccess(slot, triggerSource, startMillis, true);
    log.info("[slot-service] return slotId={}, forceDrop={}", slotId, true);
  }

  public void dropFalseRelease(SlotEntity slot, TriggerSource triggerSource, long startMillis) {
    String slotId = slot.getSlotId();
    checkEnabled(slot.getCategory());
    logIfFailedRelease(slot);
    requireStable(slotId, slot.getStatus());
    closeRelayBridge(slotId, triggerSource);
    deleteSlotRow(slot);
    recordReleaseSuccess(slot, triggerSource, startMillis, false);
    log.info("[slot-service] return slotId={}, forceDrop={}", slotId, false);
  }

  private void deleteSlotRow(SlotEntity slot) {
    if (slot.getInstanceName() != null) {
      instanceService.lockInstance(slot.getCategory(), slot.getInstanceName());
    }
    for (SnapshotEntity snap : snapshotRepository.findBySlotId(slot.getSlotId())) {
      if (snap.isAutoDeleteOnRelease()) {
        deleteSnapshot(snap);
      }
    }
    slotRepository.deleteById(slot.getSlotId());
  }

  public void deleteSnapshot(SnapshotEntity snap) {
    snapshotRepository.deleteById(snap.getSnapshotId());
    if (snap.getSnapshotRef() != null) {
      deleteSnapshotPayloadsAfterCommit(List.of(snap.getSnapshotRef()));
    }
  }

  private void deleteSnapshotPayloadsAfterCommit(List<String> refs) {
    if (refs.isEmpty()) {
      return;
    }
    if (!TransactionSynchronizationManager.isSynchronizationActive()) {

      log.warn("[snapshot-payload] no tx active, deleting payloads immediately: {}", refs);
      refs.forEach(this::deletePayloadQuietly);
      return;
    }
    TransactionSynchronizationManager.registerSynchronization(
        new TransactionSynchronization() {
          @Override
          public void afterCommit() {
            refs.forEach(SlotService.this::deletePayloadQuietly);
          }
        });
  }

  private void deletePayloadQuietly(String ref) {
    try {
      snapshotStore.delete(ref);
    } catch (SnapshotStoreException e) {

      log.error(
          "[snapshot-payload] delete failed (orphan file left, startup reconcile will clean): ref={}",
          ref,
          e);
    }
  }

  private void recordReleaseSuccess(
      SlotEntity slot, TriggerSource triggerSource, long startMillis, boolean forceDrop) {
    auditService.record(
        auditRecord(
                AuditEventType.RELEASE,
                AuditEventRecord.OUTCOME_SUCCESS,
                slot,
                triggerSource,
                startMillis)
            .slotLifetimeMs(Duration.between(slot.getCreatedAt(), Instant.now()).toMillis())
            .detailJson(releaseDetailJson(slot, forceDrop))
            .build());
  }

  private void logIfFailedRelease(SlotEntity slot) {
    if (slot.getStatus() == SlotStatus.FAILED) {
      log.warn(
          "[slot-service] returning FAILED slot {}, cleaning dirty resource", slot.getSlotId());
    }
  }

  private SlotEntity requireStatus(String slotId, SlotStatus expected, String phase) {
    SlotEntity slot = lockSlotOrThrow(slotId);
    if (slot.getStatus() != expected) {
      throw new IllegalStateException(
          "slot "
              + slotId
              + " expected "
              + expected
              + " at "
              + phase
              + ", actual: "
              + slot.getStatus());
    }
    return slot;
  }

  private void reinstatePrevStatus(SlotEntity slot) {
    slot.setStatus(slot.getPrevStatus());
    slot.setPrevStatus(null);
    slot.setStateChangedAt(Instant.now());
  }

  private void markFailedAndSave(SlotEntity row) {
    row.setStatus(SlotStatus.FAILED);
    row.setPrevStatus(null);
    row.setStateChangedAt(Instant.now());
    slotRepository.save(row);
  }

  public void requireStable(String slotId, SlotStatus current) {
    if (transitionalStates().contains(current)) {
      throw new ConflictException(
          SlotErrorCode.SLOT_TRANSITIONAL,
          "slot " + slotId + " is in transitional state " + current + ", retry later");
    }
  }

  private AuditEventRecord.Builder auditRecord(
      AuditEventType type,
      String outcome,
      SlotEntity slot,
      TriggerSource source,
      long startMillis) {
    return AuditEventRecord.builder()
        .eventType(type)
        .outcome(outcome)
        .slotId(slot.getSlotId())
        .category(slot.getCategory())
        .callerApp(slot.getCallerApp())
        .callerRun(slot.getCallerRun())
        .operator(operatorOf(source))
        .triggerSource(source)
        .durationMs(System.currentTimeMillis() - startMillis)
        .resourceName(slot.getResourceName());
  }

  private String operatorOf(TriggerSource triggerSource) {
    return triggerSource == TriggerSource.SWEEPER ? "system" : AuthContext.get().username();
  }

  public SnapshotEntity claimSnapshotting(SlotEntity slot, boolean autoDeleteOnRelease) {
    checkEnabled(slot.getCategory());
    snapshotQuotaGuard.checkQuotaOnCreate(slot.getOwner());
    claimStateNeutral(slot, SlotStatus.SNAPSHOTTING);
    SnapshotEntity snap = new SnapshotEntity();
    snap.setSnapshotId(NanoIdGenerator.next("snap-"));
    snap.setSlotId(slot.getSlotId());
    snap.setOwner(slot.getOwner());
    snap.setCategory(slot.getCategory());
    snap.setSnapshotRef(null);
    snap.setAutoDeleteOnRelease(
        autoDeleteOnRelease);

    snap.setSourceInstanceName(slot.getInstanceName());
    snap.setCreatedAt(Instant.now());
    snapshotRepository.save(snap);
    return snap;
  }

  public SnapshotOutcome driverSnapshot(SlotEntity slot) {
    InstanceOrigin origin = originOf(slot);
    if (origin != null && origin.isAgent()) {
      String resultJson = dispatchToAgent(OP_SNAPSHOT, slot, origin, agentPayload(slot));
      JsonNode result = KailashMetaJson.mapper().readTree(resultJson);
      JsonNode ref = result.get("snapshotRef");
      if (ref == null || !ref.isString()) {

        throw new IllegalStateException(
            "agent SNAPSHOT result missing string snapshotRef, slotId=" + slot.getSlotId());
      }

      JsonNode sizeBytes = result.get("sizeBytes");
      log.info(
          "[DEBUG-size] driverSnapshot resultJson={}, sizeBytes node={}", resultJson, sizeBytes);
      return new SnapshotOutcome(
          ref.asString(), sizeBytes != null && sizeBytes.isNumber() ? sizeBytes.longValue() : null);
    }
    return new SnapshotOutcome(
        registry.get(slot.getCategory()).snapshot(assembler.shellRequestOf(slot)), null);
  }

  public record SnapshotOutcome(String ref, Long sizeBytes) {}

  public SnapshotEntity finalizeSnapshot(
      String slotId, String snapId, String ref, Long agentSizeBytes, long startMillis) {
    SlotEntity slot = requireStatus(slotId, SlotStatus.SNAPSHOTTING, "finalize");
    reinstatePrevStatus(slot);
    slotRepository.save(slot);
    SnapshotEntity snap =
        snapshotRepository
            .findById(snapId)
            .orElseThrow(
                () ->
                    new IllegalStateException(
                        "PENDING snapshot row missing at finalize (manually deleted from DB?): "
                            + snapId));
    snap.setSnapshotRef(ref);

    snap.setAgentId(agentIdOf(slot));
    if (agentSizeBytes != null) {

      snap.setSizeBytes(agentSizeBytes);
    } else {
      try {
        snap.setSizeBytes(snapshotStore.size(ref));
      } catch (SnapshotStoreException e) {

        log.warn(
            "[slot-service] snapshot size unavailable (driver not store-backed or payload missing),"
                + " sizeBytes=null, slotId={}, ref={}",
            slotId,
            ref,
            e);
      }
    }
    snapshotRepository.save(snap);
    auditService.record(
        auditRecord(
                AuditEventType.SNAPSHOT_CREATE,
                AuditEventRecord.OUTCOME_SUCCESS,
                slot,
                TriggerSource.API,
                startMillis)
            .snapshotId(snapId)
            .detailJson(snapshotRefJson(ref))
            .build());
    log.info("[slot-service] snapshot slotId={}, snapId={}", slotId, snapId);
    return snap;
  }

  public void abortSnapshot(
      String slotId, String snapId, RuntimeException cause, long startMillis) {
    SlotEntity slot = lockSlotOrThrow(slotId);
    reinstatePrevStatus(slot);
    slotRepository.save(slot);
    snapshotRepository.deleteById(snapId);

    log.warn("[slot-service] snapshot failed, slotId={}", slotId, cause);
    auditService.record(
        auditRecord(
                AuditEventType.SNAPSHOT_CREATE,
                AuditEventRecord.OUTCOME_FAILURE,
                slot,
                TriggerSource.API,
                startMillis)
            .failureReason(cause.toString())
            .build());
  }

  public void claimRestoring(SlotEntity slot) {
    checkEnabled(slot.getCategory());
    claimStateNeutral(slot, SlotStatus.RESTORING);
  }

  public void driverRestore(SlotEntity slot, String ref) {
    InstanceOrigin origin = originOf(slot);
    if (origin != null && origin.isAgent()) {
      ObjectNode payload = agentPayloadWithSlotSecrets(slot);
      payload.put("snapshotRef", ref);
      dispatchToAgent(OP_RESTORE, slot, origin, payload);
      return;
    }
    SlotDriver driver = registry.get(slot.getCategory());

    driver.restoreSameNamespace(assembler.shellRequestOf(slot), ref);
    driver.restoreSameNamespace(assembler.seedRequestOf(slot), ref);
  }

  private InstanceOrigin originOf(SlotEntity slot) {
    return instanceService.findOrigin(slot.getCategory(), slot.getInstanceName()).orElse(null);
  }

  public String agentIdOf(SlotEntity slot) {
    InstanceOrigin origin = originOf(slot);
    return origin != null && origin.isAgent() ? origin.agentId() : null;
  }

  private ObjectNode agentPayload(SlotEntity slot) {
    ObjectMapper mapper = KailashMetaJson.mapper();
    ObjectNode payload = mapper.createObjectNode();
    payload.put("category", slot.getCategory());
    if (slot.getSpec() != null) {
      payload.set("spec", polymorphicTree(slot.getSpec(), SlotSpec.class));
    }
    payload.put("resourceName", slot.getResourceName());
    if (slot.getCredentials() != null) {
      payload.put("slotUsername", slot.getCredentials().username());
    }
    return payload;
  }

  private ObjectNode agentPayloadWithSlotSecrets(SlotEntity slot) {
    ObjectNode payload = agentPayload(slot);
    SlotCredentials credentials = slot.getCredentials();
    if (credentials != null) {
      if (credentials.password() != null) {
        payload.put("slotPassword", credentials.password());
      } else if (credentials.token() != null) {
        payload.put("slotToken", credentials.token());
      }
    }
    return payload;
  }

  private String dispatchToAgent(
      String op, SlotEntity slot, InstanceOrigin origin, ObjectNode payload) {
    if (origin.agentId() == null || origin.agentId().isBlank()) {
      throw new IllegalStateException(
          "AGENT instance "
              + slot.getCategory()
              + "/"
              + slot.getInstanceName()
              + " has no agentId (row corruption or manual edit); cannot dispatch "
              + op
              + " for slot "
              + slot.getSlotId());
    }
    String payloadJson = KailashMetaJson.mapper().writeValueAsString(payload);
    log.info(
        "[slot-service] dispatch to agent op={}, slotId={}, category={}, instance={}, agentId={}",
        op,
        slot.getSlotId(),
        slot.getCategory(),
        slot.getInstanceName(),
        origin.agentId());
    return agentOperationService.executeAndAwait(
        op, slot.getSlotId(), origin.agentId(), slot.getInstanceName(), payloadJson);
  }

  private <T> T agentJson(String resultJson, Class<T> type) {
    return KailashMetaJson.mapper().readValue(resultJson, type);
  }

  private <T> JsonNode polymorphicTree(T value, Class<T> declaredType) {
    ObjectMapper mapper = KailashMetaJson.mapper();
    return mapper.readTree(mapper.writerFor(declaredType).writeValueAsString(value));
  }

  public void finalizeRestore(String slotId, String snapshotId, long startMillis) {
    SlotEntity slot = requireStatus(slotId, SlotStatus.RESTORING, "finalize");
    SnapshotEntity snap =
        snapshotRepository
            .findById(snapshotId)
            .orElseThrow(
                () ->
                    new IllegalStateException(
                        "snapshot row vanished during restore (manually deleted from DB?): "
                            + snapshotId));
    reinstatePrevStatus(slot);
    slotRepository.save(slot);
    auditService.record(
        auditRecord(
                AuditEventType.SNAPSHOT_RESTORE,
                AuditEventRecord.OUTCOME_SUCCESS,
                slot,
                TriggerSource.API,
                startMillis)
            .snapshotId(snapshotId)
            .detailJson(snapshotRefJson(snap.getSnapshotRef()))
            .build());
    log.info("[slot-service] restore snapshotId={}, slotId={}", snapshotId, slotId);
  }

  public void revertRestore(
      String slotId, String snapshotId, RuntimeException cause, long startMillis) {
    SlotEntity slot = lockSlotOrThrow(slotId);
    reinstatePrevStatus(slot);
    slotRepository.save(slot);

    log.warn("[slot-service] restore failed, snapshotId={}", snapshotId, cause);
    auditService.record(
        auditRecord(
                AuditEventType.SNAPSHOT_RESTORE,
                AuditEventRecord.OUTCOME_FAILURE,
                slot,
                TriggerSource.API,
                startMillis)
            .failureReason(cause.toString())
            .snapshotId(snapshotId)
            .build());
  }

  private void claimStateNeutral(SlotEntity slot, SlotStatus next) {
    String slotId = slot.getSlotId();
    SlotStatus current = slot.getStatus();
    requireStable(slotId, current);
    if (slotRepository.claimTransition(slotId, current, next, Instant.now()) == 0) {
      requireClaimable(slotId, current);
    }
  }

  public ProbeResult.HealthProbe probeHealth(SlotEntity slot) {
    checkEnabled(slot.getCategory());
    return registry.get(slot.getCategory()).probeHealth(toSlot(slot));
  }

  public ProbeResult.LogsProbe probeLogs(SlotEntity slot, int page, int size, String query) {
    checkEnabled(slot.getCategory());
    return registry
        .get(slot.getCategory())
        .probeLogs(assembler.shellRequestOf(slot), page, size, query);
  }

  public ProbeResult.StatsProbe probeStats(SlotEntity slot) {
    checkEnabled(slot.getCategory());
    return registry.get(slot.getCategory()).probeStats(toSlot(slot));
  }

  public Optional<SlotEntity> findSlot(String slotId) {
    return slotRepository.findById(slotId);
  }

  public Set<String> findAliveSlotIds(Collection<String> slotIds) {
    if (slotIds.isEmpty()) {
      return Set.of();
    }
    return slotRepository.findBySlotIdIn(slotIds).stream()
        .filter(row -> !row.getStatus().isTransitional())
        .map(SlotEntity::getSlotId)
        .collect(Collectors.toSet());
  }

  public SlotEntity findSlotOrThrow(String slotId) {
    return slotRepository
        .findById(slotId)
        .orElseThrow(() -> new NotFoundException(SlotErrorCode.SLOT_NOT_FOUND));
  }

  public SnapshotEntity findSnapshotOrThrow(String snapshotId) {
    return snapshotRepository
        .findById(snapshotId)
        .orElseThrow(() -> new NotFoundException(SlotErrorCode.SNAPSHOT_NOT_FOUND));
  }

  public List<String> findCompletedSnapshotRefsByAgent(String agentId) {
    return snapshotRepository.findRefsByAgentId(agentId);
  }

  public SlotEntity lockSlotOrThrow(String slotId) {
    return slotRepository
        .findBySlotIdForUpdate(slotId)
        .orElseThrow(() -> new NotFoundException(SlotErrorCode.SLOT_NOT_FOUND));
  }

  public static Set<SlotStatus> transitionalStates() {
    Set<SlotStatus> states = EnumSet.noneOf(SlotStatus.class);
    for (SlotStatus status : SlotStatus.values()) {
      if (status.isTransitional()) {
        states.add(status);
      }
    }
    return states;
  }

  public void requireClaimable(String slotId, SlotStatus expected) {
    SlotEntity slot =
        slotRepository
            .findById(slotId)
            .orElseThrow(
                () ->
                    new NotFoundException(
                        SlotErrorCode.SLOT_NOT_FOUND, "slot not found: " + slotId));
    requireStable(slotId, slot.getStatus());
    throw new ConflictException(
        SlotErrorCode.SLOT_STATE_CONFLICT,
        "slot not in " + expected + ", current status=" + slot.getStatus());
  }

  public List<SlotEntity> listExpiredSlots() {
    return slotRepository.findByExpiresAtLessThanOrderByExpiresAtAsc(Instant.now());
  }

  public List<SlotEntity> listStuckTransitional(Duration threshold) {
    return slotRepository.findStuckTransitional(
        transitionalStates(), Instant.now().minus(threshold));
  }

  public boolean claimStuckSlot(String slotId, SlotStatus status) {
    Duration threshold = timeoutProperties.getTransitionReconcile();
    return slotRepository.claimStuck(slotId, status, Instant.now().minus(threshold), Instant.now())
        == 1;
  }

  public void reconcileAllocating(String slotId) {
    SlotEntity slot = requireStatus(slotId, SlotStatus.ALLOCATING, "reconcile");
    deleteSlotRow(slot);
  }

  public void reconcileProvisioning(String slotId) {
    SlotEntity slot = requireStatus(slotId, SlotStatus.PROVISIONING, "reconcile");
    markFailedAndSave(slot);
  }

  public int reconcileSnapshotting(String slotId) {
    SlotEntity slot = requireStatus(slotId, SlotStatus.SNAPSHOTTING, "reconcile");
    int deletedPending = 0;
    for (SnapshotEntity snap : snapshotRepository.findBySlotId(slotId)) {
      if (snap.getSnapshotRef() == null) {
        snapshotRepository.deleteById(snap.getSnapshotId());
        deletedPending++;
      }
    }
    reinstatePrevStatus(slot);
    slotRepository.save(slot);
    return deletedPending;
  }

  public void reconcileRestoring(String slotId) {
    SlotEntity slot = requireStatus(slotId, SlotStatus.RESTORING, "reconcile");
    reinstatePrevStatus(slot);
    slotRepository.save(slot);
  }

  @SuppressWarnings("PMD.UseConcurrentHashMap")
  private String acquireDetailJson(SlotSpec spec, SlotEntity slot, String snapshotId) {
    ObjectMapper mapper = KailashMetaJson.mapper();
    Map<String, Object> detail = new LinkedHashMap<>();

    detail.put("spec", mapper.readTree(mapper.writerFor(SlotSpec.class).writeValueAsString(spec)));
    detail.put(
        "timeoutSeconds", Duration.between(slot.getCreatedAt(), slot.getExpiresAt()).toSeconds());
    detail.put("expiresAt", slot.getExpiresAt().toString());
    if (snapshotId != null) {
      detail.put(
          "snapshotId", snapshotId);
    }
    return mapper.writeValueAsString(detail);
  }

  @SuppressWarnings("PMD.UseConcurrentHashMap")
  private String provisionDetailJson(SeedSpec seed, boolean markedFailed) {
    Map<String, Object> detail = new LinkedHashMap<>();
    detail.put("seedCategory", seed == null ? null : seed.category());
    detail.put("empty", seed == null || seed.isEmpty());
    if (markedFailed) {
      detail.put("resultingStatus", SlotStatus.FAILED.name());
    }
    return KailashMetaJson.mapper().writeValueAsString(detail);
  }

  @SuppressWarnings("PMD.UseConcurrentHashMap")
  private String releaseDetailJson(SlotEntity slot, boolean forceDrop) {
    Map<String, Object> detail = new LinkedHashMap<>();
    detail.put("forceDrop", forceDrop);
    detail.put("expiresAt", slot.getExpiresAt() == null ? null : slot.getExpiresAt().toString());
    return KailashMetaJson.mapper().writeValueAsString(detail);
  }

  @SuppressWarnings("PMD.UseConcurrentHashMap")
  private String snapshotRefJson(String snapshotRef) {
    Map<String, Object> detail = new LinkedHashMap<>();
    detail.put("snapshotRef", snapshotRef);
    return KailashMetaJson.mapper().writeValueAsString(detail);
  }

  public Slot toSlot(SlotEntity entity) {
    return assembler.toSlot(entity);
  }
}
