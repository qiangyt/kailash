---
tags: [guide]
---

# Web 界面

本页带你过一遍 kailash 服务器内嵌的管理界面——不需要单独部署：SPA 直接由服务端在
根路径伺服（`http://<your-host>:48080/`，hash 路由）。它就是你在代码里调的那套 REST
API，前面加了个登录页。

## 登录 { #signing-in }

![登录页](../assets/images/ui-login.png)

默认的 **local** 认证模式下，用你的 kailash 账号用户名密码登录。**external** 认证模式下
表单换成「Sign in with IAM」按钮，经配置的身份提供方跳转登录（OIDC）。每个页面右上角
菜单里有语言切换、深色模式开关，以及你的个人资料（改自己的昵称/密码）和退出登录。

能打开哪些页取决于角色：**Slots** 和 **Snapshots** 人人可用，**实例页（Instances）**
同样对所有人可见（后端会把 USER 的视角过滤到自己的租户）；**Categories**、
**Users**、**Audit** 是 ROOT 专属——USER 直接输 URL 也会被弹回 Slots（API 层本来也会
回 `403`）。完整的认证模型见[认证与归属](../concepts/auth-ownership.zh.md)。

## Slots：落地页 { #slots-the-landing-page }

![slot 列表](../assets/images/ui-slots.png)

登录后落在 slots 页。它列出你的 slot（ROOT 看全部），带搜索（id / 资源名 /
连接 URL）、过滤（category / 状态 / owner / caller app / caller run）、每行实时 TTL
倒计时和分页。每行操作从左到右：

- **probe**——抽屉里看 slot 的健康、日志和统计；
- **provision**——给 `ALLOCATED` 状态的 slot 灌 seed（只在该状态下出现）；
- **snapshot**——把 slot 拍成快照（`FAILED` 状态不提供）；
- **credentials**——凭证弹窗：连接 URL（无密键——带密的 `Auth` 后缀键默认永不展示）、
  username、password，逐项可复制，密码默认打码、点开才显示；
- **history**——该 slot 的事件轨迹；
- **connectivity test**——跑该 slot 的健康检查并报告结果（连接成功，或失败详情）；
- **release**——带确认气泡；底层资源一并删除。

## 在浏览器里 acquire slot { #acquiring-a-slot-from-the-browser }

![acquire 弹窗](../assets/images/ui-acquire.png)

**+ Acquire Slot** 打开一个与 acquire API 对应的表单：`callerApp` 和 `callerRun`
（必填的审计归属）、category（只列出已启用的，且不含 `demo`）、category 专属字段（如 PostgreSQL 的
`schemaSuffix`、Elasticsearch 的 `indexSuffix`/`indexConfig`/`templates`）、`timeoutSeconds`
（1–3600 秒），以及高级字段——`precreateResource`、`version`、
`requestedCredentials` 和内联 JSON `seed`。校验（必填、JSON 合法性）在发送前就地
完成。

## 其他页面 { #the-other-pages }

- **实例页（Instances）**——实例池的只读视图：按 category 选单类，看每台已注册实例的
  实时健康、活跃 slot/容量计数与资源水位，行展开看探测明细。
- **Snapshots**——你的快照列表，带来源 slot 和时长；可以把快照 restore 回它的
  slot。删除不在 UI 里——用 `DELETE /api/snapshots/{id}`。默认基线快照会随源 slot
  释放自动删除；模板快照（`autoDeleteOnRelease: false`）不级联删除，需要显式清理（见
  [Seed 与快照](seeds-and-snapshots.zh.md)）。
- **Categories**（ROOT）——全部已注册 category，含启用状态、支持的版本和 sdk 版本；
  开关即热切换（有活跃 slot 的 category 禁用会被 `409` 拒掉）。
- **Users**（ROOT）——建用户（密码最少 8 位）、改任何人密码、删用户（名下有活跃
  slot 时 `409` 拒掉）、跳到某用户的 slot 列表。
- **Audit**（ROOT）——审计轨迹，事件列表 + 统计两个页签。

## 接下来 { #whats-next }

每个界面背后的端点在 [客户端](../clients/index.zh.md) 章按语言逐一记载——界面能做
的，你的代码都能做。
