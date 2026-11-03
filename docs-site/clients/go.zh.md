---
tags: [client]
---

# Go

Go client 面向「用代码驱动 kailash 的 Go 测试套件与工具」：模块里是生成层（openapi-generator 的 `go` 生成器：类型化 api service + model）加一个手写的薄门面 `NewKailashClient` / `KailashFacade`（推荐入口）。

## 安装 { #installation }

```bash
go get github.com/qiangyt/kailash/clients/kailash-client-go
```

发版形态是仓上的 Go module tag：该子模块以 `clients/kailash-client-go/vX.Y.Z` 打 tag，钉版本用
`go get github.com/qiangyt/kailash/clients/kailash-client-go@vX.Y.Z`。client 版本跟随 kailash 发版版本——用与你服务器一致的那个版本。

## 最小例子 { #minimal-example }

acquire 一个 `redis` slot、打印 endpoint、在 `defer` 里以 `ForceDrop(true)` release（这种形态会把底层资源一起清掉）：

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

`SlotSpec` 是 oneOf 包装——用 `...AsSlotSpec` 帮手函数包一个具体 spec（`DemoSlotSpecAsSlotSpec`、`PgSlotSpecAsSlotSpec`、`RedisSlotSpecAsSlotSpec` 等）。各 category 的字段形态见 [Categories 章](../categories/redis.zh.md)。

## `KailashFacade` 门面 { #the-kailashfacade }

`NewKailashClient(baseURL, username, password)` 返回的 `KailashFacade` 内嵌生成的 `*APIClient`，所以每个生成 api service 都可直达：`client.SlotControllerAPI`、`client.SnapshotControllerAPI`、`client.CategoryControllerAPI`、`client.InstanceControllerAPI`、`client.AuthControllerAPI`、`client.UserControllerAPI` 等。

## 认证 { #authentication }

所有 `/api/*` 端点都要认证（Basic 或 Bearer）：

- `NewKailashClient(baseURL, username, password)` 每请求带 HTTP Basic。
- `client.Login(ctx, username, password)` 用凭证换 Bearer token（服务端 TTL 12h）并用于后续请求；`client.Logout(ctx)` 吊销并回落 Basic（构造时没给 Basic 凭证则清掉认证头）。

完整模型——ROOT/USER 两级角色、slot ownership、external 认证模式——见[认证与归属](../concepts/auth-ownership.zh.md)。

## 错误与超时 { #errors-and-timeouts }

生成的 api 调用返回 `(result, *http.Response, error)`。把错误归一成 `Status` / `Message` / `MessageKey` 三件套：

```go
slot, resp, err := client.SlotControllerAPI.Acquire(ctx).AcquireRequest(request).Execute()
if err != nil {
	if apiErr := kailashclient.AsApiError(resp, err); apiErr != nil {
		log.Fatalf("kailash: HTTP %d: %s (%s)", apiErr.Status, apiErr.Message, apiErr.MessageKey)
	}
	log.Fatal(err)
}
```

client 不托管超时与重试——传一个带 deadline 的 `context.Context`，或配置
`kailashclient.NewConfiguration().HTTPClient`。
