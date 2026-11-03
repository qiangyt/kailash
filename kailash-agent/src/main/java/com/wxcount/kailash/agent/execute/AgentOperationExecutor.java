/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.agent.execute;

import com.wxcount.common.exception.BadRequestException;
import com.wxcount.kailash.agent.config.AgentDriverRegistry;
import com.wxcount.kailash.agent.config.AgentSpecModules;
import com.wxcount.kailash.agent.config.LocalAgentInstanceCatalog;
import com.wxcount.kailash.cdprelay.remote.RemoteErrors;
import com.wxcount.kailash.cdprelay.remote.dto.AgentOperationView;
import com.wxcount.kailash.cdprelay.remote.dto.AgentResultRequest;
import com.wxcount.kailash.sdk.driver.AcquireResult;
import com.wxcount.kailash.sdk.driver.SlotDriver;
import com.wxcount.kailash.sdk.dto.InstanceHandle;
import com.wxcount.kailash.sdk.dto.SeedPayload;
import com.wxcount.kailash.sdk.dto.SeedRequest;
import com.wxcount.kailash.sdk.dto.SeedSpec;
import com.wxcount.kailash.sdk.dto.ShellRequest;
import com.wxcount.kailash.sdk.dto.ShellSpec;
import com.wxcount.kailash.sdk.dto.SlotCredentials;
import com.wxcount.kailash.sdk.dto.SlotSpec;
import com.wxcount.kailash.sdk.error.KailashErrorCode;
import com.wxcount.kailash.sdk.spi.SnapshotStore;
import com.wxcount.kailash.sdk.spi.SpecModule;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicBoolean;
import lombok.extern.slf4j.Slf4j;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@SuppressWarnings("PMD.CouplingBetweenObjects")
@Slf4j
public class AgentOperationExecutor {

  private static final String OP_ACQUIRE = "ACQUIRE";
  private static final String OP_PROVISION = "PROVISION";
  private static final String OP_DEPROVISION = "DEPROVISION";
  private static final String OP_SNAPSHOT = "SNAPSHOT";
  private static final String OP_RESTORE = "RESTORE";

  private static final String STATUS_SUCCEEDED = "SUCCEEDED";
  private static final String STATUS_FAILED = "FAILED";

  static final Duration POLL_FAILURE_BACKOFF = Duration.ofSeconds(5);

  @FunctionalInterface
  public interface Sleeper {
    void sleep(Duration duration) throws InterruptedException;
  }

  private final AgentDataplaneClient client;
  private final LocalAgentInstanceCatalog catalog;
  private final AgentDriverRegistry registry;
  private final AgentSpecModules specModules;
  private final SnapshotStore snapshotStore;
  private final ObjectMapper mapper;
  private final int waitSeconds;
  private final Sleeper sleeper;

  private final AtomicBoolean busy = new AtomicBoolean(false);

  public AgentOperationExecutor(
      AgentDataplaneClient client,
      LocalAgentInstanceCatalog catalog,
      AgentDriverRegistry registry,
      AgentSpecModules specModules,
      SnapshotStore snapshotStore,
      ObjectMapper mapper,
      int waitSeconds,
      Sleeper sleeper) {
    this.client = client;
    this.catalog = catalog;
    this.registry = registry;
    this.specModules = specModules;
    this.snapshotStore = snapshotStore;
    this.mapper = mapper;
    this.waitSeconds = waitSeconds;
    this.sleeper = sleeper;
  }

  public void runOnce() {
    AgentOperationView operation;
    try {
      operation = client.poll(waitSeconds).operation();
    } catch (Exception e) {
      log.warn("[kailash-agent] operations poll failed, keep loop alive and retry next cycle", e);
      try {
        sleeper.sleep(POLL_FAILURE_BACKOFF);
      } catch (InterruptedException ie) {
        Thread.currentThread().interrupt();
      }
      return;
    }
    if (operation == null) {
      return;
    }
    busy.set(true);
    try {
      executeAndReport(operation);
    } finally {
      busy.set(false);
    }
  }

  public boolean busy() {
    return busy.get();
  }

  private void executeAndReport(AgentOperationView operation) {
    log.info(
        "[kailash-agent] execute operation id={}, op={}, slotId={}, instance={}",
        operation.id(),
        operation.op(),
        operation.slotId(),
        operation.instanceName());
    try {
      String result = execute(operation);
      client.result(operation.id(), new AgentResultRequest(STATUS_SUCCEEDED, result));
      log.info("[kailash-agent] operation {} succeeded", operation.id());
    } catch (Exception e) {
      RemoteErrors.ErrorPayload error = RemoteErrors.fromException(e);
      log.warn(
          "[kailash-agent] operation {} failed, httpStatus={}, messageKey={}, message={}",
          operation.id(),
          error.httpStatus(),
          error.messageKey(),
          error.message(),
          e);
      client.result(
          operation.id(), new AgentResultRequest(STATUS_FAILED, mapper.writeValueAsString(error)));
    }
  }

  private String execute(AgentOperationView operation) {
    JsonNode payload = mapper.readTree(operation.payload());
    String category = textOrThrow(payload, "category", operation);
    SlotDriver driver =
        registry
            .tryGet(category)
            .orElseThrow(
                () ->
                    new BadRequestException(
                        KailashErrorCode.INVALID_ARGUMENT,
                        "agent has no driver for category ["
                            + category
                            + "] (operation "
                            + operation.id()
                            + ", slot "
                            + operation.slotId()
                            + ") - this agent build does not include that plugin"));
    InstanceHandle instance = catalog.require(category, operation.instanceName());
    return switch (operation.op()) {
      case OP_ACQUIRE -> acquire(driver, operation, payload, category, instance);
      case OP_PROVISION -> provision(driver, operation, payload, category, instance);
      case OP_DEPROVISION -> deprovision(driver, operation, payload, category, instance);
      case OP_SNAPSHOT -> snapshot(driver, operation, payload, category, instance);
      case OP_RESTORE -> restore(driver, operation, payload, category, instance);
      default ->
          throw new BadRequestException(
              KailashErrorCode.INVALID_ARGUMENT,
              "unknown operation ["
                  + operation.op()
                  + "] for slot "
                  + operation.slotId()
                  + " (control plane and agent version mismatch?)");
    };
  }

  private String acquire(
      SlotDriver driver,
      AgentOperationView operation,
      JsonNode payload,
      String category,
      InstanceHandle instance) {
    JsonNode specNode = payload.get("spec");
    if (specNode == null) {
      throw new BadRequestException(
          KailashErrorCode.INVALID_ARGUMENT,
          "ACQUIRE payload is missing spec, slotId=" + operation.slotId());
    }
    SlotSpec spec = mapper.treeToValue(specNode, SlotSpec.class);
    String snapshotRef = textOrNull(payload.get("snapshotRef"));
    SpecModule specModule = specModuleOf(category);
    SeedPayload content = specModule.toSeedPayload(spec);
    ShellRequest request =
        new ShellRequest(
            operation.slotId(),
            textOrThrow(payload, "resourceName", operation),
            textOrNull(payload.get("slotUsername")),
            specModule.toShellSpec(spec),
            instance);
    log.info(
        "[kailash-agent] driver acquire slotId={}, category={}, instance={}, snapshotRef={},"
            + " identity=admin",
        operation.slotId(),
        category,
        instance.name(),
        snapshotRef == null ? "-" : snapshotRef);
    AcquireResult out =
        snapshotRef != null
            ? driver.acquireWithSnapshot(request, content, snapshotRef)
            : driver.acquire(request);

    if (snapshotRef == null && content != null) {
      log.info(
          "[kailash-agent] driver provision slotId={}, category={}, resource={}, identity=slot",
          operation.slotId(),
          category,
          out.resourceName());
      driver.provision(inlineSeedRequest(operation, out, instance), content);
    }
    return mapper.writeValueAsString(out);
  }

  private String provision(
      SlotDriver driver,
      AgentOperationView operation,
      JsonNode payload,
      String category,
      InstanceHandle instance) {
    SlotSpec persistedSpec = persistedSpecOf(payload);
    SeedSpec requestSeed =
        payload.get("seed") == null
            ? null
            : mapper.treeToValue(payload.get("seed"), SeedSpec.class);
    SeedPayload content = specModuleOf(category).toSeedPayload(persistedSpec, requestSeed);
    if (content == null) {
      log.info(
          "[kailash-agent] provision no-op slotId={} (empty content), identity=slot",
          operation.slotId());
      return null;
    }
    SeedRequest request =
        new SeedRequest(
            operation.slotId(),
            textOrThrow(payload, "resourceName", operation),
            slotCredentialsOf(operation, payload),
            instance.endpoint(),
            instance);
    log.info(
        "[kailash-agent] driver provision slotId={}, category={}, resource={}, identity=slot",
        operation.slotId(),
        category,
        request.resourceName());
    driver.provision(request, content);
    return null;
  }

  private String deprovision(
      SlotDriver driver,
      AgentOperationView operation,
      JsonNode payload,
      String category,
      InstanceHandle instance) {
    driver.deprovision(shellRequest(operation, payload, category, instance));
    return null;
  }

  private String snapshot(
      SlotDriver driver,
      AgentOperationView operation,
      JsonNode payload,
      String category,
      InstanceHandle instance) {
    String ref = driver.snapshot(shellRequest(operation, payload, category, instance));
    tools.jackson.databind.node.ObjectNode result = mapper.createObjectNode();
    result.put("snapshotRef", ref);
    try {
      result.put("sizeBytes", snapshotStore.size(ref));
    } catch (com.wxcount.kailash.sdk.spi.SnapshotStoreException e) {
      log.info(
          "[kailash-agent] snapshot size unavailable on local store, snapshotRef={},"
              + " sizeBytes omitted (control plane records NULL)",
          ref,
          e);
    }
    return mapper.writeValueAsString(result);
  }

  private String restore(
      SlotDriver driver,
      AgentOperationView operation,
      JsonNode payload,
      String category,
      InstanceHandle instance) {
    String snapshotRef = textOrThrow(payload, "snapshotRef", operation);
    SlotCredentials slotCredentials = slotCredentialsOf(operation, payload);
    ShellRequest shellRequest = shellRequest(operation, payload, category, instance);
    SeedRequest seedRequest =
        new SeedRequest(
            operation.slotId(),
            shellRequest.resourceName(),
            slotCredentials,
            instance.endpoint(),
            instance);
    log.info(
        "[kailash-agent] driver restore slotId={}, category={}, ref={}, identity=admin+slot",
        operation.slotId(),
        category,
        snapshotRef);
    driver.restoreSameNamespace(shellRequest, snapshotRef);
    driver.restoreSameNamespace(seedRequest, snapshotRef);
    return null;
  }

  private ShellRequest shellRequest(
      AgentOperationView operation, JsonNode payload, String category, InstanceHandle instance) {
    JsonNode specNode = payload.get("spec");
    SlotSpec spec = specNode == null ? null : mapper.treeToValue(specNode, SlotSpec.class);
    ShellSpec shellSpec =
        spec == null
            ? new ShellSpec(null, null, null, null, null, null)
            : specModuleOf(category).toShellSpec(spec);
    return new ShellRequest(
        operation.slotId(),
        textOrThrow(payload, "resourceName", operation),
        textOrNull(payload.get("slotUsername")),
        shellSpec,
        instance);
  }

  private static SeedRequest inlineSeedRequest(
      AgentOperationView operation, AcquireResult out, InstanceHandle instance) {
    String endpoint = out.endpoint() != null ? out.endpoint() : instance.endpoint();
    return new SeedRequest(
        operation.slotId(), out.resourceName(), out.credentials(), endpoint, instance);
  }

  private SpecModule specModuleOf(String category) {
    return specModules
        .byCategory(category)
        .orElseThrow(
            () ->
                new IllegalStateException(
                    "no SpecModule registered for category: "
                        + category
                        + " (plugin sdk jar missing from agent classpath?)"));
  }

  private SlotSpec persistedSpecOf(JsonNode payload) {
    JsonNode specNode = payload.get("spec");
    return specNode == null ? null : mapper.treeToValue(specNode, SlotSpec.class);
  }

  private static SlotCredentials slotCredentialsOf(AgentOperationView operation, JsonNode payload) {
    String username = textOrNull(payload.get("slotUsername"));
    String password = textOrNull(payload.get("slotPassword"));
    String token = textOrNull(payload.get("slotToken"));
    if (password != null) {
      return new SlotCredentials(username, password, null);
    }
    if (token != null) {
      return new SlotCredentials(null, null, token);
    }
    throw new BadRequestException(
        KailashErrorCode.INVALID_ARGUMENT,
        "operation "
            + operation.op()
            + " for slot "
            + operation.slotId()
            + " cannot be executed: the instruction payload carries no slot credentials"
            + " (slotPassword/slotToken missing) - the control plane must include them for"
            + " seed-side operations (older control plane version?)");
  }

  private static String textOrThrow(JsonNode payload, String field, AgentOperationView operation) {
    JsonNode node = payload.get(field);
    if (node == null || !node.isString() || node.asString().isBlank()) {
      throw new BadRequestException(
          KailashErrorCode.INVALID_ARGUMENT,
          "operation payload for slot "
              + operation.slotId()
              + " is missing required string field ["
              + field
              + "]");
    }
    return node.asString();
  }

  private static String textOrNull(JsonNode node) {
    return node == null || !node.isString() ? null : node.asString();
  }
}
