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

A kailash plugin is an **in-process jar plugin** — plugin jars are mounted into
the agent's `/plugins` directory (the eleven first-party plugins ship inside the
`kailash-agent` image), and the directory is loaded onto the agent's classpath
by the Spring Boot `PropertiesLauncher` (`LOADER_PATH=/plugins`). Adding a
category means adding one pair of jars — the agent discovers everything through
two standard registration files, so **the kailash core (engine/app) never
changes**. The engine image itself is **driver-free** (agent-only topology,
C2 Task 6a): it keeps only the sdk contracts (spec deserialization + category
metadata) and routes every slot operation to an agent.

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
are declared by the deployment side (the owning agent's `agent.yml`) and
resolved by name at runtime
([Instances & Placement](../concepts/instances-placement.md)).

## Why zero core diff works

Discovery runs through exactly two channels, both standard Java /
Spring mechanisms — no core code knows any plugin by name:

1. **`SpecModule` report** — discovered via `java.util.ServiceLoader` from the
   `META-INF/services/...` file in the sdk jar. The **engine** reads it (spec
   deserialization, category existence, field introspection) — that is how a
   category stays visible to the control plane even though the engine image
   carries no drivers.
2. **Driver bean** — wired via Spring Boot auto-configuration from the
   `AutoConfiguration.imports` file in the driver jar. The **agent's** registry
   injects `List<SlotDriver>` and gathers every driver bean on its classpath.

Everything else — duplicate detection, consistency checks — is
reconciliation each host runs against whatever it discovered
([startup reconciliation](packaging-loading.md#startup-reconciliation)). If both
files are present and consistent, the plugin loads; if not, the process refuses
to start instead of degrading silently.

For first-party plugins the same pair of jars ships inside the `kailash-agent`
image at build time, so the bundled stack needs no runtime mount. Third parties
use the `/plugins` mount on the agent — everything sits on one classpath and is
indistinguishable to the agent's driver registry.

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

- **`kailash-plugin-demo`** — minimal template: in-memory state machine, zero
  containers, connection self-written. The driver keeps an instanceless shape
  behind its `kailash.plugin.demo.instance-mode` switch (default off), but
  under the agent-only topology the engine always places acquires on a
  registered instance — deployments run it in instance mode and declare one
  demo instance in the agent's `agent.yml` (the full reference stack declares
  `demo-1`; [Demo](../categories/demo.md)).
- **`kailash-plugin-pg` / `kailash-plugin-es`** — full instance-pool pattern:
  `InstanceHandle`-keyed client caching, credential groups, permission-scoped
  isolation, `supportedVersions()` and protocol-level health probes
  ([PostgreSQL](../categories/postgresql.md),
  [Elasticsearch](../categories/elasticsearch.md)).
