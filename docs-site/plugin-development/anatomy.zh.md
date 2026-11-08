---
tags: [plugin-dev]
---

# 插件解剖 { #anatomy }

kailash 插件**是什么**：一对同进程 jar（契约 jar + 运行时 jar），教会 engine 一种新的 infra
category，kailash core 零改动。本页讲交付物与模块布局；要写的代码见
[SPI 契约](spi-contract.zh.md)，jar 怎么进运行中的 server 见
[打包与挂载](packaging-loading.zh.md)。

kailash 的插件是**同进程 jar 插件**——第三方插件 jar 挂载到容器的 `/plugins` 目录（九个第一方插件已内置镜像
`/plugins-builtin`），两个目录经 Spring Boot `PropertiesLauncher`
（`LOADER_PATH=/plugins-builtin,/plugins`，内置在前）加载到同一 classpath。新增一种 category =
新增一对 jar——engine 只经两个标准注册文件发现插件，**kailash core（engine/app）零改动**。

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
不自起、不管理容器：基础设施实例由部署侧注册进池，运行期按名解析
（[实例池与放置](../concepts/instances-placement.zh.md)）。

## 零 core diff 为什么成立 { #why-zero-core-diff-works }

engine 只经两个通道发现你的插件，都是标准 Java / Spring 发现机制——没有任何 engine
代码按名字认识某个插件：

1. **`SpecModule` 报到单**——engine 经 `java.util.ServiceLoader` 从 sdk jar 的
   `META-INF/services/...` 文件发现。它把你的 spec 类注册进 JSON mapper，并喂给启动期契约对账。
2. **driver bean**——经 Spring Boot auto-configuration 从 driver jar 的
   `AutoConfiguration.imports` 文件装配。engine 的收集器注入 `List<SlotDriver>`
   收集 classpath 上全部 driver bean。

其余一切——版本治理、撞号检测、契约校验——都是 engine 对发现结果跑的对账
（[启动对账](packaging-loading.zh.md#startup-reconciliation)）。两个文件齐全且一致，插件加载；不齐，server
拒启动而非静默降级。

第一方插件的同款双 jar 在构建期收进镜像（`/plugins-builtin`），自带栈无需运行期挂载。第三方走
`/plugins` 挂载——两个目录同在一条 classpath 上，engine 视角无差别。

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

- **`kailash-plugin-demo`**——instanceless 最小模板：内存状态机、零容器、`requiresInstances()`
  覆写 `false`、endpoint 自写。写新插件从它起步；同时兼任 engine 通用生命周期的零容器回归测试载体
  （[Demo](../categories/demo.zh.md)）。
- **`kailash-plugin-pg` / `kailash-plugin-es`**——完整实例池范式：`InstanceHandle`
  为键的客户端缓存、凭证组、权限级隔离、`supportedVersions()` 与协议级健康探测
  （[PostgreSQL](../categories/postgresql.zh.md)、[Elasticsearch](../categories/elasticsearch.zh.md)）。
