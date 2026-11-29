---
tags: [client]
---

# Rust

Rust client 面向「用代码驱动 kailash 的 Rust 测试设施」：crate 里是生成层（openapi-generator 的 `rust` 生成器：reqwest 背书的自由函数 + serde model）加一个手写的薄门面 `KailashClient`（推荐入口）。TLS 缺省 rustls（不依赖系统 OpenSSL）；`native-tls` feature 可切回平台 TLS 栈。

## 安装 { #installation }

```toml
[dependencies]
kailash-client = "X.Y.Z"
tokio = { version = "1", features = ["macros", "rt-multi-thread"] }
```

client 版本跟随 kailash 发版版本——用与你服务器一致的那个版本。当前版本发布到哪里，见 client README。

## 最小例子 { #minimal-example }

acquire 一个 `redis` slot、打印连接 URL，然后release（这种形态会把底层资源一起清掉）。Rust 没有 `finally`——在你走的每条退出路径上显式 release（这里：`main` 末尾）：

```rust
use kailash_client::apis::slot_controller_api;
use kailash_client::models::{AcquireRequest, RedisSlotSpec, SlotSpec};

#[tokio::main]
async fn main() -> Result<(), Box<dyn std::error::Error>> {
    let client = kailash_client::KailashClient::new(
        "http://<your-host>:18080",
        Some(("<user>", "<password>")),
    );

    let mut request = AcquireRequest::new(SlotSpec::Redis(Box::new(RedisSlotSpec::new(
        "my-app".to_string(),
        "run-1".to_string(),
        600,
    ))));
    request.idempotency_key = Some("run-1:redis-main".to_string());
    let slot = slot_controller_api::acquire(&client.configuration, request).await?;
    println!("{:?} {:?}", slot.slot_id, slot.urls);

    let slot_id = slot.slot_id.clone().unwrap_or_default();
    slot_controller_api::release(&client.configuration, &slot_id).await?;
    Ok(())
}
```

`SlotSpec` 是 tagged enum（`SlotSpec::Demo`、`SlotSpec::Postgresql`、`SlotSpec::Redis` 等）——每个 category 有自己的 spec 结构体。各 category 的字段形态见 [Categories 章](../categories/redis.zh.md)。

`AcquireRequest` 还带可选的 `idempotency_key`（本语言蛇形命名——其余语言的 client 都拼作 `idempotencyKey`）：你的键绑定的 slot 还活着时，同键 + 原样 spec 重发返回既有 slot，不会建第二个。一次获取一个键；语义与用法见[幂等 acquire](../concepts/slots-lifecycle.zh.md#idempotent-acquire)。

## `KailashClient` 门面 { #the-kailashclient-facade }

门面持有一个生成层 `Configuration`（`client.configuration`）——每个生成 api 函数的第一个参数都是它（`slot_controller_api::acquire(&client.configuration, request)`、`snapshot_controller_api::restore(&client.configuration, ...)`）——并管好底层 reqwest client 的 `Authorization` 头。

## 认证 { #authentication }

所有 `/api/*` 端点都要认证（Basic 或 Bearer）：

- `KailashClient::new(base_url, Some((username, password)))` 每请求带 HTTP Basic。
- `client.login(username, password).await?` 用凭证换 Bearer token（服务端 TTL 12h）并用于后续请求；`client.logout().await?` 吊销并回落 Basic（构造时没给 Basic 凭证则清掉认证头）。

完整模型——ROOT/USER/AGENT 三级角色、slot ownership、external 认证模式——见[认证与归属](../concepts/auth-ownership.zh.md)。

## 错误与超时 { #errors-and-timeouts }

服务端错误归一成 `status` / `message` / `message_key` 三个字段；网络层失败（reqwest/serde/io）返回 `None`，归调用方处理：

```rust
use kailash_client::KailashApiError;

match slot_controller_api::acquire(&client.configuration, request).await {
    Err(err) => {
        if let Some(api_err) = KailashApiError::of(&err) {
            eprintln!("{} {} {:?}", api_err.status, api_err.message, api_err.message_key);
        } else {
            return Err(err.into());
        }
    }
    Ok(slot) => println!("{:?}", slot.slot_id),
}
```

client 不托管超时与重试——自建一个带超时的 reqwest client，赋给 `configuration.client`。
