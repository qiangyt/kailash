---
tags: [administration]
---

# 外部认证（IAM）

本页讲把 kailash 从内建账号体系（`local`，默认）切到外部 IAM（`external`）：配置键、行为
变化、切换步骤。概念层模型——角色、归属、token 卫生——在[认证与归属](../concepts/auth-ownership.zh.md)。

## 两种模式，一个开关 { #two-modes-one-switch }

`kailash.auth.mode`（env `KAILASH_AUTH_MODE`）选模式：

- **`local`（默认）**——kailash 自管账号；本页内容在那里不引起任何变化。
- **`external`**——kailash 信任外部 IAM 提供方（任何兼容 OIDC / JWKS 的身份提供方）：经该提供方的 JWKS 端点验签的 Bearer
  JWT 是唯一入口。

切模式 = **改配置 + 重启**——没有热切换。值拼错（如 `externl`）会在启动期被拒，不会静默
乱行为。共享参考栈维持 `local`；`external` 面向与 IAM 同部署的独立/交付形态。

## external 模式下什么变了 { #what-changes-in-external-mode }

- **Bearer JWT 是唯一通道。** token 经 IAM 的 JWKS 端点验签（键集缓存 15 分钟），`iss`
  claim 必须与配置的 issuer 严格相等，`aud` claim 必须包含配置的 audience。Basic 认证和 `?token=` query 回落回 `401`；login
  端点回 `501 AUTH-1011`（见下一条）。
- **用户管理搬进 IAM。** 本地用户管理端点回 `501 AUTH-1011`（`MODE_EXTERNAL`）——包括
  `POST /api/auth/login`，因为登录本身就属于本地用户体系；`GET /api/users` 改读 IAM
  的用户目录而不是本地表。
- **Web 界面改成跳转。** 登录表单换成「Sign in with IAM」按钮，走 OIDC 跳转（见
  [Web 界面](../guides/web-ui.zh.md)）。
- **ROOT 是映射来的，不再 seed 出来用。** token 的 `roles` claim 含任一配置的 root 角色码
  即为 ROOT。
- **AGENT 映射。** token 的 roles 含 `kailash.auth.external.agent-roles` 中的专用角色码（缺省
  `KAILASH_AGENT`），或 `sub` 精确命中 `kailash.auth.external.agent-users`，任一处命中即映射
  AGENT；ROOT 优先。不要把 `IAM_TEAM_VIEW` 等共享权限配进 `agent-roles`。
- **`KAILASH_ROOT_PASSWORD` 仍然必填**——本地凭证路径虽关了，root 行照常 seed。

## 必填键：六个，缺一不开 { #required-keys-six-all-or-nothing }

external 模式拒绝半配置启动——六个键缺任一或留空白，启动期直接 fail-fast，不放行无法验签的 token：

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
凭证与它无关：那只用于调目录，不决定期望的 audience。relay 使用专用 IAM 用户和 PKCE client，后者的 `idp.audience` 与
`KAILASH_AUTH_EXTERNAL_AUDIENCE` 同值。仓内栈把该用户的精确 `sub` 写进
`KAILASH_AUTH_EXTERNAL_AGENT_USERS`；`agent-roles` 保持专用缺省值 `KAILASH_AGENT`，不把
`IAM_TEAM_VIEW` 配进去。因此未列出的普通用户即使持 `IAM_TEAM_VIEW` 也仍是 USER。目录机器 token
不能复用成 relay 凭证；当前机器流 token 不带 roles，也不是服务账号身份。

仓内 external 栈从种子 SPA client 的设置注册 `kailash-web`，每次种子都会强制核对并修正
`idp.audience`，包括复用已有 IAM 数据库行的路径。所以 access token 带的是这个 audience，
不是新 client id `kailash-web`。没有 `aud`、或
`aud` 列表不含配置值的 token 一律回 `401 AUTH-1001`；多值列表包含配置值则通过。

## 可选键 { #optional-keys }

| 属性 | env | 含义 |
| --- | --- | --- |
| `kailash.auth.external.root-roles` | `KAILASH_AUTH_EXTERNAL_ROOT_ROLES` | 映射为 ROOT 的角色码，逗号分隔（缺省 `KAILASH_ROOT`）——可配，IAM 侧角色码改名时 kailash 零代码跟随 |
| `kailash.auth.external.agent-roles` | `KAILASH_AUTH_EXTERNAL_AGENT_ROLES` | 映射 AGENT 的专用角色码，逗号分隔（缺省 `KAILASH_AGENT`）；不得配置普通用户共享权限 |
| `kailash.auth.external.agent-users` | `KAILASH_AUTH_EXTERNAL_AGENT_USERS` | 允许映射 AGENT 的 token 主体（`sub`）精确列表，逗号分隔，缺省空；与专用 agent 角色是“或”的关系 |
| `kailash.auth.external.web-authority` | `KAILASH_AUTH_EXTERNAL_WEB_AUTHORITY` | **用户浏览器视角**的 IAM 基址，供 Web OIDC 登录；同时加进 CSP `connect-src` 放行清单。设了就必须是合法 `http(s)` URL |

两个 IAM 地址很容易混：`iam-base-url` 是 **kailash 容器**拨目录 API 的地址（比如栈内
服务名）；`web-authority` 是**浏览器**够到 IAM 做 discovery 和 token fetch 的地址（比如
宿主发布口）。两者可以指向同一个部署——但它们回答的是不同的可达性问题，所以是两个键。

## 切换步骤 { #switching-procedure }

1. 在 kailash 服务的 compose environment 里设 `KAILASH_AUTH_MODE=external` 加六个必填键
   （Web 界面要提供 IAM 登录就再设 `web-authority`）。
2. 重启栈（`down` / `up`——配置变更需要重建容器）。
3. 验证：Web 界面出现 IAM 登录按钮；拿 IAM 签发的 Bearer token 调 API 成功；Basic 认证
   回 `401`、`POST /api/auth/login` 回 `501`。

回滚是同一条路反过来：模式改回 `local` 再重启——本地账号从没被删，只是 external 模式在
跑期间够不到而已。

## 接下来 { #whats-next }

两种模式下同样适用的角色与归属规则在[认证与归属](../concepts/auth-ownership.zh.md)；其余
运维面见 [Compose 栈参考](compose-stack.zh.md)。
