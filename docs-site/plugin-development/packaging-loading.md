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
classpath through the plugin directory (`LOADER_PATH` loads the whole
directory). Jars already present in the agent image (`BOOT-INF/lib`:
sdk/wxcount/spring/jackson, ...) are deduplicated by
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
multiple versions → fail-fast (this covers the `/plugins` mount on the agent).

## Deployment: mounting `/plugins`

1. **Build the jars** — `mvn package` produces the sdk jar + driver jar (+
   any plugin-specific runtime dependency jars).
2. **Drop them into the plugin directory** — put all of them into a plugin
   directory next to the compose file (create it; in the bundled stack that is
   `e2e/stack/plugins/`; the eleven
   first-party plugins ship inside the `kailash-agent` image and do
   not mix with it).
3. **Uncomment the mount** — in the stack's `docker-compose.yml`, uncomment
   `#- ./plugins:/plugins:ro` on the **kailash-agent** service (the deployment
   file is the configuration; compose mounts the directory read-only at the
   agent container's `/plugins`; there is no CLI flag). Drivers execute in
   the agent — mounting them on the engine has no effect.
4. **Restart kailash** — restart the compose stack (down + up, see the
   [Compose Stack Reference](../administration/compose-stack.md)).
   `PropertiesLauncher` loads the directory via
   `LOADER_PATH=/plugins`.
   **Plugins load on restart — no hot reload, no hot unload.**
5. **Enable your category** — new categories start **disabled** (the
   `kailash.plugin.<cat>.enabled` baseline defaults to `false`): set the env
   baseline in your compose file or flip it at runtime via the enable endpoint
   ([Instances & Enablement](../administration/instances-and-enablement.md)).
   While disabled the category is visible but acquire answers 400.
6. **Verify the plugin loaded** — `GET /api/categories` lists your category
   with its `supportedVersions`, `sdkVersion`, and `enabled` fields; presence
   means the startup reconciliation passed (below).
7. **Declare instances** — every category needs at least one healthy
   declared instance before it can serve acquires (there is no instanceless
   path and no registration REST): add the instance to the agent's `agent.yml`
   (name/category/version/endpoint/admin credentials/capacity — the schema in
   [Instances & Enablement](../administration/instances-and-enablement.md)),
   restart the agent, and its register reports it. Ready when the
   instance shows up under `GET /api/categories/<cat>/instances` with
   `healthy=true`.

The `/plugins` mount belongs to the **agent** service (drivers execute there);
the engine image is driver-free and has no plugin directory.

## Startup reconciliation

After all singletons are ready and before serving traffic, each process runs
its own reconciliation; any failure → fail-fast, refusing to start. The
checks are split by host since the engine image went driver-free:

| Host | Rule | Outcome |
|---|---|---|
| engine — spec report collision | two spec reports (sdk jars) declaring the same category id | refuses to start |
| engine — classpath version conflict | the same artifact at multiple versions on the engine classpath | refuses to start |
| agent — driver collision | two driver beans registering the same `categoryId()` | refuses to start |
| agent — spec/driver consistency | a category with a spec report but no local driver bean (e.g. only the sdk jar was mounted) | the agent registers the instances without a version list; operations on that category fail with a clear error |

Engine↔agent sdk consistency is a release discipline, not a runtime check:
both images are built from the same repository revision, so matching releases
is an operations rule (stop the agent before upgrading the control plane,
start the new agent afterwards).

Design philosophy — **early discovery, no fallback**: broken contracts, version
skews, and duplicate ids are all rejected explicitly at startup rather than
surfacing at runtime. Treat "green at startup" as your delivery gate: your
category listed by `GET /api/categories` means every reconciliation passed; a
refusal to boot names the exact rule that caught the problem.
