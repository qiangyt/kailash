---
tags: [plugin-dev]
---

# Packaging & Loading

How your jars are governed and loaded: the sdk-version manifest, dependency
and shading rules, the `/plugins` mount, the three-phase startup
reconciliation, and the restart-only loading rule. What goes *in* the jars is
[Anatomy](anatomy.md) and the [SPI Contract](spi-contract.md).

## The manifest: `Kailash-Sdk-Version`

Every plugin jar's `META-INF/MANIFEST.MF` must declare **the kailash-sdk
version the plugin was compiled against**. The engine reads it at startup and
refuses to start on a different **major** version
— preventing the ambiguity of "a plugin compiled against sdk 1.x running on a
2.x engine".

The first-party repository injects it once, in the root pom's
`pluginManagement`:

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

Version semantics: in the first-party reactor the sdk and driver submodules
share one version, so the driver's `${project.version}` *is* "the kailash-sdk
version compiled against". **A third-party reactor has its own project
version** — do not copy `${project.version}` verbatim; declare the sdk
version you depend on and use that property instead:

```xml
<properties>
  <kailash.sdk.version>0.5.10</kailash.sdk.version>
</properties>

<Kailash-Sdk-Version>${kailash.sdk.version}</Kailash-Sdk-Version>
```

The categories endpoint surfaces this manifest value as the
`sdkVersion` field.

## Thin jars and dependency rules

A plugin jar is a **thin jar** — its third-party runtime dependencies reach the
classpath through the plugin directories (`LOADER_PATH` loads whole
directories). Jars already present in the image (`BOOT-INF/lib` and
`/plugins-builtin`: engine/sdk/wxcount/spring/jackson, ...) are deduplicated by
file name — **do not package them again**.

- **Dependencies shared with kailash** (spring/jackson/wxcount/...): use
  `provided` scope, or get them transitively from `kailash-sdk` — the image
  already provides them.
- **Plugin-specific third-party libraries** (e.g. your private SDK client):
  make them runtime dependencies and place their jars into the mounted plugin
  directory next to your sdk/driver jars — the whole directory lands on the
  classpath.

### Version conflicts: shade relocation

If a private dependency shares an artifact with a library inside the image at a
**different version**, the two conflict on the same classpath — and the startup
conflict detector will refuse to boot
([phase 3](#startup-reconciliation)). The legitimate escape hatch is
`maven-shade-plugin` **relocation**: hide the private dependency inside your own
namespace (a different package name = a different artifact):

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

A startup gate enforces the rule: a classpath
scan looks for the same artifact at
multiple versions → fail-fast (this covers both `/plugins-builtin` and the
third-party `/plugins` mount).

## Deployment: mounting `/plugins`

1. **Build the jars** — `mvn package` produces the sdk jar + driver jar (+
   any plugin-specific runtime dependency jars).
2. **Drop them into the plugin directory** — put all of them into a plugin
   directory next to the compose file (create it; in the bundled stack that is
   `e2e/stack/plugins/`; the nine
   first-party plugins are built into the image at `/plugins-builtin` and do
   not mix with it).
3. **Uncomment the mount** — in the stack's `docker-compose.yml`, uncomment
   `#- ./plugins:/plugins:ro` on the kailash service (the deployment file is
   the configuration; compose mounts the directory read-only at the
   container's `/plugins`; there is no CLI flag).
4. **Restart kailash** — restart the compose stack (down + up, see the
   [Compose Stack Reference](../administration/compose-stack.md)).
   `PropertiesLauncher` loads both directories via
   `LOADER_PATH=/plugins-builtin,/plugins` (built-ins first).
   **Plugins load on restart — no hot reload, no hot unload.**
5. **Enable your category** — new categories start **disabled** (the
   `kailash.plugin.<cat>.enabled` baseline defaults to `false`): set the env
   baseline in your compose file or flip it at runtime via the enable endpoint
   ([Instances & Enablement](../administration/instances-and-enablement.md)).
   While disabled the category is visible but acquire answers 400.
6. **Verify the plugin loaded** — `GET /api/categories` lists your category
   with its `supportedVersions`, `sdkVersion`, and `enabled` fields; presence
   means the startup reconciliation passed (below).
7. **Register instances** (skip for instanceless categories) — a pool-backed
   category needs at least one healthy instance before it can serve acquires:
   `PUT /api/categories/<cat>/instances/<name>` with ROOT credentials (body:
   endpoint/managementUrl/adminCredentials/capacity/version/attributes), or
   the same API for resources outside the stack. Ready when the
   instance shows up under `GET /api/categories/<cat>/instances` with
   `healthy=true`.

Do **not** mount anything over `/plugins-builtin` — a docker mount would shadow
the built-in plugins inside the image.

## Startup reconciliation

After all singletons are ready and before serving traffic, the engine runs a
three-phase reconciliation; any failure → fail-fast, refusing to start:

| Phase | Rule | Outcome |
|---|---|---|
| 1 contract reconciliation | duplicate category id (two drivers, or two SpecModules, with the same id) / broken contract (a driver without a SpecModule report) / name mismatch (`categoryId()` ≠ `@JsonTypeName`) | refuses to start |
| 1 (degraded side) | a SpecModule registered **without** a driver bean (e.g. only the sdk jar was mounted) | warn — the category stays visible but acquire fails |
| 2 manifest version reconciliation | driver jar manifest `Kailash-Sdk-Version` major ≠ engine's current sdk major | refuses to start |
| 3 classpath version conflict detection | the same artifact at multiple versions on the same classpath | refuses to start |

Tolerance paths (environment facts, not contract violations — warn and skip,
never hide): the version check skips a plugin jar that carries no manifest
entry (warn, not refuse).

Design philosophy — **early discovery, no fallback**: broken contracts, version
skews, and duplicate ids are all rejected explicitly at startup rather than
surfacing at runtime. Treat "green at startup" as your delivery gate: your
category listed by `GET /api/categories` means every reconciliation passed; a
refusal to boot names the exact rule that caught the problem.
