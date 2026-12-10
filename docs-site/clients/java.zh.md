---
tags: [client]
---

# Java

Java client 面向「在代码里 acquire slot 的 JVM 测试套件」：包里是生成的 api 类（每个端点组一个，委托给一个小传输层）外加 JUnit 5 设施——在集成测试里管好 acquire / restore / release 生命周期。与其他 client 不同，model 不是生成的——api 类直接复用 `kailash-sdk` 的 DTO，具体 slot spec 来自各 category 的插件 sdk artifact。

## 安装 { #installation }

Maven 坐标以 client README 的表述为准：

```xml
<dependency>
    <groupId>com.wxcount</groupId>
    <artifactId>kailash-client-java</artifactId>
    <version>X.Y.Z</version>
</dependency>

<dependency>
    <groupId>com.wxcount</groupId>
    <artifactId>kailash-plugin-redis-sdk</artifactId>
    <version>X.Y.Z</version>
</dependency>
```

redis 一族每个 category 一个 sdk artifact——`kailash-plugin-redis-sdk`
（`RedisSlotSpec`，`com.wxcount.kailash.plugin.redis`）、`kailash-plugin-redis-pinned-sdk`
（`RedisPinnedSlotSpec`，`com.wxcount.kailash.plugin.redispinned`）与
`kailash-plugin-redis-ns-sdk`（`RedisNsSlotSpec`，
`com.wxcount.kailash.plugin.redisns`）——按你要 acquire 的 category 选配。

client 版本跟随 kailash 发版版本——用与你服务器一致的那个版本。artifact 发布在公共
Maven 仓库：你的构建需要的仓库配置、以及 Pages 与 Maven Central 的版本差异，
见 [Maven 仓库](maven-repository.md)。

## 最小例子 { #minimal-example }

acquire 一个 `redis` slot、打印连接 URL、在 `finally` 里 release（这种形态会把底层资源一起清掉）：

```java
import com.wxcount.common.rest.ApiClient;
import com.wxcount.kailash.client.KailashApiClient;
import com.wxcount.kailash.client.api.SlotControllerApi;
import com.wxcount.kailash.plugin.redis.RedisSlotSpec;
import com.wxcount.kailash.sdk.dto.AcquireRequest;
import com.wxcount.kailash.sdk.dto.Slot;
import com.wxcount.kailash.sdk.dto.WhenFull;

ApiClient apiClient = KailashApiClient.builder()
    .baseUrl("http://<your-host>:48080")
    .basicAuth("<user>", "<password>")
    .build();
SlotControllerApi slots = new SlotControllerApi(apiClient);

RedisSlotSpec spec = new RedisSlotSpec(null);
spec.setCallerApp("my-app");
spec.setCallerRun("run-1");
spec.setTimeoutSeconds(600);

Slot slot = slots.acquire(
    new AcquireRequest(spec, null, WhenFull.FAIL_FAST, null, "run-1:redis-main"));
try {
    System.out.println(slot.slotId() + " -> " + slot.urls().get("redis"));
} finally {
    slots.release(slot.slotId());
}
```

具体 spec 类是普通 DTO：构造器收 category 专属字段，基类字段用上面的 setter——比如 `PgSlotSpec` 的 `schemaSuffix` 走构造器。各 category 的 spec 形态见 [Categories 章](../categories/redis.zh.md)。

`AcquireRequest` 是 record，第 5 个组件是可选的 `idempotencyKey`（更短的 1/2/3/4 参构造器把它置 null）：你的键绑定的 slot 还活着时，同键 + 原样 spec 重发返回既有 slot，不会建第二个。一次获取一个键；语义与用法见[幂等 acquire](../concepts/slots-lifecycle.zh.md#idempotent-acquire)。

`KailashApiClient.builder()` 是默认入口：它预挂了注册 `Slot.connection` 多态子类的 serializer（各 category 的 connection 类住在对应插件 sdk 里）。裸 `ApiClient.builder()`——wxcount-common 的通用传输层——不知道这些子类，遇到携带 `connection` 的 payload 就抛 `InvalidTypeIdException`，所以别那样构造 client。classpath 上一个插件 sdk 都没有时，挂上的 serializer 平滑退化：`connection` 读回来是 `null`（connection 重塑前的旧形态），不抛。

## 生成的 api 与测试设施 { #generated-apis-and-the-test-fixtures }

生成层是每个端点组一个 api 类——`SlotControllerApi`、`SnapshotControllerApi`、`CategoryControllerApi`、`InstanceControllerApi`、`AuthControllerApi`、`UserControllerApi` 等——都构造在共享的 `ApiClient` 传输层之上。

在此之上，两个手写的 JUnit 5 fixture 替集成测试管 slot 生命周期：

- `KailashSlot`（手动，`AutoCloseable`）——一次调用完成 acquire + 建快照；`restore()` 把 slot 回滚到该快照（每个 test 前）；`close()` 释放。
- `KailashSlotExtension`（声明式）——同一套生命周期挂进 JUnit 回调，测试类只需声明：

```java
@RegisterExtension
static KailashSlotExtension kailash =
    KailashSlotExtension.forSpec("http://<your-host>:48080", spec, "<user>", "<password>");
```

`beforeAll` acquire + 建快照，`beforeEach` restore，`afterAll` release。只需要端点、不需要快照/restore 的套件用 `forSpecWithoutSnapshot`。

## 认证 { #authentication }

所有 `/api/*` 端点都要认证（Basic 或 Bearer）：

- `KailashApiClient.builder().basicAuth(username, password)` 每请求带 HTTP Basic。
- `new AuthControllerApi(apiClient).login(new LoginRequest(username, password))` 换 Bearer token（服务端 TTL 12h）——用 `KailashApiClient.builder().bearerToken(token)` 应用；`logout()` 吊销。

完整模型——ROOT/USER/AGENT 三级角色、slot ownership、external 认证模式——见[认证与归属](../concepts/auth-ownership.zh.md)。

## 错误与超时 { #errors-and-timeouts }

4xx/5xx 响应被映射成异常类型（`UnauthorizedException`、`ForbiddenException` 等），携带 `RemoteErrorCode`（code、messageKey、httpStatus）：catch `BaseException` 后读 `getErrorCode().messageKey()` 做分支或 i18n——与其他 client 归一出的 `status` / `message` / `messageKey` 三个字段相同。

传输层默认超时 10 秒（wxcount-common 的 `ApiClient.DEFAULT_TIMEOUT`）；可用
`KailashApiClient.builder().timeout(...)` 覆盖。client 不会自动重试。
