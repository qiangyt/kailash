# spec 与凭证

本页讲 acquire spec——你在 acquire 时发送的多态 `SlotSpec`、它的三个引擎级可选字段、以及 `requestedCredentials` 背后的凭证组模型。适合要写 acquire 调用的用户，也适合在读某个插件 spec DTO 的人。各 category 的具体字段（比如 PostgreSQL 的 `schemaSuffix`）在 Categories 章讲；基础字段 `callerApp`、`callerRun`、`timeoutSeconds` 已在[第一个 slot](../getting-started/first-slot.zh.md)和 [slot 与生命周期](slots-lifecycle.zh.md)介绍过。

## 一份 spec，多个 category

`SlotSpec` 是多态类型：JSON 里的 `category` 鉴别字段决定你的 spec 被解析成哪个插件的 DTO（`"category": "postgresql"` → pg 插件的 spec，以此类推）。引擎自己不认识任何具体 spec 类——每个插件在启动时注册自己的 DTO——这就是为什么新增一个 category 完全不动引擎。每份 spec 都带公共基础字段（`callerApp`、`callerRun`、`timeoutSeconds`）加各自的 category 专属字段，以及下面三个**可选**的引擎级字段。

## `requestedCredentials`——加入凭证组

默认每个 slot 拿一套全新账号。改传带 `username` + `password` 的 `requestedCredentials`，slot 就进了以该 username 标识的**凭证组**：组内所有 slot 在基础设施上共享同一个账号（同一个数据库角色、同一个命名空间）——一个测试套件要用同一套登录访问多个资源时，这正是你要的。

要紧的规则：

- 某个 username 的**首次** acquire 以你传的密码**建组**；之后同 username 的 acquire 必须出示**同一个**密码，否则请求被 `400` 拒掉——一个组永远不会有两个密码。
- 组按 category、实例**与租户**三重分键（`tenantId`；平台/ROOT 独占自己的命名空间）：同一个
  username 在两台实例上或两个租户里是两个不同的组。租户永远加入不了他租户的组，任何请求也
  不会暴露他租户的密码校验信号。账本之下有一条边界：底层账号在单台物理实例上唯一——共享实例
  （如资源池实例）上已被他租户占用的名字会被 `400 ... already exists on the instance` 拒绝
  （防覆写既有账号），不会被静默共享。因为组的账号物理上只建在某一台实例上，组内 slot 全部钉
  在那台（见[实例池与放置](instances-placement.zh.md)）。
- 新建组拒绝命中内置 top-100 弱口令黑名单的密码（`400`）。同一 `(租户, category, 实例, 组名)`
  在 5 分钟内 5 次密码不符会锁定 5 分钟，锁定期间返回与密码不符完全一致的 `400`。
- 保留基础设施账号名（`root`、`admin`、`elastic`、`postgres`、`kailash`、`default` 等）与
  内部派生前缀（`ku_`、`kr_`、`kg-`、`ku-`、`kp-`、`kg_`）作为 `requestedCredentials.username`
  会被 `400` 拒绝。
- 支持矩阵：`minio`、`postgresql`、`elasticsearch`、`mysql`、`rabbitmq` 五家支持组；`redis`、`hatchet`、`chrome`、`demo` 不支持——给它们传非空 `requestedCredentials` 是 fail-fast 的 `400`，绝不静默忽略。

## `precreateResource`——资源何时物化

一个三态 Boolean，控制 driver 是否在 acquire 时就建好主资源（schema、bucket、index……）：

- `null`（不传）——走 driver 缺省。Elasticsearch 的缺省是"给了 `indexConfig` 才建索引"；MinIO 的缺省是"不建桶"；PostgreSQL/MySQL/hatchet/RabbitMQ 总是建，因为应用直接消费这个资源。
- 显式 `true` / `false`——消费方覆盖缺省。
- 无法满足覆盖的 driver fail-fast 报 `400`，不会装没看见：`redis` 根本没有资源实体；`chrome`、`demo` 没有主资源语义；总是建的那几家则拒绝 `false`。

## `version`——选资源版本

可选的版本串（比如 MySQL 的 `"8.4"`）。引擎拿该 category 的注册版本清单（各 agent 申报实例时顺带上报自己本地 driver 的 `supportedVersions()`）做校验，并用作放置过滤器——你的 slot 只落在跑着匹配版本的健康实例上。路由的完整故事见[实例池与放置](instances-placement.zh.md)；`null` 表示"插件默认版本"，即不过滤。

## 凭证组的一生

组的账本是一个计数器，由引擎和 driver 一起维护：

1. **join**——acquire 时引擎在目标实例上查这个 username：查到 → 校验密码、复用；没有 → 以计数 0 建组行（driver 随后在基础设施里真建账号/角色）。
2. **confirm**——基础设施操作全部成功后计数才 +1；中途失败则放弃这个做了一半的组。
3. **leave**——release 时计数 -1；归零时组行删除，driver 把账号/角色一并 drop。

所以组凭证的存在期恰好等于"还有活 slot 在用"的期间——不会有孤儿账号，也不会有兄弟 slot 还在用时被提前删掉。

## "随机名 + slot 专属凭证"范式

各数据面插件重复同一套隔离模式：

- driver 派生**随机资源名**——比如 PostgreSQL schema 是 `kg_<8hex>` 加上你的可选后缀——所以并发的 slot 即使在同一台实例里也永不撞名；
- slot 拿**自己的凭证**（专属数据库角色、ACL 用户、token），绝不是实例管理员账号；
- 额外权限**默认不授**——driver 暴露显式请求开关（PostgreSQL 和 MySQL 的 `createSchemaPrivilege`），你不请求就一直是关的，slot 恰好只能做测试需要的事。Elasticsearch 已没有这类开关：它的模板能力改为声明式（`templates` 由 kailash 代装，slot user 拿不到任何集群权限）——见 [Elasticsearch 分类页](../categories/elasticsearch.zh.md)。

admin 通道一侧也是同款收口。归属 agent 的 `agent.yml` 里逐实例申报的 `admin-username`/`admin-password` 应该是**小权限账号**——只够管 slot 前缀下的资源和建/删 slot 账号（比如 PostgreSQL 给的是 `CREATEROLE` + 库级 `CREATE`，不是 `SUPERUSER`）。申报真 superuser 能用，但等于让常驻 agent 拿到远超 slot 生命周期所需的权力。hatchet 和 rabbitmq 是写明了的例外——上游没有更细的权限模型。

## 接下来

快照会保住这里面的什么——数据、DDL，但不包括凭证——见[快照](snapshots.zh.md)。
