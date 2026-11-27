---
tags: [guide]
---

# pytest Fixtures

This page shows how to wrap `KailashClient` in pytest fixtures — the Python
client ships no pytest plugin, so the fixture is yours: a few lines around
acquire / release, scoped the way your suite needs. Client installation and
the facade itself are covered in [Python](../clients/python.md).

## A function-scoped slot fixture

The complete, copyable pattern: one fresh slot per test, released in teardown
even when the test fails (releasing also drops the underlying resource):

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

A test just asks for it:

```python
def test_lists_seeded_rows(pg_slot: Slot) -> None:
    assert pg_slot.resource_name.startswith("kg_")
    # connect with pg_slot.urls / pg_slot.credentials and assert away
```

Connecting needs nothing extra: pick the `urls` key matching your driver and
hand it over with `pg_slot.credentials` as returned —
`pg_slot.urls["sqlalchemyPsycopg2"]` for SQLAlchemy, `pg_slot.urls["libpqAuth"]`
for psycopg/psql — and every URL has `search_path` injected, so unqualified
SQL lands in the slot's schema. Only if you build the connection from
`pg_slot.connection` fields (host/port/db) do you set `search_path` yourself.

Three things are already right in this pattern:

- the seed rides along in the acquire spec, so the fixture lands at
  `PROVISIONED` in one call — no separate provision step;
- `timeout_seconds` is required (server cap `kailash.slot.max-timeout`,
  default 1h) — 900 covers any single test with headroom;
- release lives in the `finally` after `yield`, so a failed assertion never
  leaks a slot.

## A session-scoped shared slot

One slot per test is the clean default, but acquiring per test costs seconds.
Sharing one slot across the session works if you reset it between tests —
that is what snapshots are for: acquire + seed once, snapshot the seeded
state, restore before every test.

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

The points that bite if you skip them:

- **The TTL must cover the whole session**, not one test — the sweeper will
  reclaim an expired slot mid-run and every later test fails. 3600 (the
  default server cap) is the usual choice for a shared slot.
- **Parallel workers cannot share one slot.** Under `pytest -n` (xdist), give
  each worker its own slot (random resource names never collide), or keep
  shared-slot suites serial.
- **The teardown runs even when the session aborts** — that is the fixture
  guarantee. The sweeper is only the backstop for a hard-killed process.
- The snapshot here is a rollback target, not an archive — if you want every
  *run* to skip seeding entirely, acquire from a pre-made snapshot instead;
  see [Seeds & Snapshots](seeds-and-snapshots.md).

## What's next

The JUnit 5 counterpart of this lifecycle is in
[JUnit Integration Tests](junit-it.md); sharing one login across several
slots is in [Credential Groups](credential-groups.md).
