---
tags: [guide]
---

# pytest 夹具

本页讲怎么把 `KailashClient` 包成 pytest 夹具——Python client 不带 pytest 插件，所以
夹具由你自己写：在 acquire / release 外面包几行，按你套件的需要定作用域。client 的
安装与门面本身见 [Python](../clients/python.zh.md)。

## 函数级 slot 夹具 { #a-function-scoped-slot-fixture }

完整可抄的写法：每个测试一个新 slot，teardown 里释放——测试失败也照放
（释放连底层资源一起删）：

```python
import pytest
from kailash_client import AcquireRequest, KailashClient, Slot, SlotSpec
from kailash_client.generated.models import PgSeedSpec, PgSlotSpec

@pytest.fixture(scope="session")
def kailash_client() -> KailashClient:
    return KailashClient("http://<your-host>:18080", auth=("<user>", "<password>"))

@pytest.fixture
def pg_slot(kailash_client: KailashClient) -> Slot:
    slot: Slot = kailash_client.slots.acquire(
        AcquireRequest(
            spec=SlotSpec(
                PgSlotSpec(
                    schema_suffix="it",
                    caller_app="my-suite",
                    caller_run="local",
                    timeout_seconds=900,
                    seed=PgSeedSpec(
                        seed_sql=[
                            "CREATE TABLE t (id INT PRIMARY KEY, name VARCHAR(50))",
                            "INSERT INTO t VALUES (1, 'alpha')",
                        ]
                    ),
                )
            )
        )
    )
    try:
        yield slot
    finally:
        kailash_client.slots.release(slot.slot_id)
```

测试直接要它就行：

```python
def test_lists_seeded_rows(pg_slot: Slot) -> None:
    assert pg_slot.resource_name.startswith("kg_")
    # 用 pg_slot.urls / pg_slot.credentials 连上去，随意断言
```

连接不用多做任何事：按你的驱动选 `urls` 里的键，连同 `pg_slot.credentials` 原样交过去——SQLAlchemy 用 `pg_slot.urls["sqlalchemyPsycopg2"]`，psycopg/psql 用 `pg_slot.urls["libpqAuth"]`——每条 URL 都已注入 `search_path`，不带前缀的 SQL 直接落在 slot 的 schema 里。只有用 `pg_slot.connection` 的字段（host/port/db）自己拼连接时，才需要自己设 `search_path`。

这个写法里已经有三件事是对的：

- seed 随 acquire 的 spec 一起走，夹具一次调用直接落在 `PROVISIONED`——没有
  单独的 provision 步骤；
- `timeout_seconds` 必填（服务端上限 `kailash.slot.max-timeout`，默认 1h）——
  900 秒对单个测试绰绰有余；
- release 在 `yield` 后的 `finally` 里，断言失败也不会漏掉 slot。

## 会话级共享 slot { #a-session-scoped-shared-slot }

每个测试一个 slot 是最干净的默认值，但逐测试 acquire 每次要花几秒。跨整个会话共享
一个 slot 也行，前提是在测试之间把它重置——这正是快照的用途：acquire + 灌种子一次，
把灌好的状态 snapshot 下来，每个测试前 restore。

```python
import pytest
from kailash_client import AcquireRequest, KailashClient, Slot, SlotSpec
from kailash_client.generated.models import PgSeedSpec, PgSlotSpec

@pytest.fixture(scope="session")
def shared_pg(kailash_client: KailashClient) -> dict:
    slot: Slot = kailash_client.slots.acquire(
        AcquireRequest(
            spec=SlotSpec(
                PgSlotSpec(
                    schema_suffix="shared",
                    caller_app="my-suite",
                    caller_run="local",
                    timeout_seconds=3600,  # must outlive the whole run
                    seed=PgSeedSpec(seed_sql=["CREATE TABLE t (id INT PRIMARY KEY)"]),
                )
            )
        )
    )
    snapshot = kailash_client.slots.snapshot(slot.slot_id)
    try:
        yield {"slot": slot, "snapshot_id": snapshot.snapshot_id}
    finally:
        kailash_client.slots.release(slot.slot_id)

@pytest.fixture
def pg(kailash_client: KailashClient, shared_pg: dict) -> Slot:
    kailash_client.snapshots.restore(shared_pg["snapshot_id"])
    return shared_pg["slot"]
```

漏掉就会咬人的几点：

- **TTL 必须盖住整个会话**，不是单个测试——sweeper 会在跑到一半时回收过期 slot，
  后面的测试全红。共享 slot 一般取 3600（服务端默认上限）。
- **并行 worker 不能共享一个 slot。** 用 `pytest -n`（xdist）时，给每个 worker
  各 acquire 一个 slot（随机资源名天然不撞），或者让共享 slot 的套件保持串行。
- **会话中途炸了 teardown 也会跑**——这是夹具的保证。sweeper 只是进程被硬杀时
  的兜底。
- 这里的快照是回滚点，不是存档——如果你想让每次*运行*都整个跳过灌种子，改成从
  预置快照 acquire，见 [Seed 与快照](seeds-and-snapshots.zh.md)。

## 接下来 { #whats-next }

同一套生命周期的 JUnit 5 版本见 [JUnit 集成测试](junit-it.zh.md)；多个 slot 共用
一套登录的写法见 [凭证组](credential-groups.zh.md)。
