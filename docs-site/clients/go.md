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

Releases are Go module tags on the repository: this submodule is tagged as
`clients/kailash-client-go/vX.Y.Z`, so pin a version with
`go get github.com/qiangyt/kailash/clients/kailash-client-go@vX.Y.Z`. The client
version tracks the kailash release version — use the release that matches
your server.

## Minimal example

Acquire a `redis` slot, print its endpoint, release in a `defer` with
`ForceDrop(true)` (the form that also deprovisions the underlying resource):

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
	client := kailashclient.NewKailashClient("http://<your-host>:18080", "<user>", "<password>")

	request := kailashclient.AcquireRequest{
		Spec: kailashclient.RedisSlotSpecAsSlotSpec(
			kailashclient.NewRedisSlotSpec("my-app", "run-1", 600),
		),
	}
	slot, _, err := client.SlotControllerAPI.Acquire(ctx).AcquireRequest(request).Execute()
	if err != nil {
		log.Fatal(err)
	}
	defer func() {
		if _, err := client.SlotControllerAPI.Release(ctx, slot.GetSlotId()).
			ForceDrop(true).Execute(); err != nil {
			log.Print(err)
		}
	}()
	fmt.Println(slot.GetSlotId(), slot.GetEndpoint())
}
```

`SlotSpec` is a oneOf wrapper — wrap a concrete spec with the `...AsSlotSpec`
helpers (`DemoSlotSpecAsSlotSpec`, `PgSlotSpecAsSlotSpec`,
`RedisSlotSpecAsSlotSpec`, …). The per-category field shapes are documented
under [Categories](../categories/redis.md).

## The `KailashFacade`

`NewKailashClient(baseURL, username, password)` returns a `KailashFacade`
that embeds the generated `*APIClient`, so every generated api service is
reachable directly: `client.SlotControllerAPI`,
`client.SnapshotControllerAPI`, `client.CategoryControllerAPI`,
`client.InstanceControllerAPI`, `client.AuthControllerAPI`,
`client.UserControllerAPI`, and more.

## Authentication

All `/api/*` endpoints require authentication (Basic or Bearer):

- `NewKailashClient(baseURL, username, password)` sends HTTP Basic on every
  request.
- `client.Login(ctx, username, password)` exchanges the credentials for a
  Bearer token (12h TTL on the server) and uses it for subsequent requests;
  `client.Logout(ctx)` revokes it and falls back to Basic (or clears the
  header if no Basic credentials were given).

The full model — ROOT/USER roles, slot ownership, the external auth mode — is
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
