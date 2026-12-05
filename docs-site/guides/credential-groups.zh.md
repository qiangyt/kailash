---
tags: [guide]
---

# 凭证组

本页讲什么时候、怎么把几个 slot 放进同一个**凭证组**——在基础设施上共享一套账号的
slot——靠 acquire spec 里的 `requestedCredentials` 字段。底层模型（按 category、
实例与租户三重分键的键空间、join/confirm/leave 计数）在 [spec 与凭证](../concepts/specs-credentials.zh.md)
里讲；本页是可抄的实操。

## 什么时候需要组 { #when-you-need-a-group }

默认行为是每个 slot 一套全新账号——隔离最彻底，但被测应用只持有**一套**登录、用它
访问多个资源时就别扭了。典型场景：集成测试起一个应用，它用同一对 username/password
同时连 PostgreSQL 和 MinIO。不用组就得教会应用两套凭证；用了组，两个 slot 都 acquire
进同一个组，应用只配一次。

## 怎么写 { #how-to-write-it }

在每个要共享登录的 spec 里加 `requestedCredentials`，带 `username` + `password`：

```bash
curl -sS -u <user>:<password> -X POST http://<your-host>:18080/api/slots \
  -H 'Content-Type: application/json' \
  --data @- <<'JSON'
{"spec":{"category":"postgresql","schemaSuffix":"app",
          "callerApp":"my-suite","callerRun":"run-001","timeoutSeconds":900,
          "requestedCredentials":{"username":"it-suite","password":"<group-password>"}}}
JSON

curl -sS -u <user>:<password> -X POST http://<your-host>:18080/api/slots \
  -H 'Content-Type: application/json' \
  --data @- <<'JSON'
{"spec":{"category":"minio","bucket":"uploads",
          "callerApp":"my-suite","callerRun":"run-001","timeoutSeconds":900,
          "requestedCredentials":{"username":"it-suite","password":"<group-password>"}}}
JSON
```

两个响应的 `credentials.username` 都是 `"it-suite"`，密码都是组密码——一套登录，两个
资源。让应用用这一对凭证连每个 slot 的 `urls`——PostgreSQL slot 的 URL 已把
`search_path` 钉在它自己的 schema 上，MinIO slot 则限定在自己的 bucket 里，共用的
一套登录仍让每条连接落在自己 slot 的数据上。

## 要紧的规则 { #rules-that-matter }

- **先到先得定密码。** 第一个用某 username 的 acquire 以你传的密码建组；之后同
  username 的 acquire 必须重复**同一个**密码，否则 `400` 拒掉。一个组永远不会有两
  个密码。
- **组按 category、实例与租户三重分键。** PostgreSQL 上的 `it-suite` 和 MinIO 上的
  `it-suite` 是两个组，只是恰好共用 username 和密码——这正是你要的「一套登录」
  效果。同 category 两台实例上、或不同租户之间（平台 ROOT 独占空租户命名空间）的同名
  username 也是彼此隔离的组：跨租户既不能加入对方组，也不会泄露对方组的密码校验信号。
- **共享物理实例上，底层账号名全局唯一。** 组账本按租户隔离，但在实例上建出的真实
  账号没有租户维度——单台物理实例上一个账号名只有一份。若某个 username 已被他租户
  （或基础设施）在同一台共享实例（如多租户共用的资源池实例）上占用，用该名字
  acquire 会被 `400 ... already exists on the instance` 拒绝，而不是覆写既有账号。
  该报错只说明「这个名在这台实例上已被占用」，不读取、也不泄露对方组的密码；各自
  用自己专属实例的租户之间互不影响，同名随便用。
- **弱口令与暴力猜测会被拦截。** 新建组拒绝命中内置 top-100 常见弱口令黑名单的密码
  （返回 `400`）。同一 `(租户, category, 实例, 组名)` 在 5 分钟内连续 5 次密码不符会
  锁定 5 分钟，锁定期间返回与密码不符完全一致的 `400`。
- **保留账号名与内部前缀禁止占用。** `requestedCredentials.username` 拒绝基础设施保留名
  （如 `root`、`admin`、`elastic`、`postgres`、`kailash`、`default` 等，
  大小写不敏感）以及内部派生前缀（`ku_`、`kr_`、`kg-`、`ku-`、`kp-`、`kg_`），直接
  返回 `400`。
- **组把 slot 钉在一台实例上。** 共享账号物理上只建在一台实例，组内 slot 全落在
  那台；组的容量上限 = 那一台实例的容量。见[实例池与放置](../concepts/instances-placement.zh.md)。
- **不是每个 category 都支持组。** `postgresql`、`elasticsearch`、`minio`、`mysql`、
  `rabbitmq` 支持；`redis`、`hatchet`、`chrome`、`demo` 对任何非 null 的
  `requestedCredentials` 直接 `400`——绝不会静默忽略。
- **组的寿命就是 slot 的寿命。** 引擎为每组维护一个计数——acquire 时 join，driver
  真正把账号建出来后才确认计数，release 时减一——最后一个 slot 离开时账号/角色被删
  掉。不会有残留账号，也不会在兄弟 slot 还在用时被提前删。

## 清理 { #cleaning-up }

照常逐个 release slot（`DELETE /api/slots/{slotId}`，或 client 夹具
的 teardown）——计数归零后组的拆除是自动的。没有任何组层面要手工删的东西。

## 接下来 { #whats-next }

套件内测试之间重置共享状态的玩法见 [Seed 与快照](seeds-and-snapshots.zh.md)；与组
联动的逐 category 权限开关（如 PostgreSQL 的 `createSchemaPrivilege`）在
[资源类型](../categories/postgresql.zh.md)各页。
