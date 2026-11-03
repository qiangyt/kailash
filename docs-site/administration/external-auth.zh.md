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
  claim 必须与配置的 issuer 严格相等。Basic 认证和 `?token=` query 回落回 `401`；login
  端点回 `501 AUTH-1011`（见下一条）。
- **用户管理搬进 IAM。** 本地用户管理端点回 `501 AUTH-1011`（`MODE_EXTERNAL`）——包括
  `POST /api/auth/login`，因为登录本身就属于本地用户体系；`GET /api/users` 改读 IAM
  的用户目录而不是本地表。
- **Web 界面改成跳转。** 登录表单换成「Sign in with IAM」按钮，走 OIDC 跳转（见
  [Web 界面](../guides/web-ui.zh.md)）。
- **ROOT 是映射来的，不再 seed 出来用。** token 的 `roles` claim 含任一配置的 root 角色码
  即为 ROOT。
- **AGENT 映射。** token 的 `roles` claim 含任一 `kailash.auth.external.agent-roles`
  列表项（缺省 `KAILASH_AGENT`）即映射为 AGENT 服务账号——数据面进程（独立 relay 或
  BYOC agent）用 IAM 签发的 AGENT 服务 token 认证，不再走本地账号。
- **`KAILASH_ROOT_PASSWORD` 仍然必填**——本地凭证路径虽关了，root 行照常 seed。

## 必填键：五个，缺一不开 { #required-keys-five-all-or-nothing }

external 模式拒绝半配置启动——五个键缺任一，启动期直接 fail-fast，不放行无法验签的 token：

| 属性 | env | 含义 |
| --- | --- | --- |
| `kailash.auth.external.issuer` | `KAILASH_AUTH_EXTERNAL_ISSUER` | 期望的 token issuer——与 `iss` claim 严格字符串比对 |
| `kailash.auth.external.jwks-url` | `KAILASH_AUTH_EXTERNAL_JWKS_URL` | 验签公钥的 JWKS 拉取端点 |
| `kailash.auth.external.iam-base-url` | `KAILASH_AUTH_EXTERNAL_IAM_BASE_URL` | 拉用户目录的 IAM API 基址——**kailash（容器）视角** |
| `kailash.auth.external.iam-token` | `KAILASH_AUTH_EXTERNAL_IAM_TOKEN` | 服务凭证：kailash 调目录用的 Bearer token |
| `kailash.auth.external.iam-tenant-code` | `KAILASH_AUTH_EXTERNAL_IAM_TENANT_CODE` | 读哪个 IAM 租户的用户目录 |

`local` 模式下这些键既不校验也不消费——纯忽略。

## 可选键 { #optional-keys }

| 属性 | env | 含义 |
| --- | --- | --- |
| `kailash.auth.external.root-roles` | `KAILASH_AUTH_EXTERNAL_ROOT_ROLES` | 映射为 ROOT 的角色码，逗号分隔（缺省 `KAILASH_ROOT`）——可配，IAM 侧角色码改名时 kailash 零代码跟随 |
| `kailash.auth.external.web-authority` | `KAILASH_AUTH_EXTERNAL_WEB_AUTHORITY` | **用户浏览器视角**的 IAM 基址，供 Web OIDC 登录；同时加进 CSP `connect-src` 放行清单。设了就必须是合法 `http(s)` URL |

两个 IAM 地址很容易混：`iam-base-url` 是 **kailash 容器**拨目录 API 的地址（比如栈内
服务名）；`web-authority` 是**浏览器**够到 IAM 做 discovery 和 token fetch 的地址（比如
宿主发布口）。两者可以指向同一个部署——但它们回答的是不同的可达性问题，所以是两个键。

## 切换步骤 { #switching-procedure }

1. 在 kailash 服务的 compose environment 里设 `KAILASH_AUTH_MODE=external` 加五个必填键
   （Web 界面要提供 IAM 登录就再设 `web-authority`）。
2. 重启栈（`down` / `up`——配置变更需要重建容器）。
3. 验证：Web 界面出现 IAM 登录按钮；拿 IAM 签发的 Bearer token 调 API 成功；Basic 认证
   回 `401`、`POST /api/auth/login` 回 `501`。

回滚是同一条路反过来：模式改回 `local` 再重启——本地账号从没被删，只是 external 模式在
跑期间够不到而已。

## 接下来 { #whats-next }

两种模式下同样适用的角色与归属规则在[认证与归属](../concepts/auth-ownership.zh.md)；其余
运维面见 [Compose 栈参考](compose-stack.zh.md)。
