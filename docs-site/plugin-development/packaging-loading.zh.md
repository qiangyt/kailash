---
tags: [plugin-dev]
---

# 打包与挂载 { #packaging-loading }

你的 jar 怎么被治理和加载：sdk 版本 manifest、依赖与 shade 规范、`/plugins` 挂载、启动三阶段对账、重启才加载。jar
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
  <kailash.sdk.version>0.5.10</kailash.sdk.version>
</properties>

<Kailash-Sdk-Version>${kailash.sdk.version}</Kailash-Sdk-Version>
```

categories 端点把这个 manifest 值作为 `sdkVersion` 字段展示。

## thin jar 与依赖规则 { #thin-jars-and-dependency-rules }

插件 jar 是 **thin jar**——第三方运行时依赖经插件目录上 classpath（`LOADER_PATH`
整目录加载）。镜像里已有的 jar（`BOOT-INF/lib` 与 `/plugins-builtin`：engine/sdk/wxcount/spring/jackson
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
              <Kailash-Sdk-Version>${project.version}</Kailash-Sdk-Version>
            </manifestEntries>
          </transformer>

          <transformer implementation="org.apache.maven.plugins.shade.resource.ServicesResourceTransformer"/>
        </transformers>
      </configuration>
    </execution>
  </executions>
</plugin>
```

启动期守门：扫描 classpath 上同 artifact
多版本共存 → fail-fast（内置 `/plugins-builtin` 与第三方 `/plugins` 挂载目录都盖住）。

## 部署：挂载 `/plugins` { #deployment-mounting-plugins }

1. **打 jar**——`mvn package` 产出 sdk jar + driver jar（+ 插件专属 runtime 依赖 jar）。
2. **丢进插件目录**——全部放进 compose 文件旁的插件目录（目录需自建；自带栈里就是
   `e2e/stack/plugins/`；九个第一方插件已内置镜像
   `/plugins-builtin`，不与此目录混放）。
3. **解开挂载**——栈的 `docker-compose.yml` 内 kailash 服务的 `#- ./plugins:/plugins:ro`
   注释行解开（部署文件即配置；compose 把该目录只读挂到容器 `/plugins`；无 CLI 开关）。
4. **重启 kailash**——重启 compose 栈（down + up，见
   [Compose 栈参考](../administration/compose-stack.zh.md)）。`PropertiesLauncher` 经
   `LOADER_PATH=/plugins-builtin,/plugins`（内置在前）加载两个目录。
   **重启才加载——不支持热插拔、热卸载。**
5. **启用你的 category**——新 category 缺省即 **disabled**（`kailash.plugin.<cat>.enabled`
   基线缺省 `false`）：在 compose 文件里设 env 基线，或运行期经 enable 端点打开
   （[实例与开关](../administration/instances-and-enablement.zh.md)）。disabled
   期间 category 可见但 acquire 报 400。
6. **验证插件加载**——`GET /api/categories` 应列出你的 category（含 `supportedVersions`、`sdkVersion`、`enabled`
   字段）；出现即启动对账通过（见下）。
7. **注册实例**（instanceless category 跳过）——实例池 category 需至少一个健康实例才能服务 acquire：ROOT 凭证
   `PUT /api/categories/<cat>/instances/<name>`（body：endpoint/managementUrl/adminCredentials/capacity/version/attributes），栈外资源走同一个
   API。`GET /api/categories/<cat>/instances` 出现且 `healthy=true` 即就绪。

**不要**往 `/plugins-builtin` 上挂任何东西——docker 挂载会遮蔽镜像内置插件。

## 启动对账 { #startup-reconciliation }

全部单例就绪后、对外服务前，engine 跑三阶段对账；任一不过 → fail-fast 拒启动：

| 阶段 | 规则 | 后果 |
|---|---|---|
| 1 契约对账 | 撞号（两个 driver 或两个 SpecModule 同 id）/ 契约残缺（有 driver 无 SpecModule 报到单）/ 名实不符（`categoryId()` ≠ `@JsonTypeName`） | 拒启动 |
| 1（降级侧） | 有 SpecModule 报到单**但无** driver bean（如只挂了 sdk jar） | warn——category 保持可见但 acquire 报错 |
| 2 manifest 版本对账 | driver jar manifest `Kailash-Sdk-Version` 的 major ≠ engine 当前 sdk major | 拒启动 |
| 3 classpath 版本分歧检测 | 同 classpath 上同 artifact 多版本共存 | 拒启动 |

宽容路径（环境事实、非契约违例——warn 跳过，绝不吞错）：单个插件 jar 缺 manifest 条目时跳过该插件。

设计哲学——**早发现、不静默兜底**：契约残缺、版本分歧、撞号都在启动期显性拒绝，而非运行期才暴露。把「启动即绿」当作交付门槛：`GET /api/categories`
列出你的 category = 全部对账通过；拒启动时会点名命中的具体规则。
