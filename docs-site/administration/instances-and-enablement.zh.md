---
tags: [administration]
---

# 实例与开关

本页是实例池的运维侧：栈启动时内置实例怎么申报进来，栈外的资源怎么加进池子，以及按
category 的热开关行为。池子的概念——健康上报、放置、多版本路由——在[实例池与放置](../concepts/instances-placement.zh.md)。

## 栈启动申报：agent.yml + init 容器 { #stack-startup-registration-the-init-container }

本节描述**分离式形态**——`full`、`standard` 两套参考栈与（内部的）e2e 测试栈，数据面
是独立的 `kailash-agent` 容器。这个形态下三个组件分摊这件事，缺一不可：

- **`kailash-agent`**（数据面）读自己的 `agent.yml`——agent 名下实例的声明式完整清单
  （name、category、endpoint、capacity、site、admin 凭证）——用它的 AGENT 账号连控制面，
  把整份清单以全量替换语义上报。这是**唯一**注册通道：没有实例注册 REST API、没有
  CLI。改清单 = 改 `agent.yml` + 重启 agent。
- **`kailash-init-accounts`**（一次性）只做账号建号，跑完即退：消费方用户（设了
  `KAILASH_CLIENT_PASSWORD` 才建；`KAILASH_CLIENT_USER` 覆盖默认用户名）、relay 的
  AGENT 账号、栈内 agent 的 AGENT 账号（`KAILASH_PUBLIC_AGENT_USERNAME` /
  `KAILASH_PUBLIC_AGENT_PASSWORD`）——全部幂等。它只等控制面健康，账号秒级落地——
  必须赶在 relay/agent 首次 login 之前（晚了会撞控制面登录限速器的锁定窗口）。
- **`kailash-init`**（一次性）负责 ops 建号（条件触发）与就绪门。`up` 期间跑完即退出：

  1. **ops 建号**（条件触发）——对声明了 `<P>_OPS_USERNAME` 的实例，用 superuser 凭证
     建该实例声明的小权限 ops 账号（幂等）；没有任何实例声明时整段跳过。
  2. **就绪校验**——轮询 `GET /api/categories` 直到各 category 实例计数达到
     `KAILASH_EXPECTED_INSTANCES`（与 `agent.yml` 申报的清单同源维护；计数来自 agent 的
     register），并等独立 relay 健康。然后以退出码 0 退出。

运维语义：

- **退出码 0 = 全栈就绪。** 非零说明某个具体步骤失败——用 `docker logs kailash-init`
  排查（账号建号失败查 `docker logs kailash-init-accounts`）。
- 控制面健康后 agent 与 init 并行启动（账号已由 accounts 容器先行建好；agent 的首次
  login 若撞上账号缺失，会由 restart 重试）；init 的就绪门把「全部注册完」串行化给
  `docker wait kailash-init`。
- **重复 `up` 会重跑 init**——init 各步全幂等，重跑安全且秒级完成。agent 每次
  （重）连都重新注册；重注册 = upsert + 摘除不再申报的实例。
- 实例搬家或凭证轮换后：改 `agent.yml` 并重启 agent（走一轮 `down` / `up` 也行，与
  运维约定一致）。
- 建号/就绪逻辑装在 init 镜像里——要和 app、agent 镜像一起升（见
  [Compose 栈参考](compose-stack.zh.md)）。

## embedded 栈：进程内注册 { #embedded-stack-in-process-registration }

`deploy/embedded/` 不跑独立数据面容器。agent 内核直接装配进引擎所在 JVM
（`KAILASH_AGENT_EMBEDDED=true` + `KAILASH_AGENT_EMBEDDED_CONFIG=/agent/agent.yml`），
应用启动完成后在进程内注册自己的实例——`agent.yml` 的声明式 schema 与全量替换 upsert
语义不变，但没有独立 agent 进程、没有独立 CDP relay、没有反向隧道、也没有公共 agent
账号。因此：

- 两个 init 容器都带 `--no-relay`（`kailash-init-accounts` 另带 `--accounts-only`）：
  不建 relay 的 AGENT 账号，就绪门只轮询各 category 实例计数
  （`KAILASH_EXPECTED_INSTANCES: "postgresql=1"`）——没有 relay 健康检查；
- 内嵌 agent 归系统 PROVIDER 池、固定身份 `agent-embedded`；它的 `configs/agent.yml`
  不申报 `site`，租户经 PROVIDER 兜底使用它的实例；
- 本栈没有 ops 建号段（没有任何实例声明 ops 凭证）。

本页其余内容——改清单、enable/disable 热开关、摘除语义——行为完全一致，差别只在
agent 内核的宿主是谁。

## 外部实例：栈外的资源 { #external-instances-resources-outside-the-stack }

凡是不是 compose 服务的资源——另一台机器上的数据库、托管的 Elasticsearch——走同一条
声明式路入池：在资源旁边跑一个 `kailash-agent`（一个环境一个 agent 是自然单位；agent
必须能到达实例的 endpoint），在它的 `agent.yml` 里申报这份清单，指向你的控制面：

```yaml
# agent.yml（节选）——完整样例见 kailash-agent/src/main/resources/agent-example.yml
agent:
  control-plane-url: http://<your-host>:48080
  username: <agent账号>          # role=AGENT；agentId = username
  password: <agent账号密码>
  snapshot:
    dir: /data/agent-snapshots
  instances:
    - name: pg-remote-1
      category: postgresql
      version: "18"
      endpoint: jdbc:postgresql://<your-host>:45432/kailash
      capacity: 50
      site: site-a               # TENANT 池 agent 必须申报 site
      admin-username: kailash
      admin-password: <password>

    - name: minio-remote-1
      category: minio
      # 只接受裸 http(s)://host:port：scheme 必须小写、端口显式且 1-65535、不带 userinfo、
      # 不带 path/query/fragment。
      endpoint: http://<your-minio-host>:9000
      capacity: 100
      site: site-a               # TENANT 池 agent 必须申报 site
      admin-username: <minio-admin-user>
      admin-password: <password>
```

要知道的事实：

- 先建 agent 账号（ROOT，`POST /api/users`，`role=AGENT`）；一 agent 进程一账号，
  `agentId` 就是 username。
- 注册**刻意不探连通性**：引擎校验 category、版本清单与 capacity 下界、对 endpoint 跑
  SSRF 防护。MinIO 的 endpoint 还必须是裸 `http(s)://host:port`：scheme 必须小写，端口显式且在
  1-65535，不带 userinfo，path 为空或只有 `/`，不带 query 或 fragment；agent 启动时、首次 register
  前先在本地拒绝坏申报。
  `agent.register` 是 WebSocket notify，没有 HTTP 回执；注册校验以 400 类
  `BadRequestException` 拒绝整次申报，agent 侧看到 WebSocket 断开，close reason 带截断后的
  原因。其他 category 不受影响。引擎从不去拨实例——凭证不出 agent，
  也只有 agent 够得着。连不通的实例不报注册错误，而是以 `healthy=false` 出现在 agent
  的心跳上报里。
- 申报的 `capacity` 是你自己对该实例的容量纪律（`capacity ≥ 1`）；原先约束它的插件
  上限现在是 agent 侧配置（`KAILASH_PLUGIN_<PREFIX>_MAX_CAPACITY` 配在 agent 上）。
- 从 `agent.yml` 删掉实例后，下次注册会摘除它——该实例还挂着活跃 slot 时拒绝
  （`409 SLOT-1013`）。

## 看池子：web 界面的实例页 { #viewing-the-pool-the-web-uis-instances-page }

web 界面有专门的**实例页（Instances）**（`/instances`），是这个注册表的只读窗口：按
category 列每台已注册实例的实时 `healthy`、活跃 slot 计数与容量，外加最近
一拍探测的时刻（`lastProbedAt`）、明细文本（`lastProbeDetail`）与资源水位。
可见范围与列表端点的多租户口径一致：USER 账号只见本租户的实例；ROOT 与无租户的
AGENT 账号（平台基础设施）见全量；带租户的 AGENT 账号见本租户。它只是看——改注册表仍然走上面的路：
编辑 `agent.yml` 再重启 agent。见 [Web UI](../guides/web-ui.zh.md)。

## category 启用开关：热切换 { #category-enablement-the-hot-switch }

每个 category 有一个 enabled 标志。env 键（`KAILASH_PLUGIN_<NAME>_ENABLED`）只是**基线**
——运行期开关持久化在 meta 数据库里、重启保留；只有没有覆盖行时 env 值才生效：

```bash
curl -sS -u root:<password> -X POST \
  http://<your-host>:48080/api/categories/mysql/disable
curl -sS -u root:<password> -X POST \
  http://<your-host>:48080/api/categories/mysql/enable
```

开关刻意很窄——enabled 只门控 **acquire**：

- 从已禁用的 category acquire → `400 SLOT-1008`（`CATEGORY_DISABLED`）；
- 其余一切照常：`GET /api/categories` 里照样可见（spec 内省也在——引擎读 spec 报到单，
  不读 driver）、实例照注册、健康照上报。禁用是「不再发新 slot」，不是「卸载」。

两条护栏：

- 禁用还挂着活跃 slot 的 category → `409 SLOT-1002`——先 release 掉（或等 TTL 到期
  回收）再来；
- 对不存在的 category 名做 enable/disable → `404 SLOT-1009`。

Web 界面的 Categories 页有同一个开关——见 [Web 界面](../guides/web-ui.zh.md)。

## 接下来 { #whats-next }

kailash 把实例注册表与 category 覆盖存到哪里、怎么备份：
[Meta 与快照存储](meta-and-snapshot-stores.zh.md)。
