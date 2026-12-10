---
tags: [plugin-dev]
---

# 测试你的插件 { #testing-your-plugin }

四个层级，从快到全：driver 类的普通单测（层级 1）、经 sdk harness 对真容器直调真
`SlotDriver` 的契约 IT（integration test，下文简称 IT——层级 2，driver 作者的快速反馈环）、
每插件恰一个走完整 REST 全链的引擎集成 smoke（层级 3）、可选的黑盒 e2e 套件（层级 4）。
运行中的 `demo` 插件是要照抄的参照套件——它的 IT 源码在
`plugins/kailash-plugin-demo/kailash-plugin-demo-driver/src/it/java`（sdk 的 spec/mapper
测试在其旁）。

## 测试依赖集 { #the-test-dependency-set }

driver pom 带这些测试依赖（与所有第一方插件同一套）：

```xml
<dependency>
  <groupId>com.wxcount</groupId>
  <artifactId>kailash-app</artifactId>
  <scope>test</scope>
</dependency>
<dependency>
  <groupId>com.wxcount</groupId>
  <artifactId>kailash-test</artifactId>
  <scope>test</scope>
</dependency>
<dependency>
  <groupId>com.wxcount</groupId>
  <artifactId>kailash-sdk</artifactId>
  <version>${kailash.version}</version>
  <classifier>tests</classifier>
  <scope>test</scope>
</dependency>
<dependency>
  <groupId>org.springframework.boot</groupId>
  <artifactId>spring-boot-starter-test</artifactId>
  <scope>test</scope>
</dependency>
<dependency>
  <groupId>org.testcontainers</groupId>
  <artifactId>testcontainers-junit-jupiter</artifactId>
  <scope>test</scope>
</dependency>
```

`kailash-app` 以 test scope 把 engine 放上测试 classpath，你的 `@ConditionalOnClass`
auto-configuration 在测试里的装配方式与生产完全一致（编译期保持无 engine——守卫用的是类[名字字符串](spi-contract.zh.md#spring-wiring)）。`kailash-test`
永不依赖 engine，只承载 fixture。带 `tests` classifier 的 `kailash-sdk` 条目是 **driver
契约 harness**——`DriverContractHarness`、`DriverContractProfile`、`SequenceRecorder`、
`TwoPhaseSequence`、`RecordingDriverConfiguration`，全在
`com.wxcount.kailash.sdk.test.harness` 包（见下面层级 2）。版本钉到你其它 kailash
artifact 所用的同一版本；test jar 自身的 test scope 依赖不传递，但 JUnit 与
Testcontainers 已被上面两条依赖覆盖。

`kailash-test` 与 `kailash-sdk` 的 `tests` jar 都是发布出去的 artifact，不是只能本地
构建：每个 kailash release 都会把它们发布到公共 Maven 仓库。你的构建解析不到它们时，
按 [Maven 仓库](../clients/maven-repository.md) 的说明配置仓库即可。

## 层级 1：driver 单测 { #level-1-driver-unit-tests }

driver 是普通类——直接 new。两个 engine 协作者用 sdk 的内存实现和你自己的 catalog：

- `InstanceCatalog`——Mockito mock，或一个返回你测试构造的 `InstanceHandle` 的固定句柄小实现。
- `CredentialGroupStore`——`new InMemoryCredentialGroupStore()`。

demo 插件的 `DemoSlotDriverTest`（driver）与 sdk 模块测试
（`DemoSlotSpecJsonTest`——`@JsonTypeName` 经 mapper 的序列化往返——加 spec/module 测试）是各自形态的最小正确示范。

## 层级 2：sdk harness 的 driver 契约 IT { #level-2-driver-contract-its-with-the-sdk-harness }

层级 1 证明纯分支正确；它证明不了 SQL 真的落到了真实服务器上。层级 2 是 driver
作者的主反馈环：一个**纯 JUnit 5、零 Spring 注解**的类，用 Testcontainers 起真基础设施
容器，按引擎真实使用的两阶段方法序列驱动你的 driver——**无引擎、无 Spring context、无
meta DB、无 REST**。

### 四层定位 { #the-four-layers }

| 层级 | 跑什么 | 有什么 | 没有什么 | 位置 |
|---|---|---|---|---|
| 1 driver 单测 | driver 的纯逻辑分支 | Mockito catalog、内存 store | 容器、Spring、网络 | `src/test`（surefire） |
| 2 driver 契约 IT | 按引擎两阶段序列直调 `SlotDriver` + 数据面断言 | 真容器（Testcontainers）、真凭证与权限 | 引擎、Spring context、meta DB、REST | `src/it`（failsafe） |
| 3 引擎 smoke | 每 driver 一个类走真全链 | 全链：Spring context + meta DB + REST + 真容器 | —— | `src/it`（failsafe） |
| 4 黑盒 e2e | 容器化整栈经纯 HTTP | compose 栈 | —— | 可选，不进 Maven 构建 |

层级 2 与层级 3 的分界一句话：**层级 2 回答「这个 driver 拿到合法输入做的是不是对的事」；
层级 3 回答「引擎把 driver 接进来之后整条链路是不是对的事」**。实用判定：把引擎换成测试代码
自己装配的请求对象后断言仍然成立的，就属于层级 2。

### `run()` 执行什么 { #what-run-executes }

`DriverContractHarness.run()` 复刻引擎真实调用序（镜像的三个引擎调用点在 harness
javadoc 里逐步标注）跑一段 11 步序列，每步之后断言通用契约形状：

1. 元数据——`categoryId` / `supportedVersions` / `requiresInstances` /
   `requiresAdminCredentials` / `maxCapacity` 的形状与 profile 一致性；
2. `pickResourceSlot`——纯函数幂等；永不返回已占用的槽位；
3. `probeInstanceHealth`——容器健康时 up（instanceless 类目跳过）；
4. `acquire`——非空**终值** `resourceName`、凭证形状（connection 的字段形状是 category
   专属事实——在你的 `onProvisioned` 钩子里按自己的 connection 子类断言）；
5. `provision`——seed 轮（触发 `onProvisioned` 钩子）加一个必须是 no-op 的
   null-payload 轮；
6. 只读探针——`probeHealth` / `probeStats` / `probeLogs` 按 profile 断言；
7. `snapshot`——非空 ref；profile 声明不支持时断言抛
   `UnsupportedOperationException`；
8. 快照后的数据变更（你的 `mutationSeed`）→ `restoreSameNamespace` 管理员/slot 两步——
   调用序对照 `TwoPhaseSequence.RESTORE_SAME_PAIR` 钉死，随后 `onRestored` 钩子（数据
   真复位）；
9. `acquireWithSnapshot` 分发——四步序对照
   `TwoPhaseSequence.ACQUIRE_WITH_SNAPSHOT_COMPOSITION` 钉死，随后 `onProvisioned`
   钩子（新资源真含快照内容）；
10. `deprovision` → `onDeprovisioned` 钩子（资源真消失）→ 第二次 `deprovision`
    必须不抛（幂等契约）；
11. 毒 seed 轮——见下面「失败清理是引擎的 abort 腿」。

断言失败不会中断执行：每个失败连同步骤名与根因记进报告，验收断言就是一句：

```java
assertThat(report.failures()).as(report.toString()).isEmpty();
```

### 能力声明：`DriverContractProfile` { #declaring-capabilities-drivercontractprofile }

profile 告诉 harness 你的 driver 支持什么，harness 据此裁剪序列并**对声明不支持的路径
断言抛 `UnsupportedOperationException`**——这是合法的契约形态，引擎会把它转译成 501：

| 声明项 | 缺省 | 含义 |
|---|---|---|
| `snapshot(boolean)` | `false` | 快照 + 恢复支持；`false` 断言 `snapshot` 抛 UOE 并裁剪依赖 ref 的步骤 |
| `templateDistribution(boolean)` | `false` | 跨命名空间模板分发（`acquireWithSnapshot`）；`false` 断言它抛 UOE（需要 `snapshot = true`） |
| `logs(LogsSupport)` | `UNSUPPORTED` | 日志探针形态：`PAGED` 真实内容 / `EMPTY_PAGE` 恒空页 / `UNSUPPORTED` 抛 UOE |
| `statsFailure(StatsFailureStyle)` | `EITHER` | `probeStats` 失败语义：`SENTINEL`（docCount −1）/ `THROW` / `EITHER`（只断言成功形状） |
| `instanceless(boolean)` | `false` | 无实例概念（demo 形态）：传 `null` 句柄；此时 `requiresInstances()` 必须为 false |
| `credentialsNullable(boolean)` | `false` | `acquire` 可返回 null 凭证（无认证资源） |

缺省值刻意偏保守：留在「不支持」上的声明项会触发对应的 UOE 断言，所以请如实声明能力。

### 一个完整的契约 IT { #a-full-contract-it }

以 pg 插件的 `PgDriverContractIT`（参考实现）为蓝本，用假想的 `yourcat` 类目写：

```java
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class YourCatDriverContractIT {

  private SharedYourCatContainer cat;   // 你的 Testcontainers 夹具
  private InstanceHandle instance;
  private YourCatSlotDriver driver;

  @BeforeAll
  void setUp() {
    cat = SharedYourCatContainer.getInstance();
    cat.start();
    instance = new InstanceHandle(
        "it-yourcat", "yourcat", "1",               // 名字、类目、版本
        cat.getEndpoint(), null,                    // endpoint、managementUrl
        new SlotCredentials("admin", "admin-password", null), Map.of());
    driver = new YourCatSlotDriver(fixedCatalog(), new InMemoryCredentialGroupStore());
  }

  @Test
  void fullContractSequence() {
    DriverContractProfile profile = DriverContractProfile.builder()
        .snapshot(true)
        .templateDistribution(true)
        .logs(DriverContractProfile.LogsSupport.EMPTY_PAGE)
        .statsFailure(DriverContractProfile.StatsFailureStyle.THROW)
        .instanceless(false)
        .credentialsNullable(false)
        .build();

    DriverContractReport report = DriverContractHarness.builder()
        .driver(driver)                       // 直调——无引擎、无 Spring
        .catalog(fixedCatalog())              // 固定句柄 catalog（或 Mockito mock）
        .instance(instance)                   // instanceless 类目传 null
        .profile(profile)
        .specModule(new YourCatSpecModule())  // spec 翻译，与 engine 装配器同构
        .specFactory(n -> new YourCatSlotSpec(    // n：1 主轮、2 分发轮、3 毒 seed 轮
            "harness" + n, new YourCatSeedSpec(List.of("CREATE TABLE t (id INT)"))))
        .mutationSeed(n -> new YourCatSeedSpec(List.of("INSERT INTO t VALUES (2)")))
        .poisonSeed(n -> new YourCatSeedSpec(List.of("INSERT INTO missing VALUES (1)")))
        .onProvisioned((slotId, out) ->
            assertThat(rowCount(out.resourceName())).isEqualTo(1))
        .onRestored((slotId, out) ->
            assertThat(rowCount(out.resourceName())).isEqualTo(1))     // 变更被回滚
        .onDeprovisioned((slotId, out) ->
            assertThat(resourceExists(out.resourceName())).isFalse())  // 资源真删
        .build()
        .run();

    assertThat(report.failures()).as(report.toString()).isEmpty();
  }
}
```

钩子签名是 `(slotId, AcquireResult)`——harness 在 sdk 里，不能依赖任何基础设施客户端库，
所以**数据面连接由你自持**：在钩子闭包（或夹具）里打开连接，对着真实服务器断言。上面的
`rowCount` / `resourceExists` 就是测试侧基于你自己的 client 写的普通辅助方法。

### 容器由测试侧自备 { #containers-come-from-the-test-side }

harness 永不起容器、也不管理容器——它只接收你的夹具构造的 `InstanceHandle`。容器用
Testcontainers 自己起，把 endpoint 与管理员凭证交给 harness，容器生命周期归
Testcontainers。第一方插件复用 `Shared*Container` 夹具，其镜像 tag 来自共享的 digest
钉版本机制而非硬编码 registry 引用——你自己的夹具遵循同一原则。

### 失败清理是引擎的 abort 腿 { #failure-cleanup-is-the-engines-abort-leg }

`provision` 在 acquire 中途失败时，清理由引擎编排：引擎的 acquire-abort 腿把半成品壳
deprovision 掉、把 meta 行删掉。driver 的 provision 步只有 slot 凭证，**自己拆不掉
admin 作用域的资源**——不要在 `provision` 里实现自清理。步骤 11 复刻的正是这套编排：
建壳 → 用你的 `poisonSeed` 灌数（必败）→ provision 抛出 → deprovision →
`onDeprovisioned` 钩子断言**零残骸**。留下半成品资源的 driver 在这里红。

跑法与任何 IT 相同（必须先 `test-compile`——failsafe 不重编译）：

```bash
./mvnw test-compile failsafe:integration-test -pl :kailash-plugin-yourcat-driver \
  -Dit.test=YourCatDriverContractIT failsafe:verify
```

## 层级 3：引擎集成 smoke { #level-3-engine-integration-smoke-tests }

每个 driver **恰保留一个** smoke 类——`<Cat>SlotLifecycleIT` 形态——走真全链，只钉
层级 2 看不到的东西：

- 装配与发现：auto-configuration 真的装配了、类目通过了启动对账；
- 引擎对 driver 返回值的处理：资源名写回、endpoint 兜底、slot 状态机、REST 状态码
  语义；
- 失败编排：acquire abort 腿留下零 meta 行、零基础设施残骸；
- 清扫时序：sweeper 与超时回收；
- 引擎侧持久化（凭证组计数、快照落盘）与日志脱敏。

契约行为——命名形状、权限边界、快照保真、deprovision 幂等——归
[层级 2](#level-2-driver-contract-its-with-the-sdk-harness)；smoke 类不再重测。

机制就是 `kailash-test` 设施：继承 `AbstractKailashRestIT`——它把**完整 engine 起在
随机端口上并自动发现你的插件**（与生产同一套 classpath auto-configuration），注入
`TestRestTemplate`，并用 SQLite meta DB 做隔离。smoke IT 写出来就是 demo 的
`DemoSlotLifecycleIT` 那个样子：

```java
class YourCatSlotLifecycleIT extends AbstractKailashRestIT {

  @Test
  void fullLifecycle() {
    YourCatSlotSpec spec = new YourCatSlotSpec(/* ... */);
    spec.setCallerApp("yourplugin-it");
    spec.setCallerRun("lifecycle-" + System.currentTimeMillis());
    spec.setTimeoutSeconds(600);

    ResponseEntity<Slot> resp =
        rest.postForEntity("/api/slots", new AcquireRequest(spec), Slot.class);

    assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.OK);
    Slot slot = resp.getBody();
    assertThat(slot.status()).isEqualTo(SlotStatus.PROVISIONED);
    // ... probe → snapshot → restore → release，全部走真 HTTP
  }
}
```

基类替你做的事：

- **`rest`**——绑到运行中 server 的 `TestRestTemplate`，带每套件用户的认证；ROOT
  专属端点（实例注册、enable/disable、用户管理）用 `rootRest()`。
- **`enableAllCategories()`**（`@BeforeEach`）——把全部 category 翻成
  enabled，生命周期测试不用跟 disabled 缺省基线较劲。
- **`resetMetaDb()`**（`@AfterEach`）——用例间清 meta 表（slot、快照、启用覆盖行、凭证组、
  token、非 root 用户、审计事件；root 用户与实例注册保留）。
- meta DB 是真 SQLite 文件 + Flyway + JPA——跑的是完整持久化路径，不是内存假件。

### 钉住引擎的调用序 { #pinning-the-engines-call-order }

`@Import(RecordingDriverConfiguration.class)` 把测试 context 里的每个 `SlotDriver`
bean 包成记录代理——`BeanPostProcessor` **原位**包装（引擎按 List 注入收集 driver，多加
一个 bean 或 @Primary 都会让启动炸掉）。driver 必须**按接口类型**注入——代理只实现
`SlotDriver` 接口——然后 REST 生命周期结束后按 slot id 过滤记录，与 harness 用的同一组
`TwoPhaseSequence` 常量比对：

```java
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@Import(RecordingDriverConfiguration.class)
class YourCatSlotLifecycleIT extends AbstractKailashRestIT {

  @Autowired private SlotDriver driver;   // 按接口注入：bean 已是代理
  @Autowired private RecordingDriverConfiguration.RecordingDriverPostProcessor recorders;

  @Test
  void fullChain_callSequenceMatchesHarness() {
    // ... acquire → provision → release 全走真 HTTP ...
    SequenceRecorder recorder = recorders.recorderOf("yourcat").orElseThrow();
    assertThat(recorder.callNamesForSlot(slotId))
        .containsExactlyElementsOf(TwoPhaseSequence.ACQUIRE_PROVISION);
  }
}
```

无 slot id 的后台调用（实例健康探测、sweeper 的 deprovision）过不了过滤器。引擎哪天改了
调用序，这个 smoke 当场红而 harness 还是绿——两层钉同一组常量，漂移藏不住。

demo 模块额外在它的零容器 driver 上承载引擎级回归套件（并发、归属隔离、TTL 清理、
热切换、spec 列冲刷）——那是引擎语义，不是 driver 契约。想要零容器的引擎回归就照抄这个
模式，并把它挡在你的 driver smoke 类之外。

## 实例池型插件：测试里注册实例 { #instance-backed-plugins-registering-instances-in-tests }

实例池型插件在 `acquire` 前需要已注册实例。REST IT 基座以**内嵌 agent** 形态起
引擎；经 `AbstractKailashRestIT` 的 `embeddedAgent()` 帮助方法注册，放在
`@BeforeEach` 里（幂等 upsert；`resetMetaDb()` 不清实例注册，固定名重注册永远不会触发
活跃 slot 409）：

```java
@BeforeEach
void registerInstance() {
  embeddedAgent().register(
      "yourcat", "yourcat-1",
      KailashInstanceFixtures.registration(
          "16.4",                                         // version（须匹配上报的 supportedVersions 清单）
          "jdbc:postgresql://localhost:5432/warehouse",   // endpoint
          new SlotCredentials("admin", "<admin-password>", null),
          20));                                           // capacity
}

@AfterAll
void deregisterInstance() {
  embeddedAgent().deregister("yourcat", "yourcat-1");     // teardown；容忍 404/409
}
```

`registration(...)` 覆盖常见形态；需要 `managementUrl` 或 `attributes` 时直接构造
`InstanceRegistration`。（实例注册 REST 面已退役——`KailashInstanceFixtures` 的直连
JDBC helper 保留，服务不起 agent 的白盒引擎 IT。）

注册 endpoint 背后的真实基础设施是 IT 设施的事——第一方插件在 `src/it` 里用 Testcontainers
起一次性容器并注册其地址，这就是预期形态：**生产代码里的 driver 永不起容器；起容器的是测试层。**

要零容器先行，demo 的 `instance-mode` 展示了另一个方向：在测试里把你的 instanceless driver
翻成实例池 backed 形态，不起任何真实基础设施就能演练放置、容量、健康门控。

## 层级 4：黑盒 e2e { #level-4-black-box-e2e }

黑盒 e2e 套件对插件作者是可选设施（不进 Maven 构建）：除 hatchet 外的每个第一方插件都带一份，经纯 HTTP
驱动容器化的 kailash 栈。想在 IT 之上再加部署形态校验时照抄。

## 命令速查 { #command-cheat-sheet }

```bash
# 单测（driver + sdk 两模块）
./mvnw test -pl plugins/kailash-plugin-yourcat/kailash-plugin-yourcat-driver,plugins/kailash-plugin-yourcat/kailash-plugin-yourcat-sdk

# driver 契约 IT（层级 2——经 harness 直调 driver，无引擎）
./mvnw test-compile failsafe:integration-test -pl :kailash-plugin-yourcat-driver \
  -Dit.test=YourCatDriverContractIT failsafe:verify

# 引擎集成 smoke（层级 3——REST 全链；必须先 test-compile，failsafe 不重编译）
./mvnw test-compile failsafe:integration-test -pl plugins/kailash-plugin-yourcat/kailash-plugin-yourcat-driver \
  -Dit.test=YourSlotLifecycleIT failsafe:verify
```

IT 需要 `kailash-app`/`kailash-test` artifact（harness 还需要 `kailash-sdk` 的 test
jar）在本地 Maven 仓库——克隆后先对这几个模块跑一次
`./mvnw install -DskipTests`。
