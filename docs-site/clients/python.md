---
tags: [client]
---

# Python

The Python client is for pytest suites and scripts that drive kailash from
code: it ships a fully generated layer (`kailash_client.generated` — pydantic
v2 models plus one typed api class per endpoint group) and a thin hand-written
facade, `KailashClient`, which is the recommended entry point. Requires
Python 3.10+.

## Installation

```bash
pip install kailash-client
```

The client version tracks the kailash release version — use the release that
matches your server. See the client README for where the current release is
published.

## Minimal example

Acquire a `redis` slot, print its connection URL, release in `finally` (the form that also deprovisions the underlying resource). The example passes the full reference stack's local address explicitly (`48080`; the standard stack serves `12080`, the embedded stack `14080`):

```python
from kailash_client import AcquireRequest, KailashClient, RedisSlotSpec, Slot, SlotSpec

client = KailashClient("http://localhost:48080", auth=("<user>", "<password>"))

slot: Slot = client.slots.acquire(
    AcquireRequest(
        spec=SlotSpec(
            RedisSlotSpec(caller_app="my-app", caller_run="run-1", timeout_seconds=600)
        ),
        idempotency_key="run-1:redis-main",
    )
)
try:
    print(slot.slot_id, slot.urls["redis"])
finally:
    client.slots.release(slot.slot_id)
```

`SlotSpec(...)` wraps one concrete spec (a polymorphic oneOf); every category
has its own pydantic model — `PgSlotSpec`, `EsSlotSpec`, `RedisSlotSpec`,
`RedisPinnedSlotSpec`, `RedisNsSlotSpec`, … — importable from the package top
or from `kailash_client.generated.models` (models for newer categories land
with the client release that matches the server). The
per-category field shapes are documented under
[Categories](../categories/redis.md).

`AcquireRequest` also takes the optional `idempotency_key` (snake_case here —
every other client spells it `idempotencyKey`): while the slot bound to your
key is alive, resending the same key with an unchanged spec returns the
existing slot instead of creating a second one. One key per logical
acquisition; semantics and recipes:
[Idempotent acquire](../concepts/slots-lifecycle.md#idempotent-acquire).

## The `KailashClient` facade

The facade assembles the generated `Configuration` / `ApiClient` and exposes
every generated api as an attribute: `client.slots`, `client.snapshots`,
`client.categories`, `client.instances`, `client.users`, `client.auth`,
`client.slot_list`, `client.probes`, `client.audit`, `client.cdp`.
Pass no `base_url` and it defaults to `http://localhost:18080`.

## Authentication

All `/api/*` endpoints require authentication (Basic or Bearer):

- `KailashClient(base_url, auth=(username, password))` sends HTTP Basic on
  every request.
- `client.login(username, password)` exchanges the credentials for a Bearer
  token (12h TTL on the server) and uses it for subsequent requests;
  `client.logout()` revokes it and falls back to Basic (or clears the header
  if no Basic credentials were given).

The full model — ROOT/USER/AGENT roles, slot ownership, the external auth mode — is
in [Auth & Ownership](../concepts/auth-ownership.md).

## Errors and timeouts

Server errors normalize to the `status` / `message` / `message_key` triple:

```python
from kailash_client import KailashApiError
from kailash_client.generated.exceptions import ApiException

try:
    client.slots.acquire(request)
except ApiException as e:
    err = KailashApiError.from_api_exception(e)
    print(err.status, err.message, err.message_key)
```

The client imposes no timeouts or retries of its own — pass
`_request_timeout=...` per call, or configure the urllib3 pool on the
generated `Configuration`.
