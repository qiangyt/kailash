---
tags: [administration]
---

# 实例与开关

本页是实例池的运维侧：栈启动时内置实例怎么注册进来，栈外的资源怎么手动注册，以及按
category 的热开关行为。池子的概念——健康探测、放置、多版本路由——在[实例池与放置](../concepts/instances-placement.zh.md)。

## 栈启动注册：init 容器 { #stack-startup-registration-the-init-container }

`kailash-init` 是一次性容器：`up` 期间跑完即退出。按顺序做三件事：

1. **建消费方用户**——只在设了 `KAILASH_CLIENT_PASSWORD` 的时候（`KAILASH_CLIENT_USER`
   用来覆盖默认用户名）。参考栈两个键都设，所以 slot 流量走消费方账号，`root` 留给管理面。
2. **注册 `INSTANCES` env 列出的全部实例**。每个实例的设置以带前缀的 env 键传入——前缀
   是实例名大写、`-` 换成 `_`——例如 `PG_1_CATEGORY`、`PG_1_ENDPOINT`，外加管理凭证对
   （`PG_1_ADMIN_USERNAME` / `PG_1_ADMIN_PASSWORD`），映射注册 API 的
   `adminCredentials`。额外的 driver 属性以 `..._ATTR_<key>` 键值对搭载。endpoint 的 host
   用消费方拨号的地址（`INFRA_HOST_ADDR`）：引擎的健康探测和消费方都要能到达这个地址，
   取值时要按此选。
3. **就绪校验**——每个 category 都在、预期的实例都注册（注册动作本身已做连通探测），然后容器以退出码 0 退出。

运维语义：

- **退出码 0 = 全栈就绪。** 非零说明某个具体实例失败——用 `docker logs kailash-init`
  排查。
- **配置没变时重复 `up` 不重跑 init**——已退出的一次性容器不会被重建。要重新注册（实例
  换了地址、轮换了凭证），走一轮 `down` / `up`；注册是 upsert，覆盖旧行并重新探测。
- 注册/就绪逻辑装在 init 镜像里——要和 app 镜像一起升（见 [Compose 栈参考](compose-stack.zh.md)）。

## 外部实例：栈外的资源 { #external-instances-resources-outside-the-stack }

凡是不是 compose 服务的资源——另一台机器上的数据库、托管的 Elasticsearch——经同一个注册
API 入池（`PUT` / `DELETE /api/categories/{category}/instances/{name}`，ROOT 专属）：

```bash
curl -sS -u root:<password> -X PUT \
  http://<your-host>:18080/api/categories/postgresql/instances/pg-remote-1 \
  -H 'Content-Type: application/json' \
  -d '{
    "category": "postgresql",
    "name": "pg-remote-1",
    "version": "18",
    "endpoint": "jdbc:postgresql://<your-host>:15432/kailash",
    "adminCredentials": {"username": "kailash", "password": "<password>"},
    "capacity": 50,
    "attributes": {}
  }'

curl -sS -u root:<password> -X DELETE \
  http://<your-host>:18080/api/categories/postgresql/instances/pg-remote-1
```

要知道的事实：

- **服务端校验链才是真相**：引擎会拿着给的凭证真实探测 endpoint，连不通的实例
  直接拒（`400 SLOT-1012`），不会把坏实例停在池里。
- 实例上还挂着活跃 slot 时拒绝注销（`409 SLOT-1013`）。
- 每个实例申报的 `capacity` 受插件内建上限（`maxCapacity`：pg / es / mysql / rabbitmq /
  chrome 缺省 **50**，hatchet **20**，minio **100**；可经
  `KAILASH_PLUGIN_<PREFIX>_MAX_CAPACITY` 按插件配置——`<PREFIX>` 是插件的属性前缀，不总等于
  category 名：PostgreSQL 是 `PG`（`KAILASH_PLUGIN_PG_MAX_CAPACITY`），Elasticsearch 恰好
  同名（`ELASTICSEARCH`））约束。申报超出会在注册时被
  `400 KAILASH-4001` 拒掉。

## category 启用开关：热切换 { #category-enablement-the-hot-switch }

每个 category 有一个 enabled 标志。env 键（`KAILASH_PLUGIN_<NAME>_ENABLED`）只是**基线**
——运行期开关持久化在 meta 数据库里、重启保留；只有没有覆盖行时 env 值才生效：

```bash
curl -sS -u root:<password> -X POST \
  http://<your-host>:18080/api/categories/mysql/disable
curl -sS -u root:<password> -X POST \
  http://<your-host>:18080/api/categories/mysql/enable
```

开关刻意很窄——enabled 只门控 **acquire**：

- 从已禁用的 category acquire → `400 SLOT-1008`（`CATEGORY_DISABLED`）；
- 其余一切照常：driver 照装、spec 照注册、实例照注册照探测、`GET /api/categories` 里
  照样可见。禁用是「不再发新 slot」，不是「卸载」。

两条护栏：

- 禁用还挂着活跃 slot 的 category → `409 SLOT-1002`——先 release 掉（或等 TTL 到期
  回收）再来；
- 对不存在的 category 名做 enable/disable → `404 SLOT-1009`。

Web 界面的 Categories 页有同一个开关——见 [Web 界面](../guides/web-ui.zh.md)。

## 接下来 { #whats-next }

kailash 把这些注册与覆盖存到哪里、怎么备份：
[Meta 与快照存储](meta-and-snapshot-stores.zh.md)。
