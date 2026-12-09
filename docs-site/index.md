# Kailash

Kailash gives your tests throwaway infrastructure on demand: one API call
returns a ready-to-use PostgreSQL schema, Elasticsearch index, Redis database,
Hatchet tenant, MinIO bucket, MySQL database, RabbitMQ vhost or headless
Chrome — with its own credentials and a hard deadline. When you are done,
everything is reclaimed automatically.

**In 30 seconds:**

- **One call, one resource.** Acquire returns the resource's connection facts
  and ready-made connection URLs plus a per-slot credential in the same
  response; optional seed data can ride along
  in the same call, so the resource is usable the moment the request returns.
- **Isolated and reproducible.** Resources get random names under your
  ownership only; snapshots capture a slot's data so the next acquire can
  start from the same state instead of rebuilding it.
- **Finite by design.** Every slot carries a TTL and is reclaimed
  automatically when it passes; release the moment your test is done and the
  resource disappears completely — nothing to clean up afterwards.

## What you can get

Eleven resource types out of the box, each with its own page under
[Categories](categories/postgresql.md):

| Category | What one slot is |
| --- | --- |
| [PostgreSQL](categories/postgresql.md) | A private schema on a shared instance, with its own database role. |
| [Elasticsearch](categories/elasticsearch.md) | A private index namespace on a shared cluster, with its own user. |
| [Redis](categories/redis.md) | One logical database on a shared instance, hardened by a per-slot ACL user. |
| [Redis (Pinned)](categories/redis-pinned.md) | A pinned db behind a proxy — `SELECT` is intercepted, so credentials physically cannot reach another db. |
| [Redis (Namespace)](categories/redis-ns.md) | A key-prefix domain (`1|<slotId>|`) on a shared keyspace, transparently rewritten by a proxy. |
| [Hatchet](categories/hatchet.md) | A tenant on a shared workflow engine, with its own scoped API token. |
| [MinIO](categories/minio.md) | Exactly one bucket on a shared instance, guarded by credential-group keys. |
| [MySQL](categories/mysql.md) | A private database on a shared instance, with its own user; versions 8.4 and 9.x. |
| [RabbitMQ](categories/rabbitmq.md) | A private vhost on a shared instance, with a group AMQP account. |
| [Chrome](categories/chrome.md) | A browser context on a shared headless Chrome, driven over CDP (Chrome DevTools Protocol). |
| [Demo](categories/demo.md) | An in-memory toy slot — zero containers — for trying the API and learning the lifecycle. |

New resource types are plugins: a category is one Maven aggregate module with
two child modules (sdk + driver) implementing the SDK's small SPI, with zero core
changes.

## Where to go next

- New to kailash? [Quickstart](getting-started/quickstart.md) takes you from
  zero to a working slot in five minutes.
- Building on kailash? [Clients](clients/index.md) cover six languages plus
  plain REST, and the [API Reference](api-reference.md) lists every endpoint
  and error code.
- Running your own? [Deploy Your Own](getting-started/deploy-your-own.md)
  covers the full, standard and embedded reference stacks under `deploy/`.
- Need a resource type kailash doesn't have? Write a plugin —
  [Plugin Development](plugin-development/anatomy.md) walks the whole path.
