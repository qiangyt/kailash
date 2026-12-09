---
tags: [client]
---

# Go

The Go client is for Go test suites and tooling that drive kailash from code:
the module contains a generated layer (openapi-generator `go` generator:
typed api services + models) plus a thin hand-written facade,
`NewKailashClient` / `KailashFacade`, which is the recommended entry point.

## Installation

```bash
go get github.com/qiangyt/kailash/clients/kailash-client-go
```

The Go client is a nested module under `clients/kailash-client-go`. The
repository publishes plain `vX.Y.Z` release tags; per-module Go tags of the
form `clients/kailash-client-go/vX.Y.Z` are not published, so consume the
module from a cloned checkout — e.g. a `replace` directive pinning a release
tag — and match the checkout to your kailash server version.

## Minimal example

Acquire a `redis` slot, print its connection URL, release in a `defer` (the form that also deprovisions the underlying resource):

```go
package main

import (
	"context"
	"fmt"
	"log"

	kailashclient "github.com/qiangyt/kailash/clients/kailash-client-go"
)

func main() {
	ctx := context.Background()
	client := kailashclient.NewKailashClient("http://<your-host>:48080", "<user>", "<password>")

	request := kailashclient.AcquireRequest{
		Spec: kailashclient.RedisSlotSpecAsSlotSpec(
			kailashclient.NewRedisSlotSpec("my-app", "run-1", 600),
		),
		IdempotencyKey: kailashclient.PtrString("run-1:redis-main"),
	}
	slot, _, err := client.SlotControllerAPI.Acquire(ctx).AcquireRequest(request).Execute()
	if err != nil {
		log.Fatal(err)
	}
	defer func() {
		if _, err := client.SlotControllerAPI.Release(ctx, slot.GetSlotId()).
			Execute(); err != nil {
			log.Print(err)
		}
	}()
	fmt.Println(slot.GetSlotId(), slot.GetUrls()["redis"])
}
```

`SlotSpec` is a oneOf wrapper — wrap a concrete spec with the `...AsSlotSpec`
helpers (`DemoSlotSpecAsSlotSpec`, `PgSlotSpecAsSlotSpec`,
`RedisSlotSpecAsSlotSpec`, …). The per-category field shapes are documented
under [Categories](../categories/redis.md).

`AcquireRequest` also carries the optional `IdempotencyKey` (a `*string` —
use the `PtrString` helper): while the slot bound to your key is alive,
resending the same key with an unchanged spec returns the existing slot
instead of creating a second one. One key per logical acquisition; semantics
and recipes: [Idempotent acquire](../concepts/slots-lifecycle.md#idempotent-acquire).

## The `KailashFacade`

`NewKailashClient(baseURL, auth...)` returns a `KailashFacade` (the credentials are an optional variadic argument)
that embeds the generated `*APIClient`, so every generated api service is
reachable directly: `client.SlotControllerAPI`,
`client.SnapshotControllerAPI`, `client.CategoryControllerAPI`,
`client.InstanceControllerAPI`, `client.AuthControllerAPI`,
`client.UserControllerAPI`, and more.

## Authentication

All `/api/*` endpoints require authentication (Basic or Bearer):

- `NewKailashClient(baseURL, auth...)` sends HTTP Basic on every
  request.
- `client.Login(ctx, username, password)` exchanges the credentials for a
  Bearer token (12h TTL on the server) and uses it for subsequent requests;
  `client.Logout(ctx)` revokes it and falls back to Basic (or clears the
  header if no Basic credentials were given).

The full model — ROOT/USER/AGENT roles, slot ownership, the external auth mode — is
in [Auth & Ownership](../concepts/auth-ownership.md).

## Errors and timeouts

Generated api calls return `(result, *http.Response, error)`. Normalize the
error to the `Status` / `Message` / `MessageKey` triple:

```go
slot, resp, err := client.SlotControllerAPI.Acquire(ctx).AcquireRequest(request).Execute()
if err != nil {
	if apiErr := kailashclient.AsApiError(resp, err); apiErr != nil {
		log.Fatalf("kailash: HTTP %d: %s (%s)", apiErr.Status, apiErr.Message, apiErr.MessageKey)
	}
	log.Fatal(err)
}
```

The client imposes no timeouts or retries of its own — pass a
`context.Context` with a deadline, or configure
`kailashclient.NewConfiguration().HTTPClient`.
