---
tags: [client]
---

# TypeScript

TypeScript client 面向「要全类型 kailash client 的 Node 与浏览器测试工具」：包里是生成层（typescript-fetch：api + model + runtime）加一个手写的薄门面 `KailashClient`（推荐入口）。kailash 自己的 Web UI 就是消费这个 client 的。

## 安装 { #installation }

```bash
npm install kailash-client-ts
```

client 版本跟随 kailash 发版版本——用与你服务器一致的那个版本。当前版本发布到哪里，见 client README。

生成的 `dist` 文件使用不带扩展名的 ESM import。bundler 能正常解析，纯 Node 不行：直接运行编译后的 JavaScript 时，要在加载脚本前注册一个 resolve hook，补上 `.js` 或解析 `/index.js`。仓内 `clients/kailash-client-javascript/test/extensionless-loader.mjs` 是一份最小实现。安装它的 `register-loader.mjs` 内容为：

```js
import { register } from "node:module";
register("./extensionless-loader.mjs", import.meta.url);
```

然后运行 `node --import ./register-loader.mjs your-script.mjs`。

## 最小例子 { #minimal-example }

acquire 一个 `redis` slot、打印连接 URL、在 `finally` 里 release（这种形态会把底层资源一起清掉）。示例显式传 full 参考栈的本机地址（`48080`；standard 栈是 `12080`，embedded 栈是 `14080`）：

```ts
import { KailashClient } from "kailash-client-ts";

const client = new KailashClient("http://localhost:48080", ["<user>", "<password>"]);

const slot = await client.slots.acquire({
  acquireRequest: {
    spec: { category: "redis", callerApp: "my-app", callerRun: "run-1", timeoutSeconds: 600 },
    idempotencyKey: "run-1:redis-main",
  },
});
try {
  console.log(slot.slotId, slot.urls!.redis);
} finally {
  await client.slots.release({ slotId: slot.slotId! });
}
```

`spec` 字段是以 `category` 为鉴别键的 tagged union——每个 category 有自己的形态，如 `category: "postgresql"`、`category: "redis"`。各 category 的字段见 [Categories 章](../categories/redis.zh.md)。

`AcquireRequest` 还收可选的 `idempotencyKey`：你的键绑定的 slot 还活着时，同键 + 原样 spec 重发返回既有 slot，不会建第二个。一次获取一个键；语义与用法见[幂等 acquire](../concepts/slots-lifecycle.zh.md#idempotent-acquire)。

## `KailashClient` 门面 { #the-kailashclient-facade }

门面组装生成层 `Configuration`，并把每个生成 api 挂成属性：`client.slots`、`client.snapshots`、`client.categories`、`client.instances`、`client.users`、`client.auth`、`client.slotList`、`client.probe`、`client.audit`、`client.cdp`。不传 `baseUrl` 时缺省 `http://localhost:18080`。

要复杂装配——middleware 链、自定义 `fetch`——自己组装生成层 `Configuration` 直接传给生成 api 类；门面的第三个构造参数也收自定义 `fetchApi`。

## 认证 { #authentication }

所有 `/api/*` 端点都要认证（Basic 或 Bearer）：

- `new KailashClient(baseUrl, [username, password])` 每请求带 HTTP Basic。
- `await client.login(username, password)` 用凭证换 Bearer token（服务端 TTL 12h）并用于后续请求；`await client.logout()` 吊销并回落 Basic（构造时没给 Basic 凭证则清掉认证头）。

完整模型——ROOT/USER/AGENT 三级角色、slot ownership、external 认证模式——见[认证与归属](../concepts/auth-ownership.zh.md)。

## 错误与超时 { #errors-and-timeouts }

服务端错误归一成 `status` / `message` / `messageKey` 三个字段：

```ts
import { KailashApiError } from "kailash-client-ts";

try {
  await client.slots.acquire(request);
} catch (e) {
  const err = await KailashApiError.fromUnknown(e);
  console.log(err.status, err.message, err.messageKey);
}
```

client 不托管超时与重试——经第三个构造参数注入自定义 `fetchApi`（如配 `AbortSignal.timeout(...)`）。
