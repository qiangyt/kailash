---
tags: [client]
---

# Python

Python client 面向「用代码驱动 kailash 的 pytest 套件和脚本」：包里有一层全量生成层（`kailash_client.generated`——pydantic v2 model + 每个端点组一个类型化 api 类）和一个手写的薄门面 `KailashClient`（推荐入口）。要求 Python 3.10+。

## 安装 { #installation }

```bash
pip install kailash-client
```

client 版本跟随 kailash 发版版本——用与你服务器一致的那个版本。当前版本发布到哪里，见 client README。

## 最小例子 { #minimal-example }

acquire 一个 `redis` slot、打印 endpoint、在 `finally` 里以 `force_drop=True` release（这种形态会把底层资源一起清掉）：

```python
from kailash_client import AcquireRequest, KailashClient, RedisSlotSpec, Slot, SlotSpec

client = KailashClient("http://<your-host>:18080", auth=("<user>", "<password>"))

slot: Slot = client.slots.acquire(
    AcquireRequest(
        spec=SlotSpec(
            RedisSlotSpec(caller_app="my-app", caller_run="run-1", timeout_seconds=600)
        )
    )
)
try:
    print(slot.slot_id, slot.endpoint)
finally:
    client.slots.release(slot.slot_id, force_drop=True)
```

`SlotSpec(...)` 包一个具体 spec（多态 oneOf）；每个 category 有自己的 pydantic model——`PgSlotSpec`、`EsSlotSpec`、`RedisSlotSpec`、`RedisPinnedSlotSpec`、`RedisNsSlotSpec` 等——从包顶层或 `kailash_client.generated.models` 导入均可（较新 category 的 model 随与服务器版本配套的那次 client 发版落地）。各 category 的字段形态见 [Categories 章](../categories/redis.zh.md)。

## `KailashClient` 门面 { #the-kailashclient-facade }

门面组装生成层的 `Configuration` / `ApiClient`，并把每个生成 api 挂成属性：`client.slots`、`client.snapshots`、`client.categories`、`client.instances`、`client.users`、`client.auth`、`client.slot_list`、`client.probes`、`client.audit`、`client.cdp`、`client.hatchet_admin`。不传 `base_url` 时缺省 `http://localhost:18080`。

## 认证 { #authentication }

所有 `/api/*` 端点都要认证（Basic 或 Bearer）：

- `KailashClient(base_url, auth=(username, password))` 每请求带 HTTP Basic。
- `client.login(username, password)` 用凭证换 Bearer token（服务端 TTL 12h）并用于后续请求；`client.logout()` 吊销并回落 Basic（构造时没给 Basic 凭证则清掉认证头）。

完整模型——ROOT/USER/AGENT 三级角色、slot ownership、external 认证模式——见[认证与归属](../concepts/auth-ownership.zh.md)。

## 错误与超时 { #errors-and-timeouts }

服务端错误归一成 `status` / `message` / `message_key` 三个字段：

```python
from kailash_client import KailashApiError
from kailash_client.generated.exceptions import ApiException

try:
    client.slots.acquire(request)
except ApiException as e:
    err = KailashApiError.from_api_exception(e)
    print(err.status, err.message, err.message_key)
```

client 不托管超时与重试——逐调用传 `_request_timeout=...`，或在生成层 `Configuration` 上配 urllib3 连接池。
