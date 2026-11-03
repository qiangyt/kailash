---
tags: [plugin-dev]
---

# Anatomy

What a kailash plugin **is**: an in-process jar pair (a contract jar + a runtime
jar) that teaches the engine one new infrastructure category, with zero changes
to the kailash core. This page covers the deliverables and module layout; the
[SPI Contract](spi-contract.md) covers the code you write, and
[Packaging & Loading](packaging-loading.md) covers how the jars reach a running
server.

A kailash plugin is an **in-process jar plugin** — third-party plugin jars are
mounted into the container's `/plugins` directory (the nine first-party plugins
are built into the image at `/plugins-builtin`), and both directories are loaded
onto the same classpath by the Spring Boot `PropertiesLauncher`
(`LOADER_PATH=/plugins-builtin,/plugins`, built-ins first). Adding a category
means adding one pair of jars — the engine discovers everything through two
standard registration files, so **the kailash core (engine/app) never changes**.

!!! note "Authoritative references"

    This is a contract-level guide. The first-party plugins are the authoritative
    reference implementations — especially
    [`kailash-plugin-demo`](https://github.com/qiangyt/kailash/tree/main/plugins/kailash-plugin-demo),
    the minimal zero-container template that every code block on these pages is
    modeled after.

## The deliverable: two jars

One plugin = one Maven aggregator with two nested modules, producing two jars
(same shape as every first-party plugin):

```text
your-plugin/                              # aggregator pom (packaging=pom, no jar)
├── pom.xml                               # modules = sdk + driver
├── your-plugin-sdk/                      # contract jar: DTOs + SpecModule report
│   └── src/main/
│       ├── java/.../YourSlotSpec.java        # @JsonTypeName("yourcat") extends SlotSpec
│       ├── java/.../YourSeedSpec.java        # @JsonTypeName("yourcat") extends SeedSpec
│       ├── java/.../YourSpecModule.java      # implements SpecModule (+ translators)
│       └── resources/META-INF/services/
│           └── com.wxcount.kailash.sdk.spi.SpecModule
└── your-plugin-driver/                   # runtime jar: SlotDriver + auto-configuration
    └── src/main/
        ├── java/.../driver/YourSlotDriver.java
        ├── java/.../driver/YourPluginAutoConfiguration.java
        └── resources/META-INF/spring/
            └── org.springframework.boot.autoconfigure.AutoConfiguration.imports
```

**sdk jar — the contract.** `SlotSpec`/`SeedSpec` subclasses (each carrying the
`@JsonTypeName` discriminator), the `SpecModule` report that registers them with
the engine, and the spec-to-request translators the engine calls before invoking
your driver. It depends only on `kailash-sdk`. Consumers outside the server —
generated clients, integration tests — depend on the sdk jar to write a correct
`spec.category`; see [Specs & Credentials](../concepts/specs-credentials.md).

**driver jar — the runtime.** The `SlotDriver` implementation plus the Spring
auto-configuration that exposes it as a bean. It depends on the sdk jar, your
infrastructure client library, and the engine — the engine dependency is a
name-string guard at compile time and `test` scope in practice (see
[Spring wiring](spi-contract.md#spring-wiring)).

Drop both jars into `/plugins` and they are loaded — nothing else ships in a
plugin jar. Drivers never start or manage containers: infrastructure instances
are registered by the deployment side and resolved by name at runtime
([Instances & Placement](../concepts/instances-placement.md)).

## Why zero core diff works

The engine finds your plugin through exactly two channels, both standard Java /
Spring discovery mechanisms — no engine code knows any plugin by name:

1. **`SpecModule` report** — discovered via `java.util.ServiceLoader` from the
   `META-INF/services/...` file in the sdk jar. This registers your spec classes
   with the JSON mapper and feeds the startup contract reconciliation.
2. **Driver bean** — wired via Spring Boot auto-configuration from the
   `AutoConfiguration.imports` file in the driver jar. The engine's collector
   injects `List<SlotDriver>` and gathers every driver bean on the classpath.

Everything else — version governance, duplicate detection, contract checks — is
reconciliation the engine runs against whatever it discovered
([startup reconciliation](packaging-loading.md#startup-reconciliation)). If both
files are present and consistent, the plugin loads; if not, the server refuses
to start instead of degrading silently.

For first-party plugins the same pair of jars is collected into the image at
build time (`/plugins-builtin`), so the bundled stack needs
no runtime mount. Third parties use the `/plugins` mount — both directories sit
on one classpath and are indistinguishable to the engine.

## Package and naming conventions

Follow the first-party layout so readers can navigate any plugin the same way:

- Aggregator artifact `kailash-plugin-<cat>`, submodules
  `kailash-plugin-<cat>-sdk` and `kailash-plugin-<cat>-driver`.
- sdk classes in package `com.wxcount.kailash.plugin.<cat>`; driver classes in
  `com.wxcount.kailash.plugin.<cat>.driver`.
- `categoryId()` (driver) and `@JsonTypeName` (DTOs) all carry the same category
  string, e.g. `"postgresql"`, `"yourcat"`.
- The sdk and driver submodules share the reactor version, which doubles as the
  declared `kailash-sdk` contract version in the jar manifest
  ([manifest](packaging-loading.md#the-manifest-kailash-sdk-version)).

## Reference implementations

- **`kailash-plugin-demo`** — instanceless minimal template: in-memory state
  machine, zero containers, `requiresInstances()` overridden to `false`,
  endpoint self-written. The best starting point for a new plugin; also doubles
  as the engine's zero-container lifecycle regression target
  ([Demo](../categories/demo.md)).
- **`kailash-plugin-pg` / `kailash-plugin-es`** — full instance-pool pattern:
  `InstanceHandle`-keyed client caching, credential groups, permission-scoped
  isolation, `supportedVersions()` and protocol-level health probes
  ([PostgreSQL](../categories/postgresql.md),
  [Elasticsearch](../categories/elasticsearch.md)).
