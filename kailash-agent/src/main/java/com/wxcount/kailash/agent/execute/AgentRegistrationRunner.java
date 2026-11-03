/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.agent.execute;

import com.wxcount.common.error.SystemErrorCode;
import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.kailash.agent.config.AgentDriverRegistry;
import com.wxcount.kailash.agent.config.AgentInstanceProperties;
import com.wxcount.kailash.agent.config.AgentSnapshotReconciler;
import com.wxcount.kailash.agent.config.LocalAgentInstanceCatalog;
import com.wxcount.kailash.cdprelay.remote.dto.AgentHeartbeatRequest;
import com.wxcount.kailash.cdprelay.remote.dto.AgentHeartbeatRequest.AgentInstanceHealth;
import com.wxcount.kailash.cdprelay.remote.dto.AgentRegisterRequest;
import com.wxcount.kailash.cdprelay.remote.dto.AgentRegisterRequest.AgentInstanceSpec;
import com.wxcount.kailash.cdprelay.remote.dto.AgentRegisterResponse;
import com.wxcount.kailash.cdprelay.remote.dto.AgentSnapshotsResponse;
import com.wxcount.kailash.sdk.driver.SlotDriver;
import com.wxcount.kailash.sdk.dto.InstanceHandle;
import com.wxcount.kailash.sdk.dto.InstanceHealth;
import com.wxcount.kailash.sdk.dto.SlotSpec;
import com.wxcount.kailash.sdk.util.SdkVersions;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

@Slf4j
@Component

@SuppressWarnings("PMD.CouplingBetweenObjects")
public class AgentRegistrationRunner implements ApplicationRunner, DisposableBean {

  private final AgentDataplaneClient client;

  private final AgentInstanceProperties properties;
  private final LocalAgentInstanceCatalog catalog;
  private final AgentDriverRegistry registry;
  private final AgentOperationExecutor executor;
  private final AgentSnapshotReconciler snapshotReconciler;

  @SuppressWarnings("PMD.AvoidUsingVolatile")
  private volatile boolean stopped;

  private ScheduledExecutorService scheduler;
  private Thread executorThread;

  public AgentRegistrationRunner(
      AgentDataplaneClient client,
      AgentInstanceProperties properties,
      LocalAgentInstanceCatalog catalog,
      AgentDriverRegistry registry,
      AgentOperationExecutor executor) {
    this.client = client;
    this.properties = properties;
    this.catalog = catalog;
    this.registry = registry;
    this.executor = executor;
    this.snapshotReconciler = new AgentSnapshotReconciler(properties.getSnapshot().getDir());
  }

  @Override
  public void run(ApplicationArguments args) throws Exception {
    AgentRegisterResponse response = client.register(registerRequest());
    verifySdkVersion(response);
    Duration heartbeatInterval = heartbeatInterval(response);
    log.info(
        "[kailash-agent] registered: agentId={}, heartbeatInterval={}, sdkVersion={},"
            + " declaredInstances={}, builtinDrivers={}",
        response.agentId(),
        heartbeatInterval,
        response.sdkVersion(),
        catalog.size(),
        registry.categories());
    reconcileSnapshotsOnce();
    startScheduler(heartbeatInterval);
    startExecutorLoop();
  }

  private AgentRegisterRequest registerRequest() {
    List<AgentInstanceSpec> instances =
        properties.getInstances().stream()
            .map(
                instance ->
                    new AgentInstanceSpec(
                        instance.getName(),
                        instance.getCategory(),
                        instance.getVersion(),
                        instance.getEndpoint(),
                        instance.getManagementUrl(),
                        instance.getCapacity(),
                        instance.getSite(),
                        instance.getWeight()))
            .toList();
    return new AgentRegisterRequest(instances);
  }

  @SuppressWarnings("PMD.UseProperClassLoader")
  private void verifySdkVersion(AgentRegisterResponse response) {
    Optional<String> local = SdkVersions.currentSdkVersion(SlotSpec.class.getClassLoader());
    if (local.isEmpty()) {
      log.warn(
          "[kailash-agent] kailash-sdk on agent classpath is not in jar form (exploded),"
              + " skipping sdk version reconciliation (control plane sdk {})",
          response.sdkVersion());
      return;
    }
    if (response.sdkVersion() == null || response.sdkVersion().isBlank()) {
      log.warn(
          "[kailash-agent] control plane register response carries no sdkVersion, skipping"
              + " reconciliation (agent sdk {})",
          local.get());
      return;
    }
    if (SdkVersions.majorOf(local.get()) != SdkVersions.majorOf(response.sdkVersion())) {
      throw new InternalErrorException(
          SystemErrorCode.CONFIGURATION_ERROR,
          "agent sdk "
              + local.get()
              + " and control plane sdk "
              + response.sdkVersion()
              + " have different major versions - agent must match the control plane release line");
    }
  }

  private Duration heartbeatInterval(AgentRegisterResponse response) {
    if (response.heartbeatIntervalSeconds() > 0) {
      return Duration.ofSeconds(response.heartbeatIntervalSeconds());
    }
    return properties.getHeartbeatInterval();
  }

  private void startScheduler(Duration heartbeatInterval) {
    Duration reconcileInterval = properties.getSnapshotReconcileInterval();
    scheduler =
        Executors.newSingleThreadScheduledExecutor(
            runnable -> {
              Thread thread = new Thread(runnable, "kailash-agent-scheduler");
              thread.setDaemon(true);
              return thread;
            });
    scheduler.scheduleAtFixedRate(
        this::heartbeatOnce,
        heartbeatInterval.toMillis(),
        heartbeatInterval.toMillis(),
        TimeUnit.MILLISECONDS);
    scheduler.scheduleAtFixedRate(
        this::reconcileSnapshotsOnce,
        reconcileInterval.toMillis(),
        reconcileInterval.toMillis(),
        TimeUnit.MILLISECONDS);
  }

  void heartbeatOnce() {
    try {
      List<AgentInstanceHealth> reports =
          properties.getInstances().stream().map(this::probeInstance).toList();
      client.heartbeat(new AgentHeartbeatRequest(reports));
      log.debug("[kailash-agent] heartbeat sent, instances={}", reports.size());
    } catch (Exception e) {
      log.warn("[kailash-agent] heartbeat failed, control plane will mark DOWN on timeout", e);
    }
  }

  private AgentInstanceHealth probeInstance(AgentInstanceProperties.Instance instance) {
    Optional<SlotDriver> driver = registry.tryGet(instance.getCategory());
    if (driver.isEmpty()) {
      return new AgentInstanceHealth(instance.getName(), instance.getCategory(), false, null);
    }
    InstanceHandle handle = catalog.require(instance.getCategory(), instance.getName());
    try {
      InstanceHealth health = driver.get().probeInstanceHealth(handle);
      return new AgentInstanceHealth(
          instance.getName(),
          instance.getCategory(),
          health.up(),
          health.up() ? health.discoveredContexts() : null);
    } catch (Exception e) {
      log.warn(
          "[kailash-agent] instance probe failed: {}/{}",
          instance.getCategory(),
          instance.getName(),
          e);
      return new AgentInstanceHealth(instance.getName(), instance.getCategory(), false, null);
    }
  }

  void reconcileSnapshotsOnce() {
    if (executor.busy()) {
      log.debug("[kailash-agent] snapshot reconcile skipped, operation in flight");
      return;
    }
    try {
      Instant refsFetchedAt = Instant.now();
      AgentSnapshotsResponse listing = client.snapshots();
      int removed = snapshotReconciler.reconcile(Set.copyOf(listing.refs()), refsFetchedAt);
      log.debug(
          "[kailash-agent] snapshot reconcile done, liveRefs={}, removed={}",
          listing.refs().size(),
          removed);
    } catch (Exception e) {
      log.warn("[kailash-agent] snapshot reconcile failed, retry next cycle", e);
    }
  }

  private void startExecutorLoop() {
    executorThread =
        new Thread(
            () -> {
              while (!stopped) {
                try {
                  executor.runOnce();
                } catch (Exception e) {

                  log.error("[kailash-agent] executor cycle failed, continuing loop", e);
                }
              }
              log.info("[kailash-agent] executor loop stopped");
            },
            "kailash-agent-executor");
    executorThread.setDaemon(true);
    executorThread.start();
  }

  @Override
  public void destroy() {
    stopped = true;
    if (scheduler != null) {
      scheduler.shutdownNow();
    }
    if (executorThread != null) {
      executorThread.interrupt();
    }
  }
}
