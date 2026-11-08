---
tags: [plugin-dev]
---

# 测试你的插件 { #testing-your-plugin }

两个层级测插件：driver 类的普通单测，以及经 `kailash-test` fixture 设施起真 engine + 你的插件的完整 REST
集成测试（integration test，下文简称 IT）。运行中的 `demo` 插件是要照抄的参照套件——它的 IT 源码在
`plugins/kailash-plugin-demo/kailash-plugin-demo-driver/src/it/java`（sdk 的 spec/mapper 测试在其旁）。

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
永不依赖 engine，只承载 fixture。

## 层级 1：driver 单测 { #level-1-driver-unit-tests }

driver 是普通类——直接 new。两个 engine 协作者用 sdk 的内存实现和你自己的 catalog：

- `InstanceCatalog`——Mockito mock，或一个返回你测试构造的 `InstanceHandle` 的固定句柄小实现。
- `CredentialGroupStore`——`new InMemoryCredentialGroupStore()`。

demo 插件的 `DemoSlotDriverTest`（driver）与 sdk 模块测试
（`DemoSlotSpecJsonTest`——`@JsonTypeName` 经 mapper 的序列化往返——加 spec/module 测试）是各自形态的最小正确示范。

## 层级 2：`kailash-test` 的 REST 集成测试 { #level-2-rest-integration-tests-with-kailash-test }

继承 `AbstractKailashRestIT`——它把**完整 engine 起在随机端口上并自动发现你的插件**（与生产同一套
classpath auto-configuration），注入 `TestRestTemplate`，并用 SQLite meta DB 做隔离。底层是一个
Spring Boot 测试上下文：要无 HTTP server 的 engine context
（`webEnvironment = NONE`——driver 级 context）时，非 REST 入口直接起 engine；REST
基类在其上加了 server、认证客户端与 meta DB 例行清理。

生命周期 IT 写出来就是 demo 的 `DemoSlotLifecycleIT` 那个样子：

```java
class YourSlotLifecycleIT extends AbstractKailashRestIT {

  @Test
  void fullLifecycle() {
    YourSlotSpec spec = new YourSlotSpec(/* ... */);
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

照 demo driver 的 `src/it/java` 套件搭你自己的——它覆盖了插件该钉住的行为面：

- 全生命周期（acquire → probe → snapshot → restore → release）与 release
  语义（释放后 slot 不存在：probe 返回 404）；
- 并发（并行 acquire、同名资源竞争）；
- ownership 隔离（别的用户看不见也动不了你的 slot）；
- TTL 清理（过期 slot 被回收）；
- 热切换（有活跃 slot 时 disable → 409；enable → acquire 恢复）；
- spec 列冲刷（带多余 JSON 字段的 spec 经 meta DB 往返不泄漏）。

## 实例池型插件：测试里注册实例 { #instance-backed-plugins-registering-instances-in-tests }

实例池型插件在 `acquire` 前需要已注册实例。用 `KailashInstanceFixtures`——ROOT
注册端点上的纯 HTTP helper——放在 `@BeforeEach` 里（幂等 upsert；`resetMetaDb()` 不清
实例注册，固定名重注册永远不会触发活跃 slot 409）：

```java
@BeforeEach
void registerInstance() {
  KailashInstanceFixtures.register(
      rootRest(), "yourcat", "yourcat-1",
      KailashInstanceFixtures.registration(
          "16.4",                                         // version（须匹配 supportedVersions()）
          "jdbc:postgresql://localhost:5432/warehouse",   // endpoint
          new SlotCredentials("admin", "<admin-password>", null),
          20));                                           // capacity（≤ maxCapacity()）
}
```

`registration(...)` 覆盖常见形态；需要 `managementUrl` 或 `attributes` 时直接构造
`InstanceRegistration`。

注册 endpoint 背后的真实基础设施是 IT 设施的事——第一方插件在 `src/it` 里用 Testcontainers
起一次性容器并注册其地址，这就是预期形态：**生产代码里的 driver 永不起容器；起容器的是测试层。**

要零容器先行，demo 的 `instance-mode` 展示了另一个方向：在测试里把你的 instanceless driver
翻成实例池 backed 形态，不起任何真实基础设施就能演练放置、容量、健康门控。

## 层级 3：黑盒 e2e { #level-3-black-box-e2e }

黑盒 e2e 套件对插件作者是可选设施（不进 Maven 构建）：除 hatchet 外的每个第一方插件都带一份，经纯 HTTP
驱动容器化的 kailash 栈。想在 IT 之上再加部署形态校验时照抄。

## 命令速查 { #command-cheat-sheet }

```bash
# 单测（driver + sdk 两模块）
./mvnw test -pl plugins/kailash-plugin-yourcat/kailash-plugin-yourcat-driver,plugins/kailash-plugin-yourcat/kailash-plugin-yourcat-sdk

# 集成测试（必须先 test-compile——failsafe 不重编译）
./mvnw test-compile failsafe:integration-test -pl plugins/kailash-plugin-yourcat/kailash-plugin-yourcat-driver \
  -Dit.test=YourSlotLifecycleIT failsafe:verify
```

IT 需要 `kailash-app`/`kailash-test` artifact 在本地 Maven 仓库——克隆后先对这几个模块跑一次
`./mvnw install -DskipTests`。
