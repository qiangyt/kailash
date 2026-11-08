---
date: 2026-10-12
slug: hello-kailash
tags: [announcement]
---

# Kailash docs site is live

Kailash hands your tests throwaway infrastructure on demand — one API call
returns a ready-to-use PostgreSQL schema, Elasticsearch index, Redis database,
Hatchet tenant, MinIO bucket, MySQL database, RabbitMQ vhost or headless
Chrome, each with its own credentials and a hard deadline. As of today it also
has complete documentation: every feature, every resource type and every
client SDK is covered on the new docs site, in English and in Chinese.

## A map of the site

The docs are organized in seven sections, plus an API reference and an FAQ:

- **[Getting Started](../../getting-started/quickstart.md)** — three short
  pages take you from a running server to your first slot acquired, seeded,
  snapshotted and released.
- **[Concepts](../../concepts/slots-lifecycle.md)** — the model behind the
  API: the slot lifecycle, the instance pool that places slots, specs and
  credentials, snapshots, and who owns what.
- **[Categories](../../categories/postgresql.md)** — one page per resource
  type — PostgreSQL, Elasticsearch, Redis, Hatchet, MinIO, MySQL, RabbitMQ,
  Chrome and Demo — with its spec fields and seed options.
- **[Clients](../../clients/index.md)** — first-class SDKs for Java, Python,
  TypeScript, JavaScript, Go and Rust, plus the plain REST API.
- **[Guides](../../guides/junit-it.md)** — task-oriented recipes: JUnit
  integration tests, pytest fixtures, credential groups, seeds and snapshots,
  the web UI, and the Chrome tunnel.
- **[Administration](../../administration/compose-stack.md)** — for
  operators: the compose stack reference, instances and enablement, meta and
  snapshot stores, and external auth.
- **[Plugin Development](../../plugin-development/anatomy.md)** — for
  extenders: how to teach Kailash a new resource type as a plugin, from the
  two-jar anatomy to the driver SPI contract and testing.

## Improving the docs

The site is part of the [kailash repository](https://github.com/qiangyt/kailash)
— every page is Markdown under
[`docs-site/`](https://github.com/qiangyt/kailash/tree/main/docs-site). Three
conventions to know before you change a page:

- **Bilingual twins.** Every English page `page.md` has a Chinese twin
  `page.zh.md` carrying the same content; when you change one, update the
  other in the same pull request.
- **The gate.** `python3 docs.py check` builds the site in strict mode —
  broken links and warnings fail the build — and additionally verifies the
  bilingual pairing and that no forbidden strings appear in pages.
- **Links point at real pages.** Internal links reference pages that exist,
  so renaming or moving a page includes updating the links to it.

Fixes, missing topics and new guides are welcome as pull requests. The site
lives at <https://qiangyt.github.io/kailash/> — the fastest way in is the
[Quickstart](../../getting-started/quickstart.md).
