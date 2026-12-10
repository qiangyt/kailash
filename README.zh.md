> [!WARNING]
> **尚未准备好公开发布。** 本仓当前公开仅为方便实施（CI、发布基础设施等工程工作），项目尚未正式对外发布——内容随时可能变动，请勿视为已发布版本。

[English](README.md) | 简体中文

# kailash

Kailash 独立仓——**插件化架构**：新增一类资源（category）= 新增一个
`plugins/kailash-plugin-*` 聚合模块，**零 core diff**。

51 模块 maven reactor（11 个顶层 module 条目——9 核心模块 + `clients` 聚合条目（六语言 client 在其下）+ `plugins` 聚合条目（kailash-redis-common 共享库 + 十一插件聚合模块在其下，每插件 sdk+driver 两子模块）；groupId `com.wxcount`，Java 包名 `com.wxcount.kailash.*`）：

| 模块 | 角色 |
|------|------|
| `kailash-sdk` | 契约层 · category-unaware：抽象 `SlotSpec`/`SeedSpec`（仅 `@JsonTypeInfo`，无子类型清单）、通用 DTO（`Slot`/`AcquireRequest`/`SlotCredentials`/`ProbeResult`/`SlotStatus`/`CategoryInfo` 等）、`SlotDriver`/`SpecModule` SPI、错误码 + 公共工具（`SlotNameDeriver`/`CredentialGroupRegistry`） |
| `kailash-agent-core` | BYOC 数据面 agent 内核库（包 `com.wxcount.kailash.agentcore`）：kernel（按 slot 分条的 `AgentStripeExecutor`、本地实例目录 `LocalAgentInstanceCatalog`、agent 侧 `FileSystemSnapshotStore` + `AgentSnapshotReconciler`、指令执行器 `AgentOperationExecutor`（未确认表/对账簿记）、`AgentDriverRegistry`/`AgentSpecModules` 注册表、`AgentInstanceProperties`）+ contract（`AgentMessages` wire 契约——引擎与 agent 共用）。不依赖具体插件 driver（宿主 kailash-agent 持有并装配）；依赖方向 sdk ← agent-core ← agent / app |
| `kailash-test` | Java 测试设施 jar（对外发布）：`KailashItApplication` 共享 boot fixture + `AbstractKailashRestIT` REST IT 基类。**永不依赖 kailash-app**（被 app/插件以 test scope 复用，不反向依赖） |
| `kailash-app` | TIS 常驻服务 · `KailashApplication` 启动器（bare main + PropertiesLauncher 打包（layout=ZIP）+ `application.yml` + `Dockerfile`）+ 引擎核心 engine 子包：slot 生命周期（controller/facade/service/锁 + 域 repository 仓储）+ 启动对账（静态元信息读 sdk 报到单 + `ka_instance` 注册表）+ Jackson 子类型注册 + OpenAPI 配置 + `CategoryEnablement`（enabled 热切换） + slot 超时清理（`SlotTimeoutSweeper`：周期扫描，`expiresAt` 到期自动 return，三态全清）+ **OpenAPI 导出 IT（契约单一源）**：`KailashOpenApiSpecExportIT` 装配瘦导出 context，经 `OpenApiConfig` 的 `OpenApiCustomizer` fallback 把运行期发现的子类型补进导出 spec 的 oneOf + discriminator mapping。**driver 零依赖**（引擎镜像彻底去 driver：静态元信息读 sdk 报到单 + `ka_instance` 注册表，slot 执行经 resolver 路由 agent/内嵌调度壳）——十一插件 **sdk** compile 依赖进 fat jar（spec 反序列化/元信息前提），资源驱动只在 `kailash-agent` 镜像 |
| `kailash-cdp-relay` | CDP relay 库（generic Chrome DevTools Protocol 代理：WebSocket 桥 + `CdpRelayHooks` 改写管线，category-unaware；宿主是 app 的 engine 子包——经 `com.wxcount.kailash.cdprelay.seam` 接缝装配，编译器强制接缝纪律；依赖方向 sdk ← relay ← app） |
| `kailash-cdp-relay-app` | 独立 CDP relay 常驻服务（cdp-relay 库的独立部署形态——与 app 一体内嵌形态并存，分离式拓扑消费） |
| `kailash-agent` | BYOC 数据面 agent 常驻服务：内核 = `kailash-agent-core`（AgentKernel + 分条池 + 本地实例目录读 `agent.yml`）+ WS 连接编排（反向 JSON-RPC 外连控制面：重连重注册/心跳 notify/重连对账）+ 十一家第一方 driver compile 依赖 + 内嵌 cdp-relay；独立形态 = 内核 + WS 外壳（公共/局域网/BYOC 三场景一形态），一体式内嵌形态 = 引擎 JVM 内 `kailash.agent.embedded=true` 装配 AgentKernel 直调零 WS |
| `kailash-camellia` | redis-pinned/ns 两类 slot 的数据面 proxy：Camellia fork 薄 boot（钉版 netty），栈内 proxy-a/proxy-b 两容器承载路由改写与管理面——driver 的 `CamelliaInstanceAttributes` 管理面属性指向它 |
| `plugins/kailash-plugin-es/pg/redis/redis-pinned/redis-ns/hatchet/demo/minio/mysql/chrome/rabbitmq` | 插件**嵌套聚合**（每插件 = `kailash-plugin-<cat>-sdk` + `kailash-plugin-<cat>-driver` 两子模块；`kailash-redis-common` 为 redis 三插件共享库）：sdk = DTO + `SpecModule` 报到单（client/runtime 共用）；driver = `SlotDriver` 实现（实例池消费：经 `InstanceCatalog` 解析注册实例，不自起容器）+ 装配 + 测试（真容器仅是测试设施，经注册进实例池）。demo 为内存零容器实现，兼作引擎通用生命周期回归器与第三方插件参照模板；minio 为严格单 bucket + 凭证组权限隔离（首个实现 `requestedCredentials`/`precreateResource` 通用契约；es 已跟进）；pg/es/minio/mysql/rabbitmq 五家同「随机名 + 权限级凭证组」范式（driver 派生随机资源名 + slot 专属凭证）；es 另支持 indexSuffix 可选（命名/物化解耦）+ precreateResource 全三态（契约矩阵见 `plugins/kailash-plugin-es/README.md`）；mysql = 单 database + slot user GRANT 权限级隔离；rabbitmq = 每 slot 随机 vhost + 凭证组共享 AMQP 用户（单实例 4.x，无版本路由）；redis-pinned/ns = 路由类（Camellia proxy 数据面 + `supportsAgent()` false 覆写）。**仓内位于 `plugins/` 子目录**（`plugins/pom.xml` 聚合层下登记，见「如何新增一个插件」节） |
| `kailash-web` | 简易管理 UI：Vue 3.5 + Vite 8 + Arco Design（slots/snapshots/categories/users 四页 + login/probe 抽屉/acquire/credentials/profile 弹窗，亮暗双主题）。Maven 构建时跑 pnpm build 产 dist，打进 `kailash-app` jar（BOOT-INF/classes/static/）由 app 一体伺服；API 层消费 pnpm workspace 依赖 `kailash-client-ts`（kailash-client-typescript 模块——生成层 + wrapper 入 git） |
| `clients/kailash-client-java` | category-unaware 生成 client + 通用封装（`KailashSlot`/`KailashSlotExtension`）。**永不含 category 专属物** |
| `clients/kailash-client-python` | Python client：全量生成（api + models + runtime 支撑件入 git，pydantic v2）+ 手写 wrapper 门面 `kailash_client/client.py`（`KailashClient`） |
| `clients/kailash-client-{typescript,javascript,rust,go}` | 同范式各语言 client（全量生成入 git + 手写 wrapper 门面：ts `src/client.ts`（`KailashClient`）/ js `src/wrapper.js` / go `facade.go`（`KailashFacade`）/ rust `src/wrapper.rs`）。**仓内位于 `clients/` 子目录**（`clients/pom.xml` 聚合层下登记） |
| `client-codegen/` | 第三方 client 生成入口（stub pom + README 命令模板——为任意实例的全部 category 生成各语言 DTO） |

## 部署栈（deploy/）

仓内 `deploy/` 提供三套面向真实部署的参考 Compose 栈，与本地自动化测试栈分开：

| 栈 | 内容 | 宿主端口 |
| --- | --- | --- |
| `deploy/full/` | 全部 11 类 + 独立 cdp-relay + 隧道 server + 公共数据面 agent + 一次性 init 容器 | `4xxxx` |
| `deploy/standard/` | PostgreSQL / Elasticsearch / redis-pinned / MinIO / MySQL 8 / RabbitMQ / Chrome | `12xxx` |
| `deploy/embedded/` | kailash 内嵌 agent + 仅 PostgreSQL（单 JVM、SQLite） | `14xxx` |

每栈自带 `docker-compose.yml`、`.env.example`/`.env.local.example`、`stack.json`、`configs/`
与薄入口（`ops.py` / `up.py` / `down.py` / `init.py` / `check.py` / `user.py` / `backup.py` /
`restore.py` / `update-deps.py`）；启停、建号、检查、备份、镜像升级的实现在共用
`deploy/ops/`（纯 Python 标准库）。首次部署：

```bash
cd deploy/full
cp .env.example .env
python3 init.py
docker compose --env-file .env --env-file .env.local pull && python3 check.py && python3 up.py
python3 check.py --smoke-slot
```

embedded 栈例外：init 镜像（`kailash-init-local:dev`）与组合镜像都是本地构建、registry 上
不存在，不能先 `pull`/`check`（镜像齐全性 preflight 会直接失败）——顺序见 `deploy/README.md`
「通用流程」的 embedded 例外流程（仓根构建 init 镜像 → init → up（内部 build）→ check）。

完整说明见 `deploy/README.md` 与 docs-site 的「部署自己的实例」「Compose 栈参考」。

### slot 超时清理

每个 slot 有死期 `expiresAt` = acquire 受理时刻 + 有效 TTL。有效 TTL = spec
`timeoutSeconds`（**必填**，∈ [1, max]；不传 → 400 `wxcount.validation.failed`；0/负数/超帽 → 400 `kailash.invalid_argument`；上限
`kailash.slot.max-timeout` 缺省 1h；Duration 带单位，无后缀按小时）。`SlotTimeoutSweeper` 每
`kailash.slot.scan-interval`（默认 60s）扫一遍，到期 slot 复用 `release` 自动回收（三态全清，
连底层资源一起 deprovision；deprovision 失败保持 FAILED 下轮重试）。消费者从 acquire 响应的 `expiresAt`
（ISO-8601）可读死期；TTL 是兜底——尽早 release 靠主动 close/teardown，每个 acquire 点按实际所需传字面量。

## 文档站（docs-site/）

使用指南站（Getting Started → 概念 → 十一类资源 → 六语言 client → 指南 → 运维 → 插件开发 → API/FAQ + 博客），
MkDocs Material 双语（英文主 + `*.zh.md` 中文孪生），纯静态，部署 GitHub Pages（mike 版本化）。
本地预览 `python3 docs.py serve`（绑 0.0.0.0:8000——本机与局域网都可达 http://<本机IP>:8000/kailash/）；门禁 `python3 docs.py check`
（strict 构建 + 双语配对 + 内网痕迹扫描 + **端点对照**——api-reference.md 端点表与 controller 注解不一致即红）。

**硬约定**：公开契约面变更——REST 端点增删/改路径、DTO/spec 字段增减、权限级别变化、
行为语义变化（含错误码/状态码）——**必须同批更新 `docs-site/` 对应页面**，review 时发现未同步即打回。
docs.py check 挡机械漂移（坏链/缺孪生/端点表），语义同步靠这条约定 + review。

## 构建

需要 JDK 25、Maven（或仓内 `mvnw` wrapper）；`kailash-web` 模块另需 node + pnpm（见下）。
容器型单元测试（Testcontainers）需要 docker 可用，容器镜像 tag 与 meta 加密测试密钥经环境变量注入：

```bash
export POSTGRES_IMAGE=postgres:18.4 MYSQL_IMAGE=mysql:8.4 REDIS_IMAGE=redis:8.8.0
export KAILASH_META_ENCRYPTION_KEY=MDEyMzQ1Njc4OWFiY2RlZjAxMjM0NTY3ODlhYmNkZWY=   # Base64 32 字节测试密钥，仅限隔离测试
mvn install              # 编译 + 打包 + 单元测试（web UI 与 java client 构建面随 reactor）
mvn install -Dkailash.ui.skip=true    # 跳过前端构建，产出无 UI 的 jar（GET / 404；REST/API 面完全不变）
```

集成测试面向内部测试环境，不随公开仓发布；公开 CI（`.github/workflows/`）跑 `mvn install`
单元测试口径 + 六语言 client 的独立构建/冒烟 job。

### kailash-web（内嵌 UI）构建前置

`kailash-web` 模块的 Maven 构建内部跑 `pnpm install + pnpm build`（前端 dist 进 jar），需要 node + pnpm：
前端构建链基于仓根 `pnpm-workspace.yaml`（三包：kailash-web / clients/kailash-client-typescript /
clients/kailash-client-javascript）——web 经 `kailash-client-ts` workspace 依赖消费 ts client dist
（故 `-pl clients/kailash-client-typescript` 须先于 `-pl kailash-web` 构建）：

```bash
corepack enable          # 一次性：激活 corepack（pnpm 版本由 kailash-web/package.json 的 packageManager 字段锁定）
```

UI 迭代单独验证（不经 Maven）：`cd kailash-web && pnpm build`（vue-tsc + vite build，全类型检查）。

## 版本号与发布

**版本单一源 = `.mvn/maven.config` 的 `-Drevision=X.Y.Z` 一行**（裸 mvn/mvnd/mvnw 自动读取；
全部 pom 为 `${revision}`，flatten-maven-plugin 在 install/deploy 时解析为真版本写入发布 pom）。
改版本 = 改这一行，不要再动任何 pom。

公开发布全部走 GitHub Actions，两段式（详见 `.github/workflows/`）：

- **Pages 日常发布**：`.github/workflows/release-maven-pages.yml`（workflow_dispatch，
  输入 `release_tag`（`vX.Y.Z`）+ 完整 40 位 `release_sha`，模式 `dry-run` / `publish` /
  `verify-existing`）——checkout 固定 SHA、校验 tag/maven.config revision 一致、公开
  settings + 空 m2 构建（`-Prelease deploy -DskipTests -Dkailash.ui.skip=true
  -DskipUpload=true`）生成 bundle，`prepare-pages` 校验签名与排除清单后发布到
  `qiangyt/maven` Pages 静态仓（匿名可拉）。每个 release 都发。
- **Central 定期复用**：`.github/workflows/release.yml`（surface=maven 或 all，同样
  提供 `release_tag`/`release_sha`）——`rebuild-central` 按 Pages manifest 逐文件
  SHA-256 校验重建 bundle（不 checkout 源码、不跑 mvn、不读 GPG 私钥），
  `upload-central` 上传 Portal（USER_MANAGED，轮询到 VALIDATED 后人工 Publish）。
  只挑对外有意义的版本发，禁止从源码直接发 Central。

消费方式与仓库配置文档在 docs-site：`docs-site/clients/maven-repository.md`
（双语，含 Pages/Central 版本差异、项目级/用户级仓库配置、GPG 指纹显式验签）。

六语言 client 的包版本一律随 kailash revision（同号发布，无手工维护点）；maven 构件走上述
Pages/Central 两仓；Python/TS/JS 分别经 PyPI/npm 消费（`pip install kailash-client`、
`npm install kailash-client-ts` / `kailash-client-js`），Rust 经 crates.io
（`kailash-client`），Go 经模块路径消费（clone 本仓后按 release tag 钉版——见 Go client 页）；
从源码目录安装亦可。安装示例见 docs-site 各 client 页。

## 认证（双模：local 自管账号 / external 对接外部 IdP）

管理面全 API 认证化（无「关认证」开关）：AuthFilter 只拦 `/api/*`；`/actuator/health` 与 `/v3/api-docs` 保持匿名，`/actuator/metrics` 与 `/actuator/prometheus` 仅 ROOT 可调（USER/AGENT 返回 403）。Prometheus 采集须在 `Authorization: Bearer <ROOT token>` 头中带 ROOT token，不能使用普通 USER 或 AGENT token。
认证模式 `kailash.auth.mode`（env `KAILASH_AUTH_MODE`，值域 `local|external`，缺省 `local`，拼错值绑定期拒启动）——**切换 = 配置 + 重启，无代码改动**。

### meta 数据库加密密钥（必填）

`KAILASH_META_ENCRYPTION_KEY` 必须是 Base64 编码的 32 字节密钥，无默认值；app 启动与 Flyway 迁移使用同一值。生成方式：`openssl rand -base64 32`。密钥经部署秘密管理渠道注入，不进 git、日志或镜像；隔离测试环境可注入固定测试值，仅限隔离测试、禁用于生产。

加密范围：`ka_slot.credentials_password`、`credentials_token`、`spec`，`ka_operation.payload`、`result`，`ka_credential_group.password`；用户名不加密。算法为 AES-256-GCM，密文带 `v1:` 版本前缀；缺键、非法密钥、密文损坏或未知版本直接失败，没有明文回退。

已有部署升级顺序：**停写 → 备份 meta DB 与 agent 快照 → 给新 app 容器注入密钥 → 启动并让 Flyway 执行加密迁移（每 500 行一批加密旧明文）→ 健康检查与 acquire/use/release 实测 → 恢复写入**。不能只更换环境变量做轮换：旧 `v1` 数据需用旧密钥解密、新密钥重新加密，并先验证备份恢复。

### local 模式（缺省）

- **双通道**：HTTP Basic（无状态每请求验）或 `POST /api/auth/login`（body `{username, password}`）换 Bearer token（不透明随机串，TTL 默认 12h，`kailash.auth.token-ttl` 可配）；`POST /api/auth/logout` 吊销当前 Bearer token（幂等）。
- **root 初始密码**：env `KAILASH_ROOT_PASSWORD`（缺失 fail-fast 拒启动）。seed 幂等——已存在则跳过，不覆盖已改密。
- **建用户四件套**（ROOT 专用）：`POST /api/users`（body 含 `username`/`nickName`/`password`）、`GET /api/users`、`DELETE /api/users/{id}`（名下无活跃 slot 才可删）、`PATCH /api/users/{id}/password`（ROOT 改密不验旧密）；普通用户自改 `PATCH /api/users/me/password`（验旧密）。
- **角色**：ROOT（用户四件套、category enable/disable 热切换、hatchet admin 租户删除）/ USER（本人 slot 日常）/ AGENT（数据面服务账号，仅 dataplane 内部端点、category 只读与 auth 自管理）；external 角色优先级为 ROOT > AGENT（专用 agent-roles 或精确 agent-users 命中）> USER；slot 操作仅 owner 或 ROOT（ownership 隔离）。
- **`nickName` 字段**：全库唯一、必填（`@NotBlank`），root seed 昵称即用户名 `"root"`。

### external 模式（对接外部 IdP，如 wxcount-iam）

用户/凭证权威源 = 外部 IdP——本仓 ka_user/ka_token 验证链全部不走：

- **通道收窄为 Bearer JWT**：`Authorization: Bearer <JWT>`（IdP 签发）经 JwksVerifier 验签（Ed25519/EdDSA + JWKS 拉公钥（15min 缓存）+ issuer 严格字符串匹配 + `aud` 包含配置 audience）；Basic（即使凭证正确）与 `?token=` query 回退（local 模式的 CDP 生态通道）一律 401——external 模式下 kailash 不是凭证权威源。
- **本地用户管理写面 501 `AUTH-1011`**（`kailash.auth.mode_external`，消息指引「用户管理归 IdP」）：建用户写面/本人写面（`POST /api/users`、`DELETE /api/users/{id}`、两处 `PATCH` 改密、`PATCH /api/users/me`）与 login/logout 经 facade 模式门全拒（ROOT 一样被拒——本地账号写面整体关闭）；`GET /api/users` 与 `GET /api/users/me` 切 IdP 目录数据源（目录不可达 503——不编造用户或空列表）。
- **slot `ownerUsername`/`ownerNickName` 远程补全**：经 RemoteUserDirectory 拉目录补展示列；目录不可达降级置空、仍出列表（warn 留痕，主数据不因展示列失败）。
- **web 登录走 OIDC redirect**（oidc-client-ts）：登录页按后端挑战头分流（运行期探测），OIDC client 参数是**构建期**烙进 dist——`VITE_KAILASH_OIDC_CLIENT_ID` / `VITE_KAILASH_OIDC_AUTHORITY`（可选 `VITE_KAILASH_OIDC_SCOPE`，缺省 `openid profile`）。
- **配置面（external 键族，经部署栈 compose override 注入；compose 层缺必填键 `${VAR:?missing}` 插值 fail-fast）**：`KAILASH_AUTH_MODE=external` + `KAILASH_AUTH_EXTERNAL_ISSUER` / `_JWKS_URL` / `_AUDIENCE`（token 的 `aud` 必须包含此值）/ `_IAM_BASE_URL`（kailash 容器视角的 IdP API 拨号地址）/ `_IAM_TOKEN`（IdP 目录服务凭证 JWT）/ `_IAM_TENANT_CODE`（用户目录租户）**六键必填**（缺任一或空白启动 fail-fast）+ `_ROOT_ROLES`（映射 ROOT 的权限码，逗号分隔；直接配 Spring 时缺省 `KAILASH_ROOT` 只是占位——对接真实 IdP 必须配成其真实权限码）+ `KAILASH_CDP_RELAY_CONTROL_PLANE_TOKEN`（映射为 AGENT 的 relay 专用用户 token，`sub` 在 `_AGENT_USERS` 里——不要用管理员 token 或机器流 token）+ `_AGENT_ROLES`（映射 AGENT 的权限码，逗号分隔，缺省 `KAILASH_AGENT` 同为占位、不配则这条通道不命中；不得配共享权限码）+ `_AGENT_USERS`（允许映射 AGENT 的 token `sub` 精确列表，缺省空；与 `_AGENT_ROLES` 的权限码任一处命中即可）+ `_WEB_AUTHORITY`（可选——浏览器可达 IdP 基址，与 `VITE_KAILASH_OIDC_AUTHORITY` 同值；kailash-app CSP connect-src 放行源，external web 登录才需要，不配则 discovery fetch 被 CSP 拦死、login 页挂死）。external 下 `KAILASH_ROOT_PASSWORD` 仍必填（RootUserSeeder 仍 seed 本地 root 行——账号体系双模并存期现状）。
- **映射语义（token 侧与目录侧调同一个函数 `ExternalRoleMapper`）**：token 的 roles claim（IdP 签发的有效权限码）含任一 `_ROOT_ROLES` 的码 → ROOT；否则含任一 `_AGENT_ROLES` 的码，或 `sub` 精确命中 `_AGENT_USERS` → AGENT；否则 USER。保持两个缺省值时没有人经映射码成为 ROOT/AGENT，所以 external 部署必须配真实权限码（持该码的人即 kailash 管理员）。
- **目录角色与 token 一致**：external 下 `GET /api/users` 返回的 `role` 列与 `GET /api/users/me` 返回的本人角色，都按 IdP 目录返回的 roles（该用户有效权限码）判定，与 token 侧是同一个映射函数、同一份映射码——同一个人列表里的角色、本人端点角色与它拿 token 请求时的角色一致。权限变更后有个短窗口：目录快照缓存 5 分钟，旧 token 的 roles 到过期前不变。

## 多语言 client（client-codegen）

范式：**全量生成 + wrapper 门面**——api + models + runtime/支撑件
全部从 spec 生成入 git（openapi-generator 7.23.0；ts 用 typescript-fetch——老 typescript 生成器
有 oneOf bug 已禁用），每语言一个手写薄 wrapper 构造门面（ts `src/client.ts` `KailashClient` /
python `kailash_client/client.py` / js `src/wrapper.js` / go `facade.go` `KailashFacade` /
rust `src/wrapper.rs`）。spec 单一源 = 在跑实例 `GET /v3/api-docs`（第一方/第三方 category 无差别，
disabled 的 category 也在 spec 中；**该端点与 `/actuator/health` 不经认证**，生成链路零凭证依赖；`/actuator/metrics` 与 `/actuator/prometheus` 仅 ROOT 可调）。
以后加端点只重跑生成，零人工镜像税；wrapper 只在认证范式变化时才动。

**认证（AuthFilter 双通道）**：构造 wrapper 时传 `(username, password)` 即每请求 HTTP Basic；
`login()` 便利方法换 Bearer token（TTL 12h），`logout()` 吊销 token 回落 Basic（或清头）。
复杂注入（middleware 链、自定义 fetch）不经 wrapper，直接组装生成层 Configuration（kailash-web
即此用法）。以上为 local 模式范式；external 模式下 Basic/login 关闭（401/501，见「认证」external 段），
wrapper 侧不经凭证参数、由调用方经生成层 Configuration/middleware 注入 `Authorization: Bearer <JWT>`。

**audit export 流式契约（全链流式）**：`GET /api/audit/events/export`
在 spec 里显式声明 200 = `application/x-ndjson` + `format: byte`（**全仓唯一**）+ `x-kailash-stream-response`
操作级扩展（OpenApiConfig tagger 按「2xx 响应 schema format: byte」自动打标——mustache 无字符串比较
能力，各生成器对 format: byte 的内建旗标不一，六语言模板统一读布尔扩展分支）。各语言流式通道
（消费方负责关闭/读尽）：

| 语言 | 通道 | 形态 |
| --- | --- | --- |
| java | 模板分支 → `HttpExchange.getStream`（wxcount-common） | `java.io.InputStream`（try-with-resources close） |
| python | `templates/api.mustache` 覆盖（rest.py 本就 preload_content=False） | `Iterator[bytes]`（64 KiB 块迭代，耗尽自动释放连接） |
| typescript | `templates/apis.mustache`+`runtime.mustache` 覆盖（StreamApiResponse） | `ReadableStream<Uint8Array>`（fetch body） |
| javascript | wrapper `auditEventsExportStream`（fetch 通道；生成层 superagent 无流） | `ReadableStream<Uint8Array>` |
| go | `templates/api.mustache` 覆盖 | `io.ReadCloser`（`AuditEventsExportExecute` 第一个返回值） |
| rust | `templates/reqwest/api.mustache` 覆盖（**库子目录必须镜像**，平铺被忽略） | `impl Stream<Item = reqwest::Result<Bytes>>`（bytes_stream） |

web 导出消费点（`AuditEventsTab.vue`）走 Raw 形态 `response.raw.blob()`——流式化后零改动兼容。

**错误呈现统一（仿 kailash-web `apiErrorMessage` 模式）**：服务端错误体契约 =
wxcount `ErrorResponse`（`{code, message, messageKey, args}`，messageKey/args 可缺）。各语言
wrapper 提供结构化错误 `KailashApiError`（**status + messageKey + message** 三件套）+ 生成层
错误的转换入口——401/403 及其余 4xx/5xx 同路径：`message` 取 ErrorResponse.message（兜底
statusText/reason/「HTTP 状态码」），`messageKey` 供调用方 i18n/分支；body 缺失/非 JSON/无
message 字段一律兜底不抛。调用范式（catch 块统一转换，不逐端点包装）：

- python：`except ApiException as e: err = KailashApiError.from_api_exception(e)`（包顶层导出）。
- typescript：`catch (e) { const err = await KailashApiError.fromUnknown(e); }`（`src/index.ts`
  导出；ResponseError → 读 body 提取，FetchError/TypeError → status 0 + cause message）。
- javascript：`catch (e) { const err = KailashApiError.fromUnknown(e); }`（`kailash-client-js/wrapper`
  re-export；superagent 错误 err.status/err.response.body 同步提取，无 status → status 0）。
- rust：`KailashApiError::of(&err)`——生成层 `Error::ResponseError`（有 HTTP 响应体）→
  `Some(KailashApiError)`；Reqwest/Serde/Io 变体（网络层失败）→ `None`，调用方自行处理。
- go：`resp, err := api.Execute(); if apiErr := kailashclient.AsApiError(resp, err); apiErr != nil {...}`
  ——Status 取 resp.StatusCode（网络层失败 resp 缺失 → 0），`*GenericOpenAPIError.Body()` 解析
  ErrorResponse。
- java：**已在生成层之下内建**（无需 wrapper 新增）——生成 api 走 wxcount-common `HttpExchange`
  → `DefaultRemoteErrorMapper`：4xx/5xx 按 status 映射到 wxcount-common 的对应异常类型
  （401→`UnauthorizedException`、403→`ForbiddenException` 等），异常携带
  `RemoteErrorCode(code, messageKey, httpStatus)`（body 非 ErrorResponse 时本地错误码兜底）。
  调用方：`catch (BaseException e) { e.getErrorCode().messageKey(); e.getMessage(); }`。

**超时/重试立场：client 不托管，调用方负责**。wrapper 不加自有超时阈值、不做自动重试（重试
策略含幂等性判断，只能由调用方按业务语义决定）。需要超时/重试时调用方经生成层配置或调用
上下文注入：python 经生成 api 的 `_request_timeout` 调用参数（或 `Configuration` 的 urllib3
池配置）、ts 经自定义 `fetchApi`（AbortSignal.timeout）、js 经 `ApiClient.timeout`（superagent，
默认 60s）、rust 经 `Configuration.client`（自建带 timeout 的 reqwest client）、go 经 context
deadline / `Configuration.HTTPClient`、java 经 `KailashApiClient.builder().timeout(...)`（kailash 侧
工厂，预挂 connection 多态子类 serializer——勿用裸 `ApiClient.builder()`，见 kailash-client-java
README）。

java client 是模板定制生成路线（`kailash-client-java`：自定义 api.mustache + typeMappings 把
spec schema 映射到 kailash-sdk DTO，generateModels=false）；audit 全端点已实——export 走流式契约
（spec 响应声明 `application/x-ndjson` + `format: byte` + `x-kailash-stream-response`
扩展，模板按扩展分支产 `InputStream` 形态、委托 wxcount-common `HttpExchange.getStream` 不预读响应体，
消费方负责 close）；排除清单仅剩 CdpDiscoveryControllerApi（cdp json 端点返回 JsonNode，无映射价值）。

### 第三方生成（plugin 作者/任意消费方）

clone 本仓 → `cd client-codegen` → 按语言跑（`<url>` 换成你自己的 kailash 实例；产物自包含）：

```bash
# python（pydantic v2）
mvn org.openapitools:openapi-generator-maven-plugin:7.23.0:generate \
  -Dopenapi.generator.maven.plugin.inputSpec=http://<host>:18080/v3/api-docs \
  -Dopenapi.generator.maven.plugin.generatorName=python \
  -Dopenapi.generator.maven.plugin.output=<输出目录> \
  -Dopenapi.generator.maven.plugin.packageName=kailash_client \
  -Dopenapi.generator.maven.plugin.generateApis=true \
  -Dopenapi.generator.maven.plugin.generateSupportingFiles=true \
  -Dopenapi.generator.maven.plugin.generateApiTests=false \
  -Dopenapi.generator.maven.plugin.generateModelTests=false \
  -Dopenapi.generator.maven.plugin.generateApiDocumentation=false \
  -Dopenapi.generator.maven.plugin.generateModelDocumentation=false

# rust / go / typescript-fetch / javascript：同命令，generatorName 分别为 rust / go / typescript-fetch / javascript
#（generateApis=true + generateSupportingFiles=true——全量产物自包含，直接可用；rust 需注意
#  default feature 是 native-tls，要 rustls 自行翻转 Cargo.toml 的 [features]）
```

前置：JDK 17+ 与 maven（插件 jar 经 maven central 拉取）。

### javascript client 的 node ESM 消费注意

生成 index.js 的 api 层是 extensionless import（`import X from "../ApiClient"`——设计给
babel/bundler 解析），**node 原生 ESM 直接 import 主入口不可用**。消费路径二选一：

- 经 bundler（webpack/vite 等）消费——bundler 的 resolve 自动补后缀，主入口可用；
- node 直跑场景深路径 import wrapper：`import { KailashClient } from "kailash-client-js/wrapper"`
  （package.json `exports` 已映射 `./wrapper` → `src/wrapper.js`）。注意生成 api 层内部的
  extensionless import 在纯 node 下仍解析不了——须自配 node resolve hook 补后缀
  （loader hook 仅运行时挂钩、不改生成物）。

## MCP server（/api/mcp）

kailash 内嵌 MCP server（streamable HTTP，`/api/mcp`，随 kailash-app 启动，无独立进程）——任何支持
streamable HTTP 的 MCP client（ZCode / Claude / Codex / Gemini 等）拿任何合法 kailash 用户凭证
（local 模式 Basic；external 模式 Bearer JWT）即可连接，工具以**调用者本人的身份和角色**执行（slot
ownership 隔离照常生效，只有 owner 本人或 ROOT 可 release）。

工具 15 个：category 发现（list_categories / describe_category / list_instances）、slot 生命周期
（acquire_slot / release_slot / provision_slot / snapshot_slot / restore_snapshot）、只读查询
（list_slots / list_snapshots / get_slot_health / get_slot_logs / get_slot_stats / get_slot_history /
search_audit_events）。`describe_category` 返回每个 resource 的 spec 字段清单（自动内省）与插件自述的
用法示例——「这个 resource 怎么 acquire」问它即可。

client 配置（streamable HTTP + Basic 头；URL 以部署方提供的实际地址为准）：

```json
{
  "mcp": {
    "servers": {
      "kailash": {
        "type": "http",
        "url": "http://<kailash-host>:<port>/api/mcp",
        "headers": { "Authorization": "Basic <base64(用户名:密码)>" }
      }
    }
  }
}
```

Basic 头生成：`printf '%s' "<用户名>:<密码>" | base64`。账号向部署方领取（各用户用自己的账号——归属按
本人判定；无共享账号）。经 MCP acquire 的 slot 的 callerApp 恒为 `kailash-mcp`——审计与清理可据此区分
AI 会话手动 acquire 的 slot。管理面操作（category 热切换、用户管理、
hatchet 租户删除）不在 MCP 范围，走 REST；实例注册走 agent.yml 申报（不经 REST 也不经 MCP）。

skill 分发（`skills/`）：Agent Skills 格式的 kailash skill 真源在 `skills/kailash/SKILL.md`（工具速查 +
十一个 resource 用法卡 + 排障 playbook，英文），`python3 skills/install.py`（Linux/macOS）/ `install.ps1`
（Windows）从 GitHub release 下载安装到各 agent 的 skill 目录（`--scope user|project`、`--agents` 多选）；
维护侧 `skills/package.py` 打包 asset、`skills/upload-release.py` 显式上传。

## 部署形态约束：meta store 与水平扩展

**kailash 按真水平扩展设计、单实例上线——当前仅支持单实例部署，多实例未验证、不支持**——slot 生命周期的
并发互斥全部落在 meta DB 层（acquire/return 等写事务的「锁定→复核→落库」原子性靠 DB 锁承载），但
**四个后台调度器（`SlotTimeoutSweeper` 超时回收 / `InstanceHealthScheduler` 实例健康探测 /
`TokenSweeper` 过期 token 清理 / `AuditRetentionCleaner` 审计留存清理）均无选主（leader election）
机制**——多实例下每个进程都会各自跑一套调度器，重复扫描/重复回收的行为未经验证。部署形态受
meta store 约束：

- **默认 SQLite = 单实例（单进程）形态**：sqlite profile 配 `hikari maximum-pool-size: 1` + xerial
  pragma（`journal_mode: WAL` / `busy_timeout: 5000` / `transaction_mode: IMMEDIATE`——写事务 BEGIN 即
  预留库写锁，是 MySQL 行锁（FOR UPDATE）在 SQLite 上的替代互斥形态；SQLite 无行级锁，engine 写路径的
  FOR UPDATE 子句被 Hibernate 方言剥除，写互斥由 IMMEDIATE 写事务 + 单连接池承载）。多进程共享同一
  SQLite 文件时跨进程只有文件锁 + busy_timeout（等待重试），**不构成正确性保证**——不要跑多个 kailash
  进程指向同一个 `KAILASH_META_DB_PATH`。
- **多实例（水平扩展）部署必须 `KAILASH_META_STORE=mysql`**：外部 MySQL meta DB 的行级锁（FOR UPDATE）
  才能承载多进程间的写互斥（放置锁/容量复核/锁序纪律按多实例正确设计）。这是**文档约定，不做启动强校验**。
- 多实例部署的并发验证为后续目标——**且上线多实例前必须先给四个调度器补选主机制**（现状无选主，见上）。

**slot 过渡态与 sweeper 对账（短事务设计）**：acquire / provision / release /
snapshot / restore 五条路径是短事务三段式：tx1 把行翻成过渡态（`ALLOCATING` / `PROVISIONING` /
`RELEASING` / `SNAPSHOTTING` / `RESTORING`，同时记 `prev_status` 前态、`state_changed_at` 打点）→
driver IO 在事务外跑 → tx2 落定终态；失败走 abort/revert 腿（acquire 删行、provision → FAILED、release
回前态等）。五个过渡态经 kailash-sdk `SlotStatus` 外露（GET/列表原样返回），目标行处过渡态时除只读外的
操作一律 409 `SLOT_TRANSITIONAL`（错误码 SLOT/1017、`kailash.slot.transitional`，语义 = 短暂可重试——
对手操作完成后自愈，与 SLOT-1002「状态不满足、不自愈」刻意分码）；relay 握手（relayCheckConnect）判定序
404→403→410→409，过渡态拒新握手（client 稍后重试）。进程崩溃在 IO 中途留下的卡死行由 sweeper 新增
对账循环兜底：`kailash.slot.transition-reconcile`（Duration，缺省 10min，须 ≥ `kailash.slot.scan-interval`
否则启动拒 CONFIGURATION_ERROR）阈值外仍滞留过渡态的行按五规则收敛（ALLOCATING/RELEASING 幂等
deprovision + 删行；PROVISIONING → FAILED；SNAPSHOTTING 槽回前态、ref 已落库的快照行保留；RESTORING
槽回前态），领取防重靠条件更新 CAS + deprovision 幂等双保险。

## 如何新增一个插件（category）

照 `plugins/kailash-plugin-demo` 嵌套模板（demo 是内存零容器实现，可直接对照）。一个插件 = 一个 `plugins/kailash-plugin-<cat>` 聚合模块（`plugins/pom.xml` 聚合层下登记），内含 **sdk + driver 两子模块**（详细契约级指南见文档站 `docs-site/plugin-development/` 四页——`anatomy.md` / `spi-contract.md` / `packaging-loading.md` / `testing.md`）：

**sdk 子模块**（`kailash-plugin-<cat>-sdk`，契约 jar，client/runtime 共用）：

1. **DTO/enum**（`com.wxcount.kailash.plugin.<cat>` 包）：具体 `SlotSpec`/`SeedSpec` 子类，类上标
   `@JsonTypeName("<cat>")`（鉴别名单一源——序列化任何一方都读类注解，消费方零注册写对 category）；
   实现 `category()`、`resourceName(String slotId)`（命名知识内聚在 DTO）、`SeedSpec.isEmpty()`；
   `SlotSpec.seed()` 默认返回 `null`（无 seed 的 category 如 hatchet 直接继承）。公共字段
   `requestedCredentials`/`precreateResource`/`version` 由 `SlotSpec` 基类承载。
2. **SpecModule 报到单 + ServiceLoader 注册**：实现 `com.wxcount.kailash.sdk.spi.SpecModule`（返回 `slotSpecType()`
   必填 + `seedSpecType()` 可空默认 null），并在 `src/main/resources/META-INF/services/com.wxcount.kailash.sdk.spi.SpecModule`
   登记实现类全限定名——**ServiceLoader 是 engine 发现报到单的唯一通道**（不再走 `@Bean`）。

**driver 子模块**（`kailash-plugin-<cat>-driver`，运行时 jar）：

3. **SlotDriver 运行时**：实现 `com.wxcount.kailash.sdk.driver.SlotDriver`（`categoryId()`/`acquire`/
   `provision`/`deprovision`/`snapshot`/`restore`/三个 probe + 可选 default 方法 `supportedVersions()`/
   `requiresInstances()`/`requiresAdminCredentials()`/`probeInstanceHealth()`；SPI 无 endpoint()/managementUrl() 方法）。
   `acquire` 返回四字段 `AcquireResult(credentials, resourceName, endpoint, managementUrl)`（driver 拥有 credentials
   与最终 resourceName 的决定权；不改名则原样返回 `slot.resourceName()`；实例池 driver 两端点传 null，engine 兜底取放置绑定的注册实例）。
   driver **不自起/不管理容器**——基础设施实例由部署侧注册进实例池（唯一通道 = 部署侧 kailash-agent 读 agent.yml 声明式申报、经 WS `agent.register` 全量替换——REST `PUT|DELETE /api/categories/{cat}/instances/{name}` 注册端点已随 agent-only 拓扑退役，`InstanceController` 仅剩 GET 列表被路由），driver 经 `InstanceCatalog.require(category, instanceName)` 解析含凭证句柄（详见契约级指南「实例池」节）。
4. **装配类 + imports**：`<Cat>PluginAutoConfiguration`（`@AutoConfiguration` +
   `@ConditionalOnClass(name = "com.wxcount.kailash.engine.KailashEngineAutoConfiguration")` 挂类级——engine 在场才装配，
   消费方只引 sdk jar 时天然跳过），暴露 `SlotDriver` `@Bean`；并在
   `src/main/resources/META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports`
   登记该装配类全限定名。**不再用 `@ConditionalOnProperty` 挂 enabled**（enabled 语义已收敛到 engine
   `CategoryEnablement`，见下）。
5. **测试与 e2e**：插件 IT 以 test-scope 依赖 `wxcount-common-test`（`ItInfraImages`——src/it 共享容器镜像）
   + `kailash-app` + `kailash-test`，boot class 用 `KailashItApplication`；黑盒 e2e 的组织方式见文档站
   plugin-development 的 `testing.md`。

**enabled 开关语义（CategoryEnablement 承载；缺省 false——出盒全 disabled）**：`kailash.plugin.<cat>.enabled`
缺省 false（env 基线）；部署栈按需 enable。运行期可经 `POST /api/categories/{cat}/enable|disable` 热切换
（覆盖持久化——重启保留；无覆盖行才回落 env 基线）。**driver bean 始终装配、spec 始终注册**（enabled 不门控
装配/注册/可见性）——enabled 只门控
acquire 前置检查（disabled → 400 `SLOT-1008 CATEGORY_DISABLED`）；**实例注册不受 enabled 门控**（起即注册待命）。
disable 有活跃 slot → 409 `SLOT-1002`；enable/disable 未知 category → 404 `SLOT-1009`。**无 master 开关**。

**chrome 插件配置键（`kailash.plugin.chrome.*`）**：`tunnel-host`（默认 `kailash-tunnel`——隧道 server 的
docker 网络名）= tunnel server 的 docker 网络名，**由 chrome 容器在自己的 docker 网络里解析**（engine 只透传不解析），
故 tunnel server 必须与 chrome 实例同网络（本期单 chrome 网络约束）；slot spec 带 `proxyPort` 时 driver 拼
`socks5://<tunnel-host>:<proxyPort>` 经 relay 注入 per-context 代理（反向隧道解浏览器容器看不到宿主
`127.0.0.1:*` 的 loopback 可达性），为空时携空参数直连。`public-base-url`（默认 `http://localhost:18080`）=
slot 对外 CDP 代理的公共基址，driver acquire 拼 slot endpoint（`<public-base-url>/api/slots/{slotId}/cdp`）用
——部署形态 kailash 不在本机时须显式配为消费方可达地址。hatchet 插件无自有配置键。

**装配单条件（engine 存在性门控）**：插件 driver 装配只受 ① engine 在场（`@ConditionalOnClass(name =
"com.wxcount.kailash.engine.KailashEngineAutoConfiguration")`，name 字符串形式——插件 main 编译期无 engine
依赖，engine 是 test scope，class 形式编译不过）门控。engine 存在性门控让「消费方只引插件 DTO jar（无
engine）」的 Spring context 天然跳过插件装配——消费方无需再手工 exclude
插件 auto-config。kailash server / 插件 IT 有 engine，正常装配。

**部署（/plugins 外挂挂载）**：第一方 driver 随 `kailash-agent` 镜像分发（引擎镜像 driver-free）；第三方插件
sdk jar + driver jar + 其 runtime 依赖丢部署栈的 `plugins/` 目录（如 `deploy/full/plugins/`）并解开对应
compose 内 `./plugins:/plugins:ro` 注释行：full/standard 挂在 `kailash-agent`，embedded 挂在 `kailash`。重启对应服务即加载；
挂到 full/standard 的 engine 容器无效，因为 driver 在 agent 执行。PropertiesLauncher 经
`LOADER_PATH=/plugins` 把外挂目录 jar 加入 classpath，auto-config 发现装配。
第三方插件 jar 丢该目录即可被加载。**重启才加载**（不支持热插拔）。
agent/内嵌宿主启动期**三阶段对账**——① 契约对账（撞号/契约残缺/名实不符）② manifest 版本对账
（driver jar `Kailash-Sdk-Version` major ≠ engine sdk major）③ classpath 版本分歧检测（同 artifact 多版本共存）
——任一不过 → fail-fast 拒启动。

## 许可证

kailash 按 **Business Source License 1.1**（BSL，源码可得 / source-available）发布，要点：

- **自用随便**：个人/企业下载、修改、部署（含生产环境）都允许，组织内部使用（含同一控制下的
  关联公司）永远允许；
- **对外提供服务须协商**：把 kailash（原版或修改版）以托管、管理或嵌入方式提供给第三方，
  须先获得作者商业授权（联系 qiangyt@wxcount.com）；
- **四年转真开源**：每个版本自发布日起满四年，该版本自动转为 MPL-2.0（OSI 认证开源证）；
- **六语言 client 保持 MIT**：`kailash-client-{java,python,typescript,javascript,rust,go}`
  不受上述限制，任意使用。

完整条款见 [LICENSE](LICENSE)（英文原文为准）。
