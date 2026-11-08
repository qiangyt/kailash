# 认证与归属

本页讲调用方怎么向 kailash 认证、三级角色各能做什么、以及 slot/快照归属怎么把用户彼此隔开。适合要把测试套件接上共享 kailash 的人，也适合在内置账号体系和外部 IAM 之间做选择的运维。

## 两种认证模式

`kailash.auth.mode` 选模式；切换 = 改配置 + 重启。

**`local`（默认）**——kailash 自管账号。有一个内建的 `root` 用户（密码来自环境变量 `KAILASH_ROOT_PASSWORD`；缺了它 kailash 拒绝启动），ROOT 再经 API 给人建 USER 账号、给数据面进程建 AGENT 账号。每个 `/api/*` 请求都要认证——豁免只有 `/actuator/*`（匿名）和登录端点本身——走两条通道：

- **Basic**——每个请求带 `Authorization: Basic ...`。脚本和 CI 用着方便；加固部署可以 `kailash.auth.basic-enabled=false` 把它关掉，毕竟它每次都发可逆凭证。
- **登录换 Bearer**——`POST /api/auth/login` 带用户名密码，换回一枚 token，有效期为 `kailash.auth.token-ttl`（默认 **12h**）；之后请求带 `Authorization: Bearer ...`。落库的只有 token 的 SHA-256；`POST /api/auth/logout` 可提前吊销，过期 token 由周期清扫物理删除。

两条通道都防枚举：密码错和用户不存在返回同一个 `401 AUTH-1002`，耗时也拉平；token 过期、被吊销、查无此 token 一律返回同一个 `401 AUTH-1003`。

另有一条窄口回退：`?token=<bearer>` **只在 CDP（Chrome DevTools Protocol）面路径**受理——WebSocket 升级 `/api/slots/{slotId}/cdp` 与 `/cdp/json/version|list` 发现端点——因为 CDP 生态的 stock 客户端没法给 WebSocket 升级请求带头。其余 REST 端点一律要求 `Authorization` 头、缺头即 401——token 不必出现在普通 API 面的 URL 里。

**`external`**——kailash 改为信任外部 IAM 提供方（任何兼容 OIDC / JWKS 的身份提供方）。经该提供方的 JWKS 端点验签的 Bearer JWT 是**唯一**通道：Basic 和登录端点关闭，本地用户管理端点一律答 `501 AUTH-1011`——用户管理归该 IAM，`GET /api/users` 也改为列它的用户目录。token 的 roles 里带配置的 root 角色码（默认 `KAILASH_ROOT`）即为 ROOT。external 模式要求 issuer/JWKS/目录等配置齐全；配了一半的 external 模式 kailash 拒绝启动，而不是收下无法验签的 token 带病运行。

## ROOT、USER 与 AGENT { #root-user-and-agent }

角色共三级。AGENT 是给数据面进程用的机器账号——独立 CDP relay 或 BYOC（bring-your-own-compute——数据面跑在你自己的机器上）的 `kailash-agent`（一 agent 进程一账号、不共享：实例归属、指令领取隔离、心跳归属都以 username 为共同键）；它不是第三类给人用的 slot 用户。

| API 面 | USER | AGENT | ROOT |
| --- | --- | --- | --- |
| slot 日常：acquire、provision、release、snapshot、restore——仅限**自己的** slot/快照 | 可 | — | 可 |
| category 发现与实例只读列表 | 可 | 可 | 可 |
| 其他只读视图：（自己的）slot 列表、`/api/users/me` | 可 | — | 可 |
| dataplane `authorize` | 可，仍查 slot 归属 | 可，执行相同检查 | 可 |
| dataplane `alive` | — | 可 | 可 |
| dataplane agent register / heartbeat / operations:poll / result / snapshots | — | 可 | 可 |
| 登录、登出与 token 自管理 | 可 | 可 | 可 |
| 用户管理：建 / 列 / 删用户、重置密码 | — | — | 可 |
| category 启停（`POST /api/categories/{cat}/enable\|disable`） | — | — | 可 |
| 实例注册 / 摘除（`PUT`/`DELETE /api/categories/{cat}/instances/{name}`） | — | — | 可 |
| hatchet admin 租户删除、审计查询/统计 | — | — | 可 |

`local` 模式下，参考栈的 `kailash-init` 经 `POST /api/users` 以 `role=AGENT` 自动建号。relay 用该账号的用户名和密码调 `POST /api/auth/login`，缓存 Bearer token；请求 401 时自动重 login 一次并重试原请求。AGENT 走一份默认拒绝的白名单，其余 `/api/*` 路径一律 403；它不能 acquire slot、管理用户或管理实例。

`external` 模式下，IAM token 的角色含任一 `kailash.auth.external.agent-roles` 列表项（缺省 `KAILASH_AGENT`）即映射为本控制面的 AGENT 服务账号；不含该角色的 token 仍照常映射 ROOT 或 USER。因此数据面进程（relay 或 agent）用 IAM 签发的 AGENT 服务 token 认证。握手 `authorize` 仍单独透传最终用户凭证，不会把服务 token 当成最终用户身份。

## 租户 { #租户 }

每个用户账号都归属一个**租户**——放置用它在候选实例里画边界（USER 的 slot 只落本租户实例）。租户是分配边界、不是权限放大：同一租户内的 slot 归属仍按用户隔离。ROOT 账号是平台级（无租户）、全见。你的租户 id 从哪来——请求体里**永远**自报不了——取决于认证模式：

1. **local 模式**——账号行上的 `tenantId`，ROOT 建号时指定；建号不带租户的落内建 `default` 租户。
2. **external 模式**——IAM 签发的 JWT claim，配置键 `kailash.auth.external.tenant-claim`（缺省 `kailash_tenant`）。该 claim 必须是 IAM 管理面控制的组织属性（与 root/agent 角色码同级）——用户不能在自己 profile 里自设；这是部署前提，kailash 侧无法校验来源。映射是 **fail-closed** 的：token 带了 claim 但值不在租户注册表内 → 直接 403 拒绝，**不会**静默落进 `default`；只有完全不带 claim 的机器流 token 才降级到 `default`。
3. **AGENT 账号**——服务账号上的租户，建号时定死。BYOC agent 的注册报文不能自报租户或池归属——两者都是账号属性。

## clientId 放置偏好 { #clientid-placement-hint }

acquire 请求里可选的 `clientId`（≤128 个可打印字符）是**放置偏好**，亲和键为 (租户， clientId, category)：同一个 id 反复 acquire 会尽量回同一实例（多个 runner 共用一个服务账号时给每个 runner 配不同 `clientId` 就靠它）。它**不是安全边界**：不参与任何权限判定，伪造别人的 `clientId` 至多在**同租户内**抢占其亲和偏好。亲和记录是尽力而为——24h 不用即过期，目标实例不可用时会被改写。

## 归属隔离

每个 slot 记录 owner（acquire 用户的 id），每个快照记录取材时 slot 的 owner。动别人的 slot 或快照——读和写都一样——是 `403 AUTH-1004`；ROOT 是万能放行；没有 owner 的行只有 ROOT 能碰。存在性永不泄露：查无此行先回 `404`，归属检查在其后，所以"存在但不是你的"和"不存在"无法区分。

系统内部路径也按同一套规则玩：超时 sweeper 以系统身份回收过期 slot，该身份按 ROOT 算——见 [slot 与生命周期](slots-lifecycle.zh.md)。

## ID 不可猜测

`slotId` 和 `snapshotId` 都是服务端生成的 nanoID——`slot-` / `snap-` 前缀加 21 个 URL-safe 字符，约 126 bit 熵，与 UUID v4 相当但更短。客户端永远不能自选 id，猜别人的 id 也不现实——这正是上面"404 先于 403"约定敢依赖的前提。

## 接下来

按 owner 计的配额规则见[快照](snapshots.zh.md)；让你自己的多个 slot 共享一套登录的凭证组见 [spec 与凭证](specs-credentials.zh.md)。
