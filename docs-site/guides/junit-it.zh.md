---
tags: [guide]
---

# JUnit 集成测试

本页讲怎么用 `kailash-client-java` 自带的两个 fixture 在 JUnit 5 集成测试里驱动 kailash：
`KailashSlotExtension`（声明式，大多数套件用这个）和 `KailashSlot`（手动，
`AutoCloseable`）。默认你已经装好 client——见 [Java](../clients/java.zh.md)。

## 声明式：`KailashSlotExtension` { #the-declarative-way-kailashslotextension }

一个 `@RegisterExtension` 字段就是全部 setup——extension 把 slot 生命周期挂进 JUnit
回调：

```java
import com.wxcount.kailash.client.test.KailashSlotExtension;
import com.wxcount.kailash.plugin.pg.PgSeedSpec;
import com.wxcount.kailash.plugin.pg.PgSlotSpec;
import java.util.List;
import org.junit.jupiter.api.extension.RegisterExtension;

class OrdersRepositoryIT {

  static PgSlotSpec spec() {
    PgSlotSpec spec = new PgSlotSpec(
        "orders",
        new PgSeedSpec(List.of(
            "CREATE TABLE orders (id INT PRIMARY KEY, status VARCHAR(20))",
            "INSERT INTO orders VALUES (1, 'open')")));
    spec.setCallerApp("orders-it");
    spec.setCallerRun("local");
    spec.setTimeoutSeconds(900);
    return spec;
  }

  @RegisterExtension
  static KailashSlotExtension kailash =
      KailashSlotExtension.forSpec("http://<your-host>:18080", spec(), "<user>", "<password>");

  // @BeforeAll: build your own JDBC / ES / ... client from kailash.endpoint(),
  // kailash.credentials() and kailash.resourceName() — the fixtures deliberately
  // do not construct business clients for you.
}
```

各回调依次做的事：

- `beforeAll`——acquire slot（含 provision：seed 在这一步灌入），随后立即 snapshot。
  这个快照就是每个测试方法起步的基线。
- `beforeEach`——把 slot 恢复回基线快照，无论前面的测试做了什么，每个方法看到的都是
  灌完种子的状态。
- `afterAll`——以 `forceDrop=true` 释放（底层 schema/index 等一并删掉）并关闭 HTTP
  client。

在你自己的 `@BeforeAll` 里用的访问器：`endpoint()`（集群 URL / JDBC URL）、
`resourceName()`（schema / index / tenant 名）、`credentials()`（username+password，
hatchet 是 token）、`managementUrl()`（仅 hatchet）、以及拿底层 `KailashSlot` fixture 的 `slot()`（fixture 自己的 `slot()` 才返回原始 DTO）。
其中 `endpoint()`、`credentials()`、`managementUrl()` 在 acquire 还没发生（一般是
`beforeAll`）之前返回 `null`。

两个刻意的变体：

- `forSpec(baseUrl, spec, false, user, password)`——acquire 时仍 snapshot，但跳过
  逐测试的 restore。给那些自己在 `@BeforeAll` 里制备整类共享 fixture 的套件。
- `forSpecWithoutSnapshot(baseUrl, spec, user, password)`——完全不 snapshot。给只需要
  endpoint 和生命周期的套件（比如测管理面本身的测试）。对这种 slot 调 `restore()` 会
  直接报错。

值得知道的行为：

- **失败会直接抛出来。** 服务端响应缺 `endpoint`/`snapshotId` 是 `AssertionError`；release
  失败会从 `afterAll` 抛出来。不会在背后吞掉或偷偷重试。
- **`@Nested` 内部类共享外层 slot。** static `@RegisterExtension` 会被嵌套测试类继承，
  extension 只在最外层容器结束时才 release——内部类永远不会撞上一个关了一半的
  client。
- **Spring `@DynamicPropertySource` 早于 `beforeAll` 执行。** 如果某个属性（比如
  数据源 URL）在容器刷新时就需要 slot endpoint，在 `@DynamicPropertySource` 方法里先调
  `kailash.acquireNow()`——它立即 acquire 且幂等，之后的 `beforeAll` 会跳过。

## 手动式：`KailashSlot` { #the-manual-way-kailashslot }

同样三步，手写——给不走 JUnit 回调、或把 fixture 放静态 holder 的套件：

```java
import com.wxcount.kailash.client.test.KailashSlot;

KailashSlot slot = KailashSlot.acquire(
    "http://<your-host>:18080", spec(), "<user>", "<password>");
try {
  // slot.endpoint(), slot.resourceName(), slot.credentials() ...
  slot.restore();   // roll back to the acquire-time snapshot
} finally {
  slot.close();     // release(forceDrop=true) + close the HTTP client
}
```

`KailashSlot.acquireWithoutSnapshot(...)` 对应 extension 的无快照路径；它的
`restore()` 按设计直接报错。

## TTL 怎么取 { #picking-the-ttl }

`timeoutSeconds` 必填，上限在服务端（`kailash.slot.max-timeout`，默认 1h）。按整个测试
类取，不要按单个方法取：Maven IT 类取 **900 秒**是稳妥缺省——远高于一个类的运行时长，
离上限又远。TTL 只是崩溃时的兜底；正常路径下真正把 slot 还回去的是 extension 的
`afterAll`（或你的 `finally`）。

## 接下来 { #whats-next }

同样的生命周期在 pytest 里的写法见 [pytest 夹具](pytest-fixtures.zh.md)；快照抓了
什么、配额怎么算，见 [Seed 与快照](seeds-and-snapshots.zh.md)。
