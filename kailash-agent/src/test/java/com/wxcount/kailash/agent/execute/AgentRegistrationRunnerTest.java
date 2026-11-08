/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.agent.execute;

import com.wxcount.common.exception.InternalErrorException;
import com.wxcount.kailash.agent.config.AgentDriverRegistry;
import com.wxcount.kailash.agent.config.AgentInstanceProperties;
import com.wxcount.kailash.agent.config.AgentInstanceProperties.Instance;
import com.wxcount.kailash.agent.config.AgentSpecModules;
import com.wxcount.kailash.agent.config.FileSystemSnapshotStore;
import com.wxcount.kailash.agent.config.LocalAgentInstanceCatalog;
import com.wxcount.kailash.cdprelay.remote.dto.AgentHeartbeatRequest;
import com.wxcount.kailash.cdprelay.remote.dto.AgentHeartbeatRequest.AgentInstanceHealth;
import com.wxcount.kailash.cdprelay.remote.dto.AgentPollResponse;
import com.wxcount.kailash.cdprelay.remote.dto.AgentRegisterRequest;
import com.wxcount.kailash.cdprelay.remote.dto.AgentRegisterResponse;
import com.wxcount.kailash.cdprelay.remote.dto.AgentSnapshotsResponse;
import com.wxcount.kailash.sdk.driver.AcquireResult;
import com.wxcount.kailash.sdk.driver.SlotDriver;
import com.wxcount.kailash.sdk.dto.InstanceHandle;
import com.wxcount.kailash.sdk.dto.InstanceHealth;
import com.wxcount.kailash.sdk.dto.ProbeResult;
import com.wxcount.kailash.sdk.dto.SeedPayload;
import com.wxcount.kailash.sdk.dto.SeedRequest;
import com.wxcount.kailash.sdk.dto.ShellRequest;
import com.wxcount.kailash.sdk.dto.Slot;
import com.wxcount.kailash.sdk.dto.SlotSpec;
import com.wxcount.kailash.sdk.util.SdkVersions;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.OptionalInt;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AgentRegistrationRunnerTest {

  private static final JsonMapper MAPPER = JsonMapper.builder().build();

  @TempDir Path tempDir;

  private FakeRunnerClient client;
  private ProbeDriver driver;
  private AgentInstanceProperties properties;
  private AgentRegistrationRunner runner;

  @BeforeEach
  void setUp() {
    client = new FakeRunnerClient();
    driver = new ProbeDriver();
    properties = new AgentInstanceProperties();
    properties.getSnapshot().setDir(tempDir);
    properties.setInstances(List.of(instance("inst-1", "testcat")));
    runner =
        new AgentRegistrationRunner(
            client,
            properties,
            new LocalAgentInstanceCatalog(properties),
            new AgentDriverRegistry(List.of(driver)),
            new AgentOperationExecutor(
                client,
                new LocalAgentInstanceCatalog(properties),
                new AgentDriverRegistry(List.of(driver)),
                new AgentSpecModules(List.of()),
                new FileSystemSnapshotStore(
                    java.nio.file.Path.of(System.getProperty("java.io.tmpdir")), 1024 * 1024),
                MAPPER,
                0,
                duration -> {}));
  }

  @Test
  void runRegistersAndStartsLoops() throws Exception {
    client.registerResponse = matchingMajorResponse(SdkVersions.majorOf(localSdkVersion()));

    runner.run(null);

    assertThat(client.registerCount.get()).isEqualTo(1);

    assertThat(client.registerRequests.get(0).instances()).hasSize(1);
    runner.destroy();
  }

  @Test
  void missingControlPlaneSdkVersionWarnsButStarts() throws Exception {
    client.registerResponse = new AgentRegisterResponse("agent-1", 0, null);

    assertThatCode(() -> runner.run(null)).doesNotThrowAnyException();

    runner.destroy();
  }

  @Test
  void sdkMajorMismatchFailsFast() throws Exception {
    client.registerResponse = matchingMajorResponse(SdkVersions.majorOf(localSdkVersion()) + 1);

    assertThatThrownBy(() -> runner.run(null))
        .isInstanceOf(InternalErrorException.class)
        .hasMessageContaining("different major versions");
  }

  @Test
  void heartbeatOnceReportsProbeOutcomePerInstance() {
    driver.nextHealth = InstanceHealth.up("ok", java.util.Set.of("ctx-1"));

    runner.heartbeatOnce();

    AgentHeartbeatRequest sent = client.heartbeats.get(0);
    AgentInstanceHealth report = sent.instances().get(0);
    assertThat(report.healthy()).isTrue();
    assertThat(report.discoveredContexts()).containsExactly("ctx-1");
  }

  @Test
  void heartbeatOnceReportsDownWhenProbeSaysDown() {
    driver.nextHealth = InstanceHealth.down("refused");

    runner.heartbeatOnce();

    AgentInstanceHealth report = client.heartbeats.get(0).instances().get(0);
    assertThat(report.healthy()).isFalse();
    assertThat(report.discoveredContexts()).isNull();
  }

  @Test
  void heartbeatOnceReportsDownWhenProbeThrows() {
    driver.probeFailure = new IllegalStateException("probe boom");

    assertThatCode(() -> runner.heartbeatOnce()).doesNotThrowAnyException();

    assertThat(client.heartbeats.get(0).instances().get(0).healthy()).isFalse();
  }

  @Test
  void heartbeatOnceReportsDownWhenDriverMissing() {
    properties.setInstances(List.of(instance("inst-2", "nosuchcat")));

    runner.heartbeatOnce();

    AgentInstanceHealth report = client.heartbeats.get(0).instances().get(0);
    assertThat(report.name()).isEqualTo("inst-2");
    assertThat(report.healthy()).isFalse();
  }

  @Test
  void heartbeatReportFailureDegradesToWarn() {
    client.heartbeatFailure = new IllegalStateException("control plane down");

    assertThatCode(() -> runner.heartbeatOnce()).doesNotThrowAnyException();

    assertThat(client.heartbeats).isEmpty();
  }

  @Test
  void reconcileSnapshotsOnceDeletesOrphans() throws IOException {
    Path orphan = tempDir.resolve("orphan.snap");
    Files.writeString(orphan, "orphan", StandardCharsets.UTF_8);

    FileTime stale = FileTime.from(Instant.now().minus(Duration.ofSeconds(120)));
    Files.setLastModifiedTime(orphan, stale);
    client.snapshotsResponse = new AgentSnapshotsResponse(List.of("live-ref"));

    runner.reconcileSnapshotsOnce();

    assertThat(Files.exists(orphan)).isFalse();
  }

  @Test
  void reconcileSnapshotsFailureDegradesToWarn() {
    client.snapshotsFailure = new IllegalStateException("control plane down");

    assertThatCode(() -> runner.reconcileSnapshotsOnce()).doesNotThrowAnyException();
  }

  @Test
  void reconcileSnapshotsOnce_skipsWhenOperationInFlight() {

    AgentOperationExecutor inFlight = org.mockito.Mockito.mock(AgentOperationExecutor.class);
    org.mockito.Mockito.when(inFlight.busy()).thenReturn(true);
    AgentRegistrationRunner busyRunner =
        new AgentRegistrationRunner(
            client,
            properties,
            new LocalAgentInstanceCatalog(properties),
            new AgentDriverRegistry(List.of(driver)),
            inFlight);

    busyRunner.reconcileSnapshotsOnce();

    assertThat(client.snapshotsCount.get())
        .as("busy gate skips the reconcile listing")
        .isEqualTo(0);
  }

  @Test
  void executorLoopSurvivesRunOnceFailure() throws Exception {

    AgentOperationExecutor failing = org.mockito.Mockito.mock(AgentOperationExecutor.class);
    org.mockito.Mockito.when(failing.busy()).thenReturn(false);
    org.mockito.Mockito.doThrow(new RuntimeException("injected cycle failure"))
        .when(failing)
        .runOnce();
    AgentRegistrationRunner failingRunner =
        new AgentRegistrationRunner(
            client,
            properties,
            new LocalAgentInstanceCatalog(properties),
            new AgentDriverRegistry(List.of(driver)),
            failing);

    client.registerResponse =
        matchingMajorResponse(SdkVersions.majorOf(localSdkVersion()));
    failingRunner.run(null);

    Thread.sleep(300);
    org.mockito.Mockito.verify(failing, org.mockito.Mockito.atLeast(2)).runOnce();
    failingRunner.destroy();
  }

  @Test
  void destroyWithoutRunIsSafe() {
    assertThatCode(() -> runner.destroy()).doesNotThrowAnyException();
  }

  private static String localSdkVersion() {
    return SdkVersions.currentSdkVersion(SlotSpec.class.getClassLoader()).orElseThrow();
  }

  private static AgentRegisterResponse matchingMajorResponse(int major) {
    return new AgentRegisterResponse("agent-1", 3600, major + ".0.0");
  }

  private static Instance instance(String name, String category) {
    Instance instance = new Instance();
    instance.setName(name);
    instance.setCategory(category);
    instance.setEndpoint(name + ":5432");
    instance.setCapacity(5);
    return instance;
  }

  static class FakeRunnerClient extends AgentDataplaneClient {

    AgentRegisterResponse registerResponse = new AgentRegisterResponse("agent-1", 3600, "1.0.0");
    AgentSnapshotsResponse snapshotsResponse = new AgentSnapshotsResponse(List.of());
    RuntimeException heartbeatFailure;
    RuntimeException snapshotsFailure;

    final AtomicInteger registerCount = new AtomicInteger();
    final AtomicInteger snapshotsCount = new AtomicInteger();
    final List<AgentRegisterRequest> registerRequests = new ArrayList<>();
    final List<AgentHeartbeatRequest> heartbeats = new ArrayList<>();

    FakeRunnerClient() {
      super("http://localhost:1", "agent-1", "pw", Duration.ofSeconds(1));
    }

    @Override
    public AgentRegisterResponse register(AgentRegisterRequest request) {
      registerCount.incrementAndGet();
      registerRequests.add(request);
      return registerResponse;
    }

    @Override
    public void heartbeat(AgentHeartbeatRequest request) {
      if (heartbeatFailure != null) {
        throw heartbeatFailure;
      }
      heartbeats.add(request);
    }

    @Override
    public AgentSnapshotsResponse snapshots() {
      snapshotsCount.incrementAndGet();
      if (snapshotsFailure != null) {
        throw snapshotsFailure;
      }
      return snapshotsResponse;
    }

    @Override
    public AgentPollResponse poll(int waitSeconds) {

      CountDownLatch latch = new CountDownLatch(1);
      try {
        latch.await();
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
      }
      return new AgentPollResponse(null);
    }
  }

  static class ProbeDriver implements SlotDriver {

    InstanceHealth nextHealth = InstanceHealth.up("ok");
    RuntimeException probeFailure;

    @Override
    public String categoryId() {
      return "testcat";
    }

    @Override
    public List<String> supportedVersions() {
      return List.of();
    }

    @Override
    public boolean requiresInstances() {
      return true;
    }

    @Override
    public boolean requiresAdminCredentials() {
      return true;
    }

    @Override
    public int maxCapacity() {
      return 10;
    }

    @Override
    public OptionalInt pickResourceSlot(Collection<String> existingResourceNames) {
      return OptionalInt.empty();
    }

    @Override
    public InstanceHealth probeInstanceHealth(InstanceHandle instance) {
      if (probeFailure != null) {
        throw probeFailure;
      }
      return nextHealth;
    }

    @Override
    public AcquireResult acquire(ShellRequest req) {
      throw new UnsupportedOperationException("not exercised by runner tests");
    }

    @Override
    public AcquireResult acquireWithSnapshot(
        ShellRequest req, SeedPayload payload, String snapshotRef) {
      throw new UnsupportedOperationException("not exercised by runner tests");
    }

    @Override
    public void provision(SeedRequest req, SeedPayload payload) {
      throw new UnsupportedOperationException("not exercised by runner tests");
    }

    @Override
    public void deprovision(ShellRequest req) {
      throw new UnsupportedOperationException("not exercised by runner tests");
    }

    @Override
    public String snapshot(ShellRequest req) {
      throw new UnsupportedOperationException("not exercised by runner tests");
    }

    @Override
    public void restoreSameNamespace(ShellRequest req, String snapshotRef) {
      throw new UnsupportedOperationException("not exercised by runner tests");
    }

    @Override
    public void restoreSameNamespace(SeedRequest req, String snapshotRef) {
      throw new UnsupportedOperationException("not exercised by runner tests");
    }

    @Override
    public void restoreCrossNamespace(ShellRequest req, String snapshotRef) {
      throw new UnsupportedOperationException("not exercised by runner tests");
    }

    @Override
    public void restoreCrossNamespace(SeedRequest req, String snapshotRef) {
      throw new UnsupportedOperationException("not exercised by runner tests");
    }

    @Override
    public ProbeResult.HealthProbe probeHealth(Slot slot) {
      throw new UnsupportedOperationException("not exercised by runner tests");
    }

    @Override
    public ProbeResult.LogsProbe probeLogs(ShellRequest req, int page, int size, String query) {
      throw new UnsupportedOperationException("not exercised by runner tests");
    }

    @Override
    public ProbeResult.StatsProbe probeStats(Slot slot) {
      throw new UnsupportedOperationException("not exercised by runner tests");
    }
  }
}
