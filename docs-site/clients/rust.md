---
tags: [client]
---

# Rust

The Rust client is for Rust test harnesses that drive kailash from code: the
crate contains a generated layer (openapi-generator `rust` generator:
reqwest-backed free functions + serde models) plus a thin hand-written facade,
`KailashClient`, which is the recommended entry point. TLS defaults to rustls
(no system OpenSSL dependency); the `native-tls` feature flips back to the
platform TLS stack.

## Installation

```toml
[dependencies]
kailash-client = "X.Y.Z"
tokio = { version = "1", features = ["macros", "rt-multi-thread"] }
```

The client version tracks the kailash release version — use the release that
matches your server. See the client README for where the current release is
published.

## Minimal example

Acquire a `redis` slot, print its connection URL, then release (the form that also deprovisions the underlying resource). Rust has no
`finally` — release explicitly on every exit path you take (here: the end of
`main`):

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

`SlotSpec` is a tagged enum (`SlotSpec::Demo`, `SlotSpec::Postgresql`,
`SlotSpec::Redis`, …) — every category has its own spec struct. The
per-category field shapes are documented under
[Categories](../categories/redis.md).

`AcquireRequest` also carries the optional `idempotency_key` (snake_case
here — every other client spells it `idempotencyKey`): while the slot bound
to your key is alive, resending the same key with an unchanged spec returns
the existing slot instead of creating a second one. One key per logical
acquisition; semantics and recipes:
[Idempotent acquire](../concepts/slots-lifecycle.md#idempotent-acquire).

## The `KailashClient` facade

The facade holds a generated `Configuration` (`client.configuration`) that
every generated api function takes as its first argument —
`slot_controller_api::acquire(&client.configuration, request)`,
`snapshot_controller_api::restore(&client.configuration, ...)` — and manages
the `Authorization` header on the underlying reqwest client.

## Authentication

All `/api/*` endpoints require authentication (Basic or Bearer):

- `KailashClient::new(base_url, Some((username, password)))` sends HTTP Basic
  on every request.
- `client.login(username, password).await?` exchanges the credentials for a
  Bearer token (12h TTL on the server) and uses it for subsequent requests;
  `client.logout().await?` revokes it and falls back to Basic (or clears the
  header if no Basic credentials were given).

The full model — ROOT/USER/AGENT roles, slot ownership, the external auth mode — is
in [Auth & Ownership](../concepts/auth-ownership.md).

## Errors and timeouts

Server errors normalize to the `status` / `message` / `message_key` triple;
network-layer failures (reqwest/serde/io) return `None` and remain the
caller's business:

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

The client imposes no timeouts or retries of its own — build a reqwest client
with your own timeout and assign it to `configuration.client`.
