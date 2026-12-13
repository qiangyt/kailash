---
tags: [administration]
---

# 外部认证（IAM）

团队已有 IAM，就不必再给每个人维护一套 Kailash 登录信息。把认证模式从默认的
`local` 切到 `external`，由 IAM 签发 token，Kailash 校验并映射角色。
下面先说明哪些行为会变，再列配置和切换步骤；通用的角色、归属与 token 规则见
[认证与归属](../concepts/auth-ownership.zh.md)。

## 两种模式，一个开关 { #two-modes-one-switch }

`kailash.auth.mode`（env `KAILASH_AUTH_MODE`）选模式：

- **`local`（默认）**——kailash 自管账号；本页内容在那里不引起任何变化。
- **`external`**——kailash 信任外部 IAM 提供方（任何兼容 OIDC / JWKS 的身份提供方）：经该提供方的 JWKS 端点验签的 Bearer
  JWT 是唯一入口。

切模式 = **改配置 + 重启**——没有热切换。值拼错（如 `externl`）会在启动期被拒，不会静默
乱行为。共享 full 参考栈维持 `local`；`external` 面向与 IAM 同部署的独立/交付形态。

## external 模式下什么变了 { #what-changes-in-external-mode }

- **Bearer JWT 是唯一通道。** token 经 IAM 的 JWKS 端点验签（键集缓存 15 分钟），`iss`
  claim 必须与配置的 issuer 严格相等，`aud` claim 必须包含配置的 audience。Basic 认证和 `?token=` query 回落回 `401`；login
  端点回 `501 AUTH-1011`（见下一条）。
- **用户管理搬进 IAM。** 本地用户管理写端点回 `501 AUTH-1011`（`MODE_EXTERNAL`）——包括
  `POST /api/auth/login`，因为登录本身就属于本地用户体系；`GET /api/users` 与
  `GET /api/users/me` 改读 IAM 的用户目录而不是本地表，`/me` 返回服务端算好的调用者角色，
  列表角色也与 token 侧用同一套映射。AGENT 账号不能使用管理界面，调 `/me` 会收到 `403`。
- **Web 界面改成跳转。** 登录表单换成「Sign in with IAM」按钮，走 OIDC 跳转（见
  [Web 界面](../guides/web-ui.zh.md)）。
- **ROOT 是映射来的，不再 seed 出来用。** token 的 `roles` claim 含任一配置的 root 映射码
  即为 ROOT。这些 roles 是 IAM 的码，所以映射码必须配成真实存在的码——见
  [映射码必须是真实权限码](#mapping-codes-must-be-real-permission-codes)。
- **AGENT 映射。** token 的 roles 含 `kailash.auth.external.agent-roles` 中的专用权限码（缺省
  `KAILASH_AGENT`，同为占位，见下节），或 `sub` 精确命中 `kailash.auth.external.agent-users`，任一处命中即映射
  AGENT；ROOT 优先。不要把 `IAM_TEAM_VIEW` 等共享权限配进 `agent-roles`。
- **`KAILASH_ROOT_PASSWORD` 仍然必填**——本地凭证路径虽关了，root 行照常 seed。

## 六个必填配置 { #required-keys-six-all-or-nothing }

下面六个值要一起配好。缺少或留空任何一个，external 模式就不会启动；否则服务无法
完整校验 token 或读取用户目录：

| 属性 | env | 含义 |
| --- | --- | --- |
| `kailash.auth.external.issuer` | `KAILASH_AUTH_EXTERNAL_ISSUER` | 期望的 token issuer——与 `iss` claim 严格字符串比对 |
| `kailash.auth.external.audience` | `KAILASH_AUTH_EXTERNAL_AUDIENCE` | 期望的服务受众——token 的 `aud` 列表必须包含这个完全相等的值 |
| `kailash.auth.external.jwks-url` | `KAILASH_AUTH_EXTERNAL_JWKS_URL` | 验签公钥的 JWKS 拉取端点 |
| `kailash.auth.external.iam-base-url` | `KAILASH_AUTH_EXTERNAL_IAM_BASE_URL` | 拉用户目录的 IAM API 基址——**kailash（容器）视角** |
| `kailash.auth.external.iam-token` | `KAILASH_AUTH_EXTERNAL_IAM_TOKEN` | 服务凭证：kailash 调目录用的 Bearer token |
| `kailash.auth.external.iam-tenant-code` | `KAILASH_AUTH_EXTERNAL_IAM_TENANT_CODE` | 读哪个 IAM 租户的用户目录 |

`local` 模式下这些键既不校验也不消费——纯忽略。

## 对齐 IAM 的 audience { #matching-the-iam-audience }

IAM 提供方从 OAuth2 client 的 `idp.audience` 设置取 access token 的 `aud`；没配这个设置时，
用 OAuth2 client id。第一方 client 种子把 `idp.audience` 设成自己的 client id。
`KAILASH_AUTH_EXTERNAL_AUDIENCE` 要填这个实际值，不能默认填 client id。`iam-token` 目录服务
凭证与它无关：那只用于调目录，不决定期望的 audience。relay 用一个能映射成 AGENT 的专用 IAM 用户：它的精确
`sub` 列在 `KAILASH_AUTH_EXTERNAL_AGENT_USERS` 里，或 roles 含 `agent-roles` 配的码。不要给 relay 配管理员
token（能过同一道门禁，但带着全部权限），也不要配机器流 token（不带 roles，subject 没被列入就映射成 USER）。
只持 `IAM_TEAM_VIEW` 这类共享权限的用户仍是 USER。目录机器 token 不能复用成 relay 凭证：两者的 audience 不同。

仓内 external 栈从种子 SPA client 的设置注册 `kailash-web`，每次种子都会强制核对并修正
`idp.audience`，包括复用已有 IAM 数据库行的路径。所以 access token 带的是这个 audience，
不是新 client id `kailash-web`。没有 `aud`、或
`aud` 列表不含配置值的 token 一律回 `401 AUTH-1001`；多值列表包含配置值则通过。

## 可选键 { #optional-keys }

前三个是映射键。kailash 把 `root-roles` 当可选键，是因为它有缺省值；但 IAM 不签发 `KAILASH_ROOT` 的部署必须配它
（见下节），本仓的 compose 文件把它设成了必填。

| 属性 | env | 含义 |
| --- | --- | --- |
| `kailash.auth.external.root-roles` | `KAILASH_AUTH_EXTERNAL_ROOT_ROLES` | 映射为 ROOT 的权限码，逗号分隔（缺省 `KAILASH_ROOT` 是占位；须配成你的 IAM 确实签发的码，见下节） |
| `kailash.auth.external.agent-roles` | `KAILASH_AUTH_EXTERNAL_AGENT_ROLES` | 映射 AGENT 的权限码，逗号分隔（缺省 `KAILASH_AGENT` 同为占位）；只授给 agent 账号，不得配置普通用户共享权限 |
| `kailash.auth.external.agent-users` | `KAILASH_AUTH_EXTERNAL_AGENT_USERS` | 允许映射 AGENT 的 token 主体（`sub`）精确列表，逗号分隔，缺省空；与 agent 权限码是“或”的关系 |
| `kailash.auth.external.web-authority` | `KAILASH_AUTH_EXTERNAL_WEB_AUTHORITY` | **用户浏览器视角**的 IAM 基址，供 Web OIDC 登录；同时加进 CSP `connect-src` 放行清单。设了就必须是合法 `http(s)` URL |

排查 IAM 连接时，先看是谁访问这个地址。`iam-base-url` 给 Kailash 容器读目录 API，
可以用栈内服务名；`web-authority` 给用户浏览器做 discovery 和取 token，通常需要宿主
发布地址。两者可以指向同一 IAM，但必须分别从容器和浏览器可达。

### 映射码必须是真实权限码 { #mapping-codes-must-be-real-permission-codes }

IAM 签发的 token 通过 `roles` claim 携带角色码或权限码；`GET /api/users` 从 IAM 用户目录
读取这些码。两者使用相同的角色映射规则，但权限变更后可能暂时不一致：目录最多缓存
5 分钟，已签发 token 的 `roles` 不会随目录变化而更新。哪一侧先显示新权限取决于
token 重新签发和目录缓存更新时间，没有固定先后顺序。

kailash 不知道你的 IAM 签发哪些码。`KAILASH_ROOT` 和 `KAILASH_AGENT` 这两个缺省值只是占位：除非 IAM 真的把这两个
字符串写进 token，否则没有人能经 `root-roles` 映射成 ROOT，`agent-roles` 这条通道也不会命中——token 侧和列表里都一样。
本仓 e2e 栈用的 IAM 签发的是 `IAM_USER_MANAGE` 这类码，两个占位值都没有。请把 `root-roles` 配成 kailash 管理员持有的码
（e2e 栈配 `IAM_USER_MANAGE`）。AGENT 二选一：把 agent 账号列进 `agent-users`，或把 `agent-roles` 配成只授给它们的码。

目录侧还要求 IAM 的用户目录接口返回 roles。E2E 测试栈的 `e2e/stack/iam-compose.yml` 钉的 IAM 镜像满足这一点；用更旧的版本时，
列表里除经 `agent-users` 映射的人以外，没有人显示为 ROOT 或 AGENT。

## 切换步骤 { #switching-procedure }

1. 在 kailash 服务的 compose environment 里设 `KAILASH_AUTH_MODE=external`、六个必填键、
   一个真实的 `root-roles` 权限码（Web 界面要提供 IAM 登录就再设 `web-authority`）。
2. 重启栈（`down` / `up`——配置变更需要重建容器）。
3. 验证：Web 界面出现 IAM 登录按钮；拿 IAM 签发的 Bearer token 调 API 成功；`GET /api/users`
   里管理员显示为 `ROOT`；Basic 认证回 `401`、`POST /api/auth/login` 回 `501`。

回滚是同一条路反过来：模式改回 `local` 再重启——本地账号从没被删，只是 external 模式在
跑期间够不到而已。

## 接下来 { #whats-next }

两种模式下同样适用的角色与归属规则在[认证与归属](../concepts/auth-ownership.zh.md)；其余
运维面见 [Compose 栈参考](compose-stack.zh.md)。
