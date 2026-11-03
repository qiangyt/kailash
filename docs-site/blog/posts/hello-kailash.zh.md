---
date: 2026-10-12
slug: hello-kailash
tags: [announcement]
---

# Kailash 文档站上线

Kailash 为测试提供随用随弃的基础设施——一次 API 调用拿回一个可用的
PostgreSQL schema、Elasticsearch 索引、Redis 库、Hatchet 租户、MinIO 桶、
MySQL 库、RabbitMQ vhost 或无头 Chrome，各自带专属凭证和死期。从今天起，
它也有了完整的文档：每个特性、每类资源、每个语言的 client SDK 都在新文档
站上有专属页面，英文与中文双语并行。

## 站点地图

文档分七章，另有 API 参考和常见问题两页速查：

- **[快速上手](../../getting-started/quickstart.zh.md)** —— 三篇短页，带你
  从一个跑着的服务器走到第一个 slot：acquire、灌 seed、拍快照、release 全
  链走一遍。
- **[概念](../../concepts/slots-lifecycle.zh.md)** —— API 背后的模型：slot
  生命周期、放置 slot 的实例池、spec 与凭证、快照，以及资源的归属规则。
- **[资源类型](../../categories/postgresql.zh.md)** —— 每类资源一页
  （PostgreSQL、Elasticsearch、Redis、Hatchet、MinIO、MySQL、RabbitMQ、
  Chrome、Demo），列全各自的 spec 字段与 seed 选项。
- **[客户端](../../clients/index.zh.md)** —— Java、Python、TypeScript、
  JavaScript、Go、Rust 六语言 SDK，外加裸 REST API。
- **[指南](../../guides/junit-it.zh.md)** —— 按任务组织的配方：JUnit 集成
  测试、pytest 夹具、凭证组、seed 与快照、Web 界面、Chrome 隧道。
- **[运维管理](../../administration/compose-stack.zh.md)** —— 运维者看：
  compose 栈参考、实例与开关、meta 与快照存储、外部认证。
- **[插件开发](../../plugin-development/anatomy.zh.md)** —— 扩展者看：怎么把
  一类新资源以插件的形式教给 Kailash——从两 jar 解剖到 driver SPI 契约与测试。

## 参与文档贡献

文档站就在 [kailash 仓库](https://github.com/qiangyt/kailash)里——每个页面
都是 [`docs-site/`](https://github.com/qiangyt/kailash/tree/main/docs-site)
下的 Markdown。改页面前先知道三条约定：

- **双语孪生。** 每个英文页 `page.md` 都有内容相同的中文孪生 `page.zh.md`；
  改了其中一个，同一个 PR 里把另一个也同步掉。
- **门禁。** `python3 docs.py check` 以 strict 模式构建站点——坏链和警告都
  会让构建失败——并额外校验双语配对、扫描页面里有没有出现禁用串。
- **内链只链真实存在的页。** 改名或挪动页面时，连同指向它的链接一起改。

勘误、补题、新指南都欢迎提 PR。站点地址：
<https://wxcount.github.io/kailash/>——最快的入口是
[快速开始](../../getting-started/quickstart.zh.md)。
