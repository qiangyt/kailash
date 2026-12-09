---
tags: [plugin-dev]
---

# 插件解剖 { #anatomy }

kailash 插件**是什么**：一对同进程 jar（契约 jar + 运行时 jar），教会 engine 一种新的 infra
category，kailash core 零改动。本页讲交付物与模块布局；要写的代码见
[SPI 契约](spi-contract.zh.md)，jar 怎么进运行中的 server 见
[打包与挂载](packaging-loading.zh.md)。

kailash 的插件是**同进程 jar 插件**——插件 jar 挂载到 agent 的 `/plugins` 目录（十一个第一方插件随
`kailash-agent` 镜像分发），目录经 Spring Boot `PropertiesLauncher`
（`LOADER_PATH=/plugins`）加载到 agent 的 classpath。新增一种 category =
新增一对 jar——agent 只经两个标准注册文件发现插件，**kailash core（engine/app）零改动**。引擎镜像本身
**不含 driver**（agent-only 拓扑，C2 Task 6a）：只保留 sdk 契约（spec 反序列化 + category 元信息），slot
执行全部路由到 agent。

!!! note "权威参照"

    本节是契约级指南。第一方插件是最权威的参考实现——尤其是
    [`kailash-plugin-demo`](https://github.com/qiangyt/kailash/tree/main/plugins/kailash-plugin-demo)（零容器最小模板），本组页面所有代码块都以它为蓝本。

## 交付物：两个 jar { #the-deliverable-two-jars }

一个插件 = 一个 Maven 聚合模块 + 两个嵌套子模块，产出两个 jar（与所有第一方插件同构）：

```text
your-plugin/                              # 聚合 pom（packaging=pom，不产 jar）
├── pom.xml                               # modules = sdk + driver
├── your-plugin-sdk/                      # 契约 jar：DTO + SpecModule 报到单（sdk jar 里声明 spec 类与翻译入口的注册文件，经 ServiceLoader 发现）
│   └── src/main/
│       ├── java/.../YourSlotSpec.java        # @JsonTypeName("yourcat") extends SlotSpec
│       ├── java/.../YourSeedSpec.java        # @JsonTypeName("yourcat") extends SeedSpec
│       ├── java/.../YourSpecModule.java      # implements SpecModule（+ 翻译器）
│       └── resources/META-INF/services/
│           └── com.wxcount.kailash.sdk.spi.SpecModule
└── your-plugin-driver/                   # 运行时 jar：SlotDriver 实现 + 装配
    └── src/main/
        ├── java/.../driver/YourSlotDriver.java
        ├── java/.../driver/YourPluginAutoConfiguration.java
        └── resources/META-INF/spring/
            └── org.springframework.boot.autoconfigure.AutoConfiguration.imports
```

**sdk jar——契约。** `SlotSpec`/`SeedSpec` 子类（各自带 `@JsonTypeName` 鉴别名）、把 spec 类登记给
engine 的 `SpecModule` 报到单、以及 engine 调用 driver 前执行的 spec 翻译器。只依赖
`kailash-sdk`。server 之外的消费方——generated client、集成测试——引 sdk jar
来写对 `spec.category`，见 [spec 与凭证](../concepts/specs-credentials.zh.md)。

**driver jar——运行时。** `SlotDriver` 实现 + 把它暴露成 bean 的 Spring
auto-configuration。依赖 sdk jar、你的基础设施客户端库、engine——engine
依赖编译期只是名字字符串守卫，实际以 `test` scope 引入（见
[Spring 装配](spi-contract.zh.md#spring-wiring)）。

两个 jar 丢进 `/plugins` 即被加载——插件 jar 里没有别的东西。driver
不自起、不管理容器：基础设施实例由部署侧在归属 agent 的 `agent.yml` 里申报，运行期按名解析
（[实例池与放置](../concepts/instances-placement.zh.md)）。

## 零 core diff 为什么成立 { #why-zero-core-diff-works }

发现机制只有两个通道，都是标准 Java / Spring 机制——没有任何核心代码按名字认识某个插件：

1. **`SpecModule` 报到单**——经 `java.util.ServiceLoader` 从 sdk jar 的
   `META-INF/services/...` 文件发现，**engine** 消费（spec 反序列化、category 存在性、字段内省）——引擎镜像不装
   driver，category 对控制面仍可见靠的就是它。
2. **driver bean**——经 Spring Boot auto-configuration 从 driver jar 的
   `AutoConfiguration.imports` 文件装配。**agent 的**注册表注入 `List<SlotDriver>`
   收集自己 classpath 上全部 driver bean。

其余一切——撞号检测、一致性校验——都是各宿主对自己发现结果跑的对账
（[启动对账](packaging-loading.zh.md#startup-reconciliation)）。两个文件齐全且一致，插件加载；不齐，进程
拒启动而非静默降级。

第一方插件的同款双 jar 在构建期打进 `kailash-agent` 镜像，自带栈无需运行期挂载。第三方走
agent 的 `/plugins` 挂载——同在一条 classpath 上，agent 的 driver 注册表视角无差别。

## 包与命名约定 { #package-and-naming-conventions }

照第一方布局来，读者能用同一套导航方式读任何插件：

- 聚合 artifact `kailash-plugin-<cat>`，子模块 `kailash-plugin-<cat>-sdk` 与
  `kailash-plugin-<cat>-driver`。
- sdk 类放 `com.wxcount.kailash.plugin.<cat>` 包；driver 类放
  `com.wxcount.kailash.plugin.<cat>.driver` 包。
- `categoryId()`（driver）与 `@JsonTypeName`（DTO）用同一个 category 字符串，如
  `"postgresql"`、`"yourcat"`。
- sdk 与 driver 子模块共用 reactor 版本号，它同时就是 jar manifest 里申报的
  `kailash-sdk` 契约版本（[manifest](packaging-loading.zh.md#the-manifest-kailash-sdk-version)）。

## 参考实现 { #reference-implementations }

- **`kailash-plugin-demo`**——最小模板：内存状态机、零容器、connection 自写（demo 无网络资源，
  即基础字段全 null 的子类）。driver 经 `kailash.plugin.demo.instance-mode` 开关保留 instanceless 形态
  （缺省关），但 agent-only 拓扑下引擎对一切 acquire 都做注册实例放置——部署形态开 instance-mode 并在
  agent 的 `agent.yml` 里申报一个 demo 实例（full 参考栈申报 `demo-1`；[Demo](../categories/demo.zh.md)）。
- **`kailash-plugin-pg` / `kailash-plugin-es`**——完整实例池范式：`InstanceHandle`
  为键的客户端缓存、凭证组、权限级隔离、`supportedVersions()` 与协议级健康探测
  （[PostgreSQL](../categories/postgresql.zh.md)、[Elasticsearch](../categories/elasticsearch.zh.md)）。
