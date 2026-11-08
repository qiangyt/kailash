/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.agent.execute;

import com.fasterxml.jackson.annotation.JsonTypeName;
import com.wxcount.common.exception.BusinessException;
import com.wxcount.common.exception.ServiceUnavailableException;
import com.wxcount.kailash.agent.config.AgentDriverRegistry;
import com.wxcount.kailash.agent.config.AgentInstanceProperties;
import com.wxcount.kailash.agent.config.AgentSpecModules;
import com.wxcount.kailash.agent.config.FileSystemSnapshotStore;
import com.wxcount.kailash.agent.config.LocalAgentInstanceCatalog;
import com.wxcount.kailash.cdprelay.remote.RemoteErrors;
import com.wxcount.kailash.cdprelay.remote.dto.AgentOperationView;
import com.wxcount.kailash.cdprelay.remote.dto.AgentPollResponse;
import com.wxcount.kailash.cdprelay.remote.dto.AgentResultRequest;
import com.wxcount.kailash.sdk.driver.AcquireResult;
import com.wxcount.kailash.sdk.driver.SlotDriver;
import com.wxcount.kailash.sdk.dto.InstanceHandle;
import com.wxcount.kailash.sdk.dto.InstanceHealth;
import com.wxcount.kailash.sdk.dto.ProbeResult;
import com.wxcount.kailash.sdk.dto.SeedPayload;
import com.wxcount.kailash.sdk.dto.SeedRequest;
import com.wxcount.kailash.sdk.dto.SeedSpec;
import com.wxcount.kailash.sdk.dto.ShellRequest;
import com.wxcount.kailash.sdk.dto.ShellSpec;
import com.wxcount.kailash.sdk.dto.Slot;
import com.wxcount.kailash.sdk.dto.SlotCredentials;
import com.wxcount.kailash.sdk.dto.SlotSpec;
import com.wxcount.kailash.sdk.error.KailashErrorCode;
import com.wxcount.kailash.sdk.error.SlotErrorCode;
import com.wxcount.kailash.sdk.spi.SpecModule;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.OptionalInt;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

class AgentOperationExecutorTest {

  private static final JsonMapper MAPPER =
      JsonMapper.builder().registerSubtypes(TestSlotSpec.class, TestSeedSpec.class).build();

  @TempDir Path tempDir;

  private RecordingDriver driver;
  private FakeAgentDataplaneClient client;
  private FileSystemSnapshotStore snapshotStore;
  private AgentOperationExecutor executor;

  @BeforeEach
  void setUp() {
    driver = new RecordingDriver();
    client = new FakeAgentDataplaneClient();
    snapshotStore = new FileSystemSnapshotStore(tempDir, 1024 * 1024);
    executor =
        new AgentOperationExecutor(
            client,
            catalog(),
            new AgentDriverRegistry(List.of(driver)),
            new AgentSpecModules(List.of(new TestSpecModule())),
            snapshotStore,
            MAPPER,
            0,
            duration -> {});
  }

  @Test
  void acquireMapsToDriverAndReportsResult() {
    client.next =
        new AgentOperationView("op-1", "slot-1", "ACQUIRE", "inst-1", acquirePayload(null));

    executor.runOnce();

    assertThat(driver.acquireCalls).hasSize(1);
    ShellRequest req = driver.acquireCalls.get(0);
    assertThat(req.slotId()).isEqualTo("slot-1");
    assertThat(req.resourceName()).isEqualTo("kg-place-1");
    assertThat(req.slotUsername()).isNull();

    assertThat(req.spec().suffix()).isEqualTo("test-suffix");

    assertThat(req.instance().name()).isEqualTo("inst-1");
    assertThat(req.instance().adminCredentials().username()).isEqualTo("admin");

    assertThat(driver.provisionCalls).hasSize(1);
    SeedRequest seedReq = driver.provisionCalls.get(0).request();
    assertThat(seedReq.resourceName()).isEqualTo("kg-final");
    assertThat(seedReq.slotCredentials().username()).isEqualTo("slot-user");
    assertThat(seedReq.endpoint()).isEqualTo("inst-1:5432");

    assertThat(client.results).hasSize(1);
    RecordedResult result = client.results.get(0);
    assertThat(result.operationId()).isEqualTo("op-1");
    assertThat(result.status()).isEqualTo("SUCCEEDED");
    JsonNode resultJson = MAPPER.readTree(result.result());
    assertThat(resultJson.get("resourceName").asString()).isEqualTo("kg-final");
    assertThat(resultJson.get("credentials").get("username").asString()).isEqualTo("slot-user");
  }

  @Test
  void acquireWithSnapshotUsesLocalStore() {
    byte[] stored = "{\"snapshot\":\"payload\"}".getBytes(StandardCharsets.UTF_8);
    snapshotStore.save("ref-1", stored);
    client.next =
        new AgentOperationView("op-2", "slot-2", "ACQUIRE", "inst-1", acquirePayload("ref-1"));

    executor.runOnce();

    assertThat(driver.acquireWithSnapshotCalls).hasSize(1);
    assertThat(driver.acquireWithSnapshotCalls.get(0).snapshotRef()).isEqualTo("ref-1");

    assertThat(driver.acquireWithSnapshotCalls.get(0).payload())
        .isInstanceOf(TestSeedPayload.class);

    assertThat(snapshotStore.load("ref-1")).isEqualTo(stored);

    assertThat(driver.acquireCalls).isEmpty();
    assertThat(driver.provisionCalls).isEmpty();
    assertThat(client.results.get(0).status()).isEqualTo("SUCCEEDED");
  }

  @Test
  void snapshotMapsToDriverAndReportsRef() {
    client.next = new AgentOperationView("op-3", "slot-3", "SNAPSHOT", "inst-1", shellPayload());

    executor.runOnce();

    assertThat(driver.snapshotCalls).hasSize(1);
    assertThat(driver.snapshotCalls.get(0).slotUsername()).isEqualTo("slot-user");
    JsonNode resultJson = MAPPER.readTree(client.results.get(0).result());
    assertThat(client.results.get(0).status()).isEqualTo("SUCCEEDED");
    assertThat(resultJson.get("snapshotRef").asString()).isEqualTo("test-snap-ref");

    snapshotStore.save("test-snap-ref", new byte[] {1, 2, 3});
    assertThat(resultJson.has("sizeBytes"))
        .as("sizeBytes key omitted when the store lacks the ref")
        .isFalse();
  }

  @Test
  void snapshotReportsSizeBytesFromLocalStore() {
    snapshotStore.save("sized-ref", new byte[] {1, 2, 3, 4});
    driver.snapshotRefToReturn = "sized-ref";
    client.next = new AgentOperationView("op-3b", "slot-3b", "SNAPSHOT", "inst-1", shellPayload());

    executor.runOnce();

    JsonNode resultJson = MAPPER.readTree(client.results.get(0).result());
    assertThat(resultJson.get("sizeBytes").asLong()).isEqualTo(4L);
  }

  @Test
  void deprovisionMapsToDriver() {
    client.next = new AgentOperationView("op-4", "slot-4", "DEPROVISION", "inst-1", shellPayload());

    executor.runOnce();

    assertThat(driver.deprovisionCalls).hasSize(1);
    assertThat(driver.deprovisionCalls.get(0).resourceName()).isEqualTo("kg-final");
    assertThat(driver.deprovisionCalls.get(0).slotUsername()).isEqualTo("slot-user");
    assertThat(client.results.get(0).status()).isEqualTo("SUCCEEDED");
  }

  @Test
  void provisionMapsToDriverWithSlotCredentials() {
    client.next =
        new AgentOperationView(
            "op-5",
            "slot-5",
            "PROVISION",
            "inst-1",
            """
            {"category":"testcat","spec":{"category":"testcat"},"seed":{"category":"testcat"},
             "resourceName":"kg-final","slotUsername":"slot-user","slotPassword":"slot-pass"}\
            """);

    executor.runOnce();

    assertThat(driver.provisionCalls).hasSize(1);
    SeedRequest req = driver.provisionCalls.get(0).request();
    assertThat(req.resourceName()).isEqualTo("kg-final");
    assertThat(req.slotCredentials().username()).isEqualTo("slot-user");
    assertThat(req.slotCredentials().password()).isEqualTo("slot-pass");
    assertThat(req.endpoint()).isEqualTo("inst-1:5432");
    assertThat(driver.provisionCalls.get(0).payload()).isInstanceOf(TestSeedPayload.class);
    assertThat(client.results.get(0).status()).isEqualTo("SUCCEEDED");
  }

  @Test
  void provisionWithEmptyContentIsNoop() {
    client.next =
        new AgentOperationView(
            "op-5b",
            "slot-5b",
            "PROVISION",
            "inst-1",
            """
            {"category":"testcat","spec":{"category":"testcat"},
             "resourceName":"kg-final","slotUsername":"slot-user","slotPassword":"slot-pass"}\
            """);

    executor.runOnce();

    assertThat(driver.provisionCalls).isEmpty();
    assertThat(client.results.get(0).status()).isEqualTo("SUCCEEDED");
  }

  @Test
  void provisionWithTokenCredentialsMapsToDriver() {
    client.next =
        new AgentOperationView(
            "op-5c",
            "slot-5c",
            "PROVISION",
            "inst-1",
            """
            {"category":"testcat","spec":{"category":"testcat"},"seed":{"category":"testcat"},
             "resourceName":"kg-final","slotUsername":"slot-user","slotToken":"tok-123"}\
            """);

    executor.runOnce();

    assertThat(driver.provisionCalls).hasSize(1);
    assertThat(driver.provisionCalls.get(0).request().slotCredentials().token())
        .isEqualTo("tok-123");
    assertThat(client.results.get(0).status()).isEqualTo("SUCCEEDED");
  }

  @Test
  void restoreMapsToDriverTwoStepSequence() {
    client.next =
        new AgentOperationView(
            "op-6",
            "slot-6",
            "RESTORE",
            "inst-1",
            """
            {"category":"testcat","spec":{"category":"testcat"},
             "resourceName":"kg-final","slotUsername":"slot-user","slotPassword":"slot-pass",
             "snapshotRef":"ref-1"}\
            """);

    executor.runOnce();

    assertThat(driver.restoreCalls).hasSize(1);
    assertThat(driver.restoreCalls.get(0).resourceName()).isEqualTo("kg-final");
    assertThat(driver.restoreSeedCalls).hasSize(1);
    assertThat(driver.restoreSeedCalls.get(0).snapshotRef()).isEqualTo("ref-1");
    assertThat(driver.restoreSeedCalls.get(0).request().slotCredentials().username())
        .isEqualTo("slot-user");

    assertThat(driver.orderedCalls).containsExactly("restore:shell", "restore:seed");
    assertThat(client.results.get(0).status()).isEqualTo("SUCCEEDED");
  }

  @Test
  void provisionAndRestoreWithoutSlotCredentialsReportFailed() {
    client.next =
        new AgentOperationView(
            "op-9",
            "slot-9",
            "RESTORE",
            "inst-1",
            """
            {"category":"testcat","spec":{"category":"testcat"},
             "resourceName":"kg-final","slotUsername":"slot-user","snapshotRef":"ref-1"}\
            """);

    executor.runOnce();

    assertThat(driver.restoreCalls).isEmpty();
    assertThat(driver.restoreSeedCalls).isEmpty();
    RecordedResult result = client.results.get(0);
    assertThat(result.status()).isEqualTo("FAILED");
    JsonNode error = MAPPER.readTree(result.result());
    assertThat(error.get("httpStatus").asInt()).isEqualTo(400);
    assertThat(error.get("messageKey").asString()).isEqualTo("kailash.invalid_argument");
    assertThat(error.get("message").asString()).contains("slot credentials");
  }

  @Test
  void driverFailureReportsFailed() {
    driver.acquireFailure = new BusinessException(SlotErrorCode.SLOT_TTL_EXPIRED, "pg boom");
    client.next =
        new AgentOperationView("op-7", "slot-7", "ACQUIRE", "inst-1", acquirePayload(null));

    executor.runOnce();

    RecordedResult result = client.results.get(0);
    assertThat(result.status()).isEqualTo("FAILED");
    RemoteErrors.ErrorPayload expected = RemoteErrors.fromException(driver.acquireFailure);
    JsonNode error = MAPPER.readTree(result.result());
    assertThat(error.get("httpStatus").asInt()).isEqualTo(expected.httpStatus());
    assertThat(error.get("httpStatus").asInt()).isEqualTo(410);
    assertThat(error.get("messageKey").asString()).isEqualTo(expected.messageKey());
    assertThat(error.get("message").asString()).isEqualTo(expected.message());
  }

  @Test
  void unknownCategoryReportsFailed() {
    client.next =
        new AgentOperationView(
            "op-8",
            "slot-8",
            "ACQUIRE",
            "inst-1",
            """
            {"category":"nosuchcat","spec":{"category":"nosuchcat"},"resourceName":"kg-x"}\
            """);

    assertThatCode(() -> executor.runOnce()).doesNotThrowAnyException();

    assertThat(client.results).hasSize(1);
    RecordedResult result = client.results.get(0);
    assertThat(result.status()).isEqualTo("FAILED");
    JsonNode error = MAPPER.readTree(result.result());
    assertThat(error.get("httpStatus").asInt()).isEqualTo(400);
    assertThat(error.get("message").asString()).contains("nosuchcat");

    assertThat(client.pollCount).isEqualTo(1);
  }

  @Test
  void pollErrorKeepsLoopAlive() {
    client.pollFailure =
        new ServiceUnavailableException(KailashErrorCode.SERVICE_UNAVAILABLE, "control plane down");

    assertThatCode(() -> executor.runOnce()).doesNotThrowAnyException();

    assertThat(client.results).isEmpty();
  }

  private LocalAgentInstanceCatalog catalog() {
    AgentInstanceProperties properties = new AgentInstanceProperties();
    AgentInstanceProperties.Instance instance = new AgentInstanceProperties.Instance();
    instance.setName("inst-1");
    instance.setCategory("testcat");
    instance.setEndpoint("inst-1:5432");
    instance.setCapacity(10);
    instance.setAdminUsername("admin");
    instance.setAdminPassword("adminpw");
    properties.setInstances(List.of(instance));
    return new LocalAgentInstanceCatalog(properties);
  }

  private String acquirePayload(String snapshotRef) {
    String json =
        """
        {"category":"testcat","spec":{"category":"testcat"},"resourceName":"kg-place-1"%s}\
        """;
    return String.format(
        json, snapshotRef == null ? "" : ",\"snapshotRef\":\"" + snapshotRef + "\"");
  }

  private String shellPayload() {
    return """
        {"category":"testcat","spec":{"category":"testcat"},"resourceName":"kg-final",
         "slotUsername":"slot-user"}\
        """;
  }

  @JsonTypeName("testcat")
  static class TestSlotSpec extends SlotSpec {

    @Override
    public String category() {
      return "testcat";
    }

    @Override
    public String resourceName(String slotId) {
      return "kg-test-" + slotId;
    }
  }

  @JsonTypeName("testcat")
  static class TestSeedSpec extends SeedSpec {

    @Override
    public String category() {
      return "testcat";
    }

    @Override
    public boolean isEmpty() {
      return true;
    }
  }

  record TestSeedPayload() implements SeedPayload {}

  static class TestSpecModule implements SpecModule {

    @Override
    public Class<? extends SlotSpec> slotSpecType() {
      return TestSlotSpec.class;
    }

    @Override
    public Class<? extends SeedSpec> seedSpecType() {
      return TestSeedSpec.class;
    }

    @Override
    public ShellSpec toShellSpec(SlotSpec spec) {
      return new ShellSpec(
          "test-suffix",
          spec.precreateResource(),
          spec.requestedCredentials(),
          spec.version(),
          null,
          null);
    }

    @Override
    public SeedPayload toSeedPayload(SlotSpec spec) {
      return new TestSeedPayload();
    }

    @Override
    public SeedPayload toSeedPayload(SlotSpec persistedSpec, SeedSpec requestSeed) {
      return requestSeed == null ? null : new TestSeedPayload();
    }

    @Override
    public String description() {
      return "test category";
    }

    @Override
    public String usage() {
      return "test usage";
    }
  }

  static class RecordingDriver implements SlotDriver {

    final List<ShellRequest> acquireCalls = new ArrayList<>();
    final List<ShellRequest> deprovisionCalls = new ArrayList<>();
    final List<ShellRequest> snapshotCalls = new ArrayList<>();
    final List<ShellRequest> restoreCalls = new ArrayList<>();
    final List<RecordedSeedRestore> restoreSeedCalls = new ArrayList<>();
    final List<RecordedAcquireWithSnapshot> acquireWithSnapshotCalls = new ArrayList<>();
    final List<RecordedProvision> provisionCalls = new ArrayList<>();

    final List<String> orderedCalls = new ArrayList<>();

    RuntimeException acquireFailure;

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
      return InstanceHealth.up("ok");
    }

    @Override
    public AcquireResult acquire(ShellRequest req) {
      acquireCalls.add(req);
      if (acquireFailure != null) {
        throw acquireFailure;
      }
      return new AcquireResult(new SlotCredentials("slot-user", "slot-pass", null), "kg-final");
    }

    @Override
    public AcquireResult acquireWithSnapshot(ShellRequest req, SeedPayload payload, String ref) {
      acquireWithSnapshotCalls.add(new RecordedAcquireWithSnapshot(req, payload, ref));
      return new AcquireResult(new SlotCredentials("slot-user", "slot-pass", null), "kg-final");
    }

    @Override
    public void provision(SeedRequest req, SeedPayload payload) {
      provisionCalls.add(new RecordedProvision(req, payload));
    }

    @Override
    public void deprovision(ShellRequest req) {
      deprovisionCalls.add(req);
    }

    String snapshotRefToReturn = "test-snap-ref";

    @Override
    public String snapshot(ShellRequest req) {
      snapshotCalls.add(req);
      return snapshotRefToReturn;
    }

    @Override
    public void restoreSameNamespace(ShellRequest req, String snapshotRef) {
      restoreCalls.add(req);
      orderedCalls.add("restore:shell");
    }

    @Override
    public void restoreSameNamespace(SeedRequest req, String snapshotRef) {
      restoreSeedCalls.add(new RecordedSeedRestore(req, snapshotRef));
      orderedCalls.add("restore:seed");
    }

    @Override
    public void restoreCrossNamespace(ShellRequest req, String snapshotRef) {

    }

    @Override
    public void restoreCrossNamespace(SeedRequest req, String snapshotRef) {

    }

    @Override
    public ProbeResult.HealthProbe probeHealth(Slot slot) {
      throw new UnsupportedOperationException("not exercised by executor tests");
    }

    @Override
    public ProbeResult.LogsProbe probeLogs(ShellRequest req, int page, int size, String query) {
      throw new UnsupportedOperationException("not exercised by executor tests");
    }

    @Override
    public ProbeResult.StatsProbe probeStats(Slot slot) {
      throw new UnsupportedOperationException("not exercised by executor tests");
    }
  }

  record RecordedAcquireWithSnapshot(
      ShellRequest request, SeedPayload payload, String snapshotRef) {}

  record RecordedSeedRestore(SeedRequest request, String snapshotRef) {}

  record RecordedProvision(SeedRequest request, SeedPayload payload) {}

  static class FakeAgentDataplaneClient extends AgentDataplaneClient {

    AgentOperationView next;
    RuntimeException pollFailure;
    final List<RecordedResult> results = new ArrayList<>();
    int pollCount;

    FakeAgentDataplaneClient() {
      super("http://localhost:1", "agent", "pw", Duration.ofSeconds(1));
    }

    @Override
    public AgentPollResponse poll(int waitSeconds) {
      pollCount++;
      if (pollFailure != null) {
        throw pollFailure;
      }
      AgentOperationView operation = next;
      next = null;
      return new AgentPollResponse(operation);
    }

    @Override
    public void result(String operationId, AgentResultRequest request) {
      results.add(new RecordedResult(operationId, request.status(), request.result()));
    }
  }

  record RecordedResult(String operationId, String status, String result) {}
}
