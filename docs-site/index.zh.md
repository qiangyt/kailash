# Kailash

Kailash 为测试提供随用随弃的基础设施：一次 API 调用拿回一个可用的
PostgreSQL schema、Elasticsearch 索引、Redis 库、Hatchet 租户、MinIO 桶、
MySQL 库、RabbitMQ vhost 或无头 Chrome——各自带专属凭证和死期。用完即走，
到期自动回收。

**30 秒了解：**

- **一次调用，一份资源。** acquire 的同一个响应里就带回资源的连接信息（结构化 `connection` + 拿来即用的 `urls`）和专属凭证；可选的 seed 数据可以在同一次调用内联灌入——请求返回的那一刻资源就能用。
- **隔离且可复现。** 资源用随机命名、只归你所有；快照把 slot 的数据定格，下一次 acquire 可以直接从同一状态开始，不必重建。
- **生来有死期。** 每个 slot 都带 TTL，到期自动回收；测试做完主动 release，资源彻底消失——事后没有任何要清理的东西。

## 你能拿到什么

开箱自带十一类资源，每类在 [Categories 章](categories/postgresql.zh.md)下有专属页：

| Category | 一个 slot 是什么 |
| --- | --- |
| [PostgreSQL](categories/postgresql.zh.md) | 共享实例上的私有 schema，带专属数据库角色。 |
| [Elasticsearch](categories/elasticsearch.zh.md) | 共享集群上的私有索引命名空间，带专属用户。 |
| [Redis](categories/redis.zh.md) | 共享实例上的一个逻辑库，由 per-slot ACL 用户加固。 |
| [Redis（钉库）](categories/redis-pinned.zh.md) | 共享实例上的一个钉死 db，连接经 proxy 钉死路由——`SELECT` 被拦截，凭证物理上到不了别的 db。 |
| [Redis（前缀隔离）](categories/redis-ns.zh.md) | 共享 keyspace 上的一个 key 前缀域（`1|<slotId>|`），由 proxy 透明改写。 |
| [Hatchet](categories/hatchet.zh.md) | 共享工作流引擎上的一个租户，带专属 API token。 |
| [MinIO](categories/minio.zh.md) | 共享实例上恰好一个桶，由凭证组密钥守护。 |
| [MySQL](categories/mysql.zh.md) | 共享实例上的私有数据库，带专属用户；8.4 与 9.x 双版本。 |
| [RabbitMQ](categories/rabbitmq.zh.md) | 共享实例上的私有 vhost，带组 AMQP 账号。 |
| [Chrome](categories/chrome.zh.md) | 共享无头 Chrome 上的一个浏览器上下文，走 CDP（Chrome DevTools Protocol，Chrome 的远程控制协议）驱动。 |
| [Demo](categories/demo.zh.md) | 纯内存的玩具 slot——零容器——用来试 API、学生命周期。 |

新的资源类型就是插件：一个 category = 一个 Maven 聚合模块，下面带 sdk + driver 两个子模块，实现 SDK 的小 SPI，核心零改动。

## 接下来去哪

- 刚接触 kailash？[快速开始](getting-started/quickstart.zh.md)五分钟从零拿到第一个能用的 slot。
- 要在代码里用？[客户端章](clients/index.zh.md)覆盖六门语言加纯 REST；[API 参考](api-reference.zh.md)列出全部端点与错误码。
- kailash 没有你要的资源类型？写个插件——[插件开发](plugin-development/anatomy.zh.md)从头走到尾。
- 想自己部署？[部署自己的实例](getting-started/deploy-your-own.zh.md)覆盖 `deploy/` 下的
  full、standard、embedded 三套参考栈。
