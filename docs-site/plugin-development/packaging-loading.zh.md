---
tags: [plugin-dev]
---

# 打包与挂载 { #packaging-loading }

你的 jar 怎么被治理和加载：sdk 版本 manifest、依赖与 shade 规范、`/plugins` 挂载、启动对账、重启才加载。jar
里装什么见 [插件解剖](anatomy.zh.md) 与 [SPI 契约](spi-contract.zh.md)。

## manifest：`Kailash-Sdk-Version` { #the-manifest-kailash-sdk-version }

每个插件 jar 的 `META-INF/MANIFEST.MF` 必须标注**编译期 kailash-sdk 版本**。engine 启动期读取它，
**major** 版本不一致 → 拒启动——防「插件编译针对 sdk 1.x、跑在 2.x engine
上」的二义性。

第一方仓在根 pom 的 `pluginManagement` 统一注入一次：

```xml
<plugin>
  <groupId>org.apache.maven.plugins</groupId>
  <artifactId>maven-jar-plugin</artifactId>
  <configuration>
    <archive>
      <manifestEntries>
        <Kailash-Sdk-Version>${project.version}</Kailash-Sdk-Version>
      </manifestEntries>
    </archive>
  </configuration>
</plugin>
```

版本语义：第一方 reactor 内 sdk 与 driver 子模块同版本，所以 driver 的 `${project.version}` 就是「编译期
kailash-sdk 版本」。**第三方 reactor 有自己的项目版本**——不要照抄 `${project.version}`；声明你依赖的
sdk 版本属性、用属性注入：

```xml
<properties>
  <kailash.sdk.version>X.Y.Z</kailash.sdk.version>
</properties>

<Kailash-Sdk-Version>${kailash.sdk.version}</Kailash-Sdk-Version>
```

categories 端点把这个 manifest 值作为 `sdkVersion` 字段展示。

## thin jar 与依赖规则 { #thin-jars-and-dependency-rules }

插件 jar 是 **thin jar**——第三方运行时依赖经插件目录上 classpath（`LOADER_PATH`
整目录加载）。agent 镜像里已有的 jar（`BOOT-INF/lib`：sdk/wxcount/spring/jackson
等）按文件名去重——**不要重复打包**。

- **与 kailash 同源的依赖**（spring/jackson/wxcount 等）：用 `provided` scope，或从 `kailash-sdk`
  传递——镜像已提供。
- **插件专属的第三方库**（如你的私有 SDK 客户端）：作为 runtime 依赖，把它们的 jar 和你的 sdk/driver jar
  一起放进挂载的插件目录——整目录上 classpath。

### 版本冲突：shade relocation { #version-conflicts-shade-relocation }

私有依赖若与镜像内某库**同 artifact 不同版本**，会在同一 classpath 上冲突——启动期冲突检测器会拒启动
（[阶段 3](#startup-reconciliation)）。正道出口是 `maven-shade-plugin` **relocation**：把私有依赖藏进你自己的命名空间（不同包名 =
不同 artifact）：

```xml
<plugin>
  <groupId>org.apache.maven.plugins</groupId>
  <artifactId>maven-shade-plugin</artifactId>
  <executions>
    <execution>
      <phase>package</phase>
      <goals><goal>shade</goal></goals>
      <configuration>
        <relocations>
          <relocation>
            <pattern>com.conflicting.lib</pattern>
            <shadedPattern>com.example.yourplugin.shaded.com.conflicting.lib</shadedPattern>
          </relocation>
        </relocations>

        <transformers>
          <transformer implementation="org.apache.maven.plugins.shade.resource.ManifestResourceTransformer">
            <manifestEntries>
              <Kailash-Sdk-Version>${kailash.sdk.version}</Kailash-Sdk-Version>
            </manifestEntries>
          </transformer>

          <transformer implementation="org.apache.maven.plugins.shade.resource.ServicesResourceTransformer"/>
        </transformers>
      </configuration>
    </execution>
  </executions>
</plugin>
```

启动期守门：engine 侧扫描 classpath 上同 artifact
多版本共存 → fail-fast（`KailashSpecRegistrar.conflictDetect` 扫的是 engine classpath，含 `/plugins` 挂载目录）。

## 部署：挂载 `/plugins` { #deployment-mounting-plugins }

一个插件的两半在**两个不同的 JVM** 里被发现，所以 jar 要送到两条 classpath：

| 宿主 | 需要的 jar | 原因 |
| --- | --- | --- |
| engine（`kailash` 服务，kailash-app 镜像） | **sdk jar** | spec 发现在 engine JVM 里：`SpecModuleRegistry` 用 `ServiceLoader` 加载 `SpecModule`（`META-INF/services/com.wxcount.kailash.sdk.spi.SpecModule`），`KailashSpecRegistrar` 基于这份报到做撞号对账 + Jackson 子类型注册。engine classpath 上没有 sdk jar，控制面就不认识你的 category。 |
| agent（`kailash-agent` 服务） | **driver jar**（+ 它依赖的 sdk jar） | driver 在 agent 里执行（`AgentDriverRegistry` 收集 driver bean；`AgentSpecModules` 在 agent 侧跑同款 ServiceLoader spec 发现供 acquire 路由用）。十一个第一方 driver 是 agent fat jar 的 compile 依赖（`AgentDriverConfiguration` 显式装配）。 |
| embedded（一体式组合镜像） | **两者都要** | 组合镜像以 app 镜像为基底、内嵌 agent 与引擎同 JVM——两条发现路径共用同一 classpath 和同一个 `/plugins` 目录。 |

1. **打 jar**——`mvn package` 产出 sdk jar + driver jar（+ 插件专属 runtime 依赖 jar）。
2. **建插件目录**——compose 文件旁建一个目录（例如 `plugins/`），按上表放入你的拓扑所需的 jar。
3. **挂载**——在栈的 `docker-compose.yml` 里，把目录只读挂到所需服务的 `/plugins`（compose 文件用注释行
   标出了 agent 侧的挂载位）：

   ```yaml
   services:
     kailash:                    # engine——spec 发现（sdk jar）
       volumes:
         #- ./plugins:/plugins:ro
     kailash-agent:              # agent——driver 执行（driver jar）
       volumes:
         #- ./plugins:/plugins:ro
   ```

   各镜像的加载机制：**kailash-app 镜像**自带 Spring Boot `PropertiesLauncher` 且 Dockerfile 已设
   `LOADER_PATH=/plugins`——engine 挂载开箱即用。**embedded 组合镜像** `FROM` app 镜像构建，继承同款
   `/plugins` 加载路径、一个挂载点同时装两份 jar。**kailash-agent 镜像**把第一方 driver 打进自己的 fat jar
   （`BOOT-INF/lib`）；它的 compose 文件带同款 `./plugins` 注释行、即第三方 driver jar 的指定挂载位。
   **重启才加载——不支持热插拔、热卸载。**
4. **重启 kailash**——重启 compose 栈（down + up，见
   [Compose 栈参考](../administration/compose-stack.zh.md)）。
5. **启用你的 category**——新 category 缺省即 **disabled**（`kailash.plugin.<cat>.enabled`
   基线缺省 `false`）：在 compose 文件里设 env 基线，或运行期经 enable 端点打开
   （[实例与开关](../administration/instances-and-enablement.zh.md)）。disabled
   期间 category 可见但 acquire 报 400。
6. **验证插件加载**——`GET /api/categories` 应列出你的 category（含 `supportedVersions`、`sdkVersion`、`enabled`
   字段）；出现即启动对账通过（见下）。
7. **申报实例**——每个 category 都需至少一个健康申报实例才能服务 acquire（没有 instanceless 路径、也没有
   注册 REST）：把实例加进 agent 的 `agent.yml`
   （name/category/version/endpoint/admin 凭证/capacity——schema 见
   [实例与开关](../administration/instances-and-enablement.zh.md)），重启 agent，由它的 register 上报。
   `GET /api/categories/<cat>/instances` 出现且 `healthy=true` 即就绪。

## 启动对账 { #startup-reconciliation }

全部单例就绪后、对外服务前，各进程跑各自的对账；任一不过 → fail-fast 拒启动。引擎镜像去
driver 后，检查按宿主拆分：

| 宿主 | 规则 | 后果 |
|---|---|---|
| engine——spec 报到撞号 | 两个 spec 报到（sdk jar）声明同 category id | 拒启动 |
| engine——classpath 版本分歧 | engine classpath 上同 artifact 多版本共存 | 拒启动 |
| agent——driver 撞号 | 两个 driver bean 注册同一 `categoryId()` | 拒启动 |
| agent——spec/driver 一致性 | 有 spec 报到但本地无 driver bean（如只挂了 sdk jar） | agent 不带版本清单申报实例；该 category 的操作报明确错误 |

engine↔agent 的 sdk 一致性是发版纪律而非运行期检查：两镜像同仓同版本构建，配对升级是运维规则
（升级控制面前先停 agent、升完再起新 agent）。

设计哲学——**早发现、不静默兜底**：契约残缺、版本分歧、撞号都在启动期显性拒绝，而非运行期才暴露。把「启动即绿」当作交付门槛：`GET /api/categories`
列出你的 category = 全部对账通过；拒启动时会点名命中的具体规则。
