# 快照

本页讲快照——把 slot 的数据抓成一份长期存在的模板、一次调用从模板盖出新 slot、以及围绕这两件事的归属与配额规则。适合想让每次测试运行都从同一份预灌数据集起跑的用户。动手走查见[第一个 slot](../getting-started/first-slot.zh.md)的第 4–6 步。

## 快照即模板

`POST /api/slots/{slotId}/snapshot` 把 slot 的数据——对 PostgreSQL 来说，就是该 slot schema 的建表定义和行数据——抓成一份 payload 文件，存在**slot 绑定实例的归属 agent** 那里（每个快照一个文件，目录是该 agent 的 `agent.snapshot.dir`；引擎只留元数据行）。快照归属跟实例走：每个快照都记下归属 `agentId`，payload 永远不出该 agent 所在主机。

请求体里的一个旗标决定你拿到哪种快照：**`autoDeleteOnRelease`（缺省 `true`）**。缺省下快照是**随 release 消亡的基线**——slot 被释放时它自动删除，显式 `DELETE /api/slots/{slotId}` 和 slot TTL sweeper 回收到期 slot 都生效。这正是逐测重置基线（最常见用法）想要的行为：测试进程就算被半路杀掉也不留泄漏（泄漏上限就是 slot 自己的 TTL，有帽、缺省 1 小时）。传 **`"autoDeleteOnRelease": false`** 快照才是**模板**：payload 挺过重启，更关键的是挺过**源 slot 的 release**——独立对象，不是它来源 slot 的附属品。

拿它当模板用，就是在普通 acquire 上加一个 `snapshotId`：

```json
{"spec": {"category": "postgresql", "schemaSuffix": "replay",
          "callerApp": "my-suite", "callerRun": "run-002", "timeoutSeconds": 900},
 "snapshotId": "snap-k7Fj3KcYx0mQ9pL2wN8aB"}
```

响应是一个全新的 slot——新 `slotId`、新随机资源名、新 slot 专属凭证——状态直接是 `PROVISIONED`，快照内容已经在里面。一次调用顶替了 acquire → provision 两步。（driver 侧走的是标准组合实现——先建壳再往里 restore；restore 失败会把壳拆掉，不留半成品。）

护栏全部在创建任何东西之前检查：快照必须存在且属于你（或你是 ROOT）——其余一律同样的 `404 SLOT-1018`——必须已完工——还在创建中的快照是 `409 SLOT_TRANSITIONAL`，稍后重试——且它的 category 必须与 spec 的 category 一致（`400`）。另有一条按 category 的规则：不支持模板分发的 category（chrome、hatchet）会以 `501 SLOT-1020` 拒绝请求。

## 快照 + seed：固定顺序

同一次 acquire 里可以既给 `snapshotId` 又给内联 `seed`。顺序是固定的：**先快照打底，后 seed 增量**——快照铺好基底，你的 seed 在上面追加。结果仍然是一个一步到位的 `PROVISIONED` slot。

## 生命周期：缺省随 release 消亡，模板显式 opt-in

两种快照的生命周期相反：

- **基线（`autoDeleteOnRelease: true`，缺省）**——随源 slot 一起删除，覆盖全部 slot 消亡路径：显式 `release` 和 sweeper 对到期 slot 的 TTL 回收。构造上零泄漏：测试进程被杀死也一样，残留不超过 slot 自己的 TTL（有帽、缺省 1 小时）。想让数据在 slot 释放后留下来，就打成模板。
- **模板（`autoDeleteOnRelease: false`）**——刻意与 slot 的日常清理解耦：`release` **不会**级联删，快照自身**没有 TTL**，唯一的回收途径是 owner（或 ROOT）显式调 `DELETE /api/snapshots/{snapshotId}`。

既然模板永远不会被自动删除，它的创建就由 **per-owner 配额**兜底代替过期：`kailash.snapshot.max-per-owner`（个数，缺省 **20**）、`kailash.snapshot.max-bytes-per-owner`（字节数，缺省不限）、全局兜底 `kailash.snapshot.max-total-bytes`（缺省 **20 GB**）。三个键一个都不配**不等于**不限：个数和全局字节的缺省值照样生效——认证用户反复打快照不能把盘打满。要放开就显式配更大的值。撞上限时创建被拒（`400 SLOT-1019`），错误消息会指引你去 `DELETE`——配额只拒绝新快照，绝不淘汰已有快照。

## 可见性：严格私有

每个快照记录 owner（创建时刻 slot 的 owner）。只有 owner——或 ROOT——能看见它、restore 它、用它 acquire、删它；owner 行已不在的快照只有 ROOT 能碰。存在性本身也是私有的：id 不存在和是别人的，拿到的都是一模一样的 `404 SLOT-1018`——「存在但不是你的」和「不存在」无从区分（防枚举）。

## payload 携带完整结构

快照要能恢复到一个全新的空资源上，所以必须带结构而不只是数据。各家 driver 都用数据库自己的原生 dump 工具采集——你拍下的结构，就是新 slot 拿到的结构：约束、索引、视图、类型、默认值，一个不少：

- **PostgreSQL** 对 slot 的 schema 跑 `pg_dump --schema-only`：identity 列、主键/外键/唯一/检查约束、索引、视图、自定义类型（enum/domain/composite）、生成列、注释全部 round-trip；数据面走 COPY 流。模板分发时把快照源 schema 名改写成新 slot 的 schema 名，引用绝不会指回模板。
- **MySQL** 跑 `mysqldump --single-transaction`（结构 + 存储过程 + 触发器 + 事件，在线一致性读），并把快照源库名在所有出现处全量改写——包括外键 REFERENCES 子句内层和视图/例程定义体里的库名。
- **MinIO** 抓对象内容、contentType、用户元数据（`x-amz-meta-*`）和对象标签（仅当前版本；桶配置归 acquire/spec 面）。
- **RabbitMQ** 抓拓扑（exchange/queue/binding 及其 arguments），不含消息体。
- **Redis** 抓全部 key（序列化后的 value + 剩余 TTL）。
- **Elasticsearch** 抓文档加索引结构（alias 归消费方管，不从快照重建）。

模板分发（acquire 带 snapshotId）除 Chrome 与 Hatchet（返回 `501 SLOT-1020`）外各家均支持。旧版本打的快照（payload 无结构 DDL）仍能恢复到表已存在的 slot，但不能当模板用。

PostgreSQL 快照支持含**双向外键环**的 schema——A 表引用 B、B 表又反过来引用 A。这是合法且常见的形态（Django、Rails 这类 ORM 框架生成的 schema 里很典型），不是数据问题。导出时，环上的表合成一批一起抓（批内先后无所谓），批与批之间仍按「父表先、子表后」的外键依赖顺序排；恢复时，环批里的外键若全部可延迟检查（DEFERRABLE），就整批灌完再统一查约束；含不可延迟外键的环批则先删掉环内约束、灌完数据后按快照里存的原定义重建。无环 schema 的行为一概照旧。

## restore 与 acquire-with-snapshot：我该用哪个？

`POST /api/snapshots/{id}/restore` 永远是把**快照自己的源 slot** 回滚到快照时的数据——
它是 slot 级检查点（撤销这个 slot 自快照以来的变更）。它**不能**指定别的 slot 作为目标，
这是刻意设计：跨 slot 生成是 **acquire-with-snapshot** 的职责（acquire 时带 `snapshotId`），
那条路径会从模板创建全新 slot，并走完整的 acquire 防线（容量、放置、归属校验）。

payload 在归属 agent 的磁盘上，因此归属也左右放置：带 `snapshotId` 的 acquire 只考虑快照归属
agent 名下的实例（恢复时由该 agent 在本地读文件）；该 agent 没有健康且兼容的实例时 acquire 以
`409 SLOT-1021` 失败，而不是把快照改放到别的 agent。restore 同样要求 slot 与快照归属同一
agent（否则 `400`）。引擎会把权威的快照 ref 清单推给各 agent 对账——不在清单里的文件视为孤儿，
由 agent 清理。

一个常见误解：调 restore 时以为它能把数据灌进一个**新** slot。如果你的 slot 不是快照的
源 slot，restore 帮不了你——请改用 acquire 并带上 `snapshotId`。（在自己 API 里需要区分
这两种语义的 driver 实现者注意：`SlotDriver.restore` 的目标 = engine 传入的 slot——
restore 端点传源 slot，acquire-with-snapshot 传新建的 slot。）

### restore 是数据级回滚，不是干净重置

restore 重灌的是**数据**，不是结构。对快照时已存在的每张表，引擎清空数据（TRUNCATE，
结构保留）后按快照重灌行数据，再把序列复位——全程不执行建表/删表 DDL（CREATE/DROP
TABLE）。（唯一例外：外键环批里含不可延迟约束时，会把这些约束临时 DROP 再 ADD。）
两个直接推论：

- **快照之后新建的对象保留。** 拍快照之后你在 schema 里新加的表、视图等不在快照
  payload 里，restore 既不删它也不碰它。
- **结构漂移会响亮报错。** 如果你拍完快照后 ALTER 过快照内的表（加列、删列、改列
  类型），重灌的列清单与表对不上，restore 会失败（`500 SLOT-1007`）而不是瞎猜。要
  真正干净的起点？release 后重新 acquire（可选带快照模板）。

## restore 的超时预算

restore 被派发为**发给 agent 的两条按序指令，按凭证通道分步**：先 admin 步（壳参数 +
实例 admin 凭证），后 slot 步（slot 自己的凭证）。每条指令各有一个等待预算——per-op
缺省 **1800 秒**（`kailash.agent.operation-timeouts.restore` 可覆盖）——两条指令的
标称等待预算合计 3600 秒（这不是严格的墙钟上界：每步等待在预算外另有 1 秒取结果余量
与指令落库开销）。在这条指令预算之下，driver 内部还有更细的两层 IO 上限（先触顶者生效）：单次
HTTP 请求的超时（以 Elasticsearch 为例——轻请求 10 秒、bulk/翻页等重请求 120 秒，
由 driver 代码固定）与 driver 等待整步完成的超时（300 秒）。两者都远小于指令预算，
所以大批量恢复不会等满 1800 秒才失败——请求级或步级先触顶，走正常失败路径。实际上
每个 driver 都把真正的重灌集中在其中一步、另一步只做清场或空操作——
PostgreSQL/MySQL/Redis 重灌在 admin 步；Elasticsearch/MinIO 的重灌与 RabbitMQ 的拓扑回放
在 slot 步——所以实际总耗时接近单步预算。acquire-with-snapshot 是单条指令（agent 在
指令内部连调两段恢复），因此只有一个 1800 秒预算，按时限档位按 restore 计。
>>>>>>> 58ff74f20faba084c964f768bc24c3e5793a1fa3

## 接下来

这些端点谁能调、身份怎么确立，见[认证与归属](auth-ownership.zh.md)；快照操作会经过的 slot 状态见 [slot 与生命周期](slots-lifecycle.zh.md)。
