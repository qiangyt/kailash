---
tags: [client]
---

# REST API

Everything kailash does is one REST API — the six language clients are thin
wrappers over it, and nothing they do is unavailable to you directly. This
page is for languages without a client, for quick scripts, and for debugging:
how to authenticate with curl, the two calls every workflow needs, and where
to get the OpenAPI spec the clients are generated from.

## Authentication

All `/api/*` endpoints require authentication. Two options, both shown
against `http://<your-host>:18080`:

- **HTTP Basic** — send credentials on every request:

  ```bash
  curl -sS -u <user>:<password> http://<your-host>:18080/api/categories
  ```

- **Bearer token** — exchange the credentials once (token TTL is 12h on the
  server), then send the token:

  ```bash
  TOKEN=$(curl -sS -X POST http://<your-host>:18080/api/auth/login \
    -H 'Content-Type: application/json' \
    -d '{"username":"<user>","password":"<password>"}' | jq -r .token)

  curl -sS -H "Authorization: Bearer $TOKEN" http://<your-host>:18080/api/categories
  ```

  Revoke with `POST /api/auth/logout` (same `Authorization` header).

The full model — ROOT/USER/AGENT roles, slot ownership, the external auth mode
where Basic and login are disabled — is in
[Auth & Ownership](../concepts/auth-ownership.md).

## The two calls every workflow needs

**Acquire** — `POST /api/slots`. A `redis` slot with the required base fields
(`callerApp`, `callerRun`, `timeoutSeconds` — required on every category):

```bash
curl -sS -u <user>:<password> -X POST http://<your-host>:18080/api/slots \
  -H 'Content-Type: application/json' \
  -d '{"spec":{"category":"redis","callerApp":"my-app","callerRun":"run-1","timeoutSeconds":600}}'
```

Response `200` (values abbreviated):

```json
{
  "slotId": "slot-V1StGXR8-Z5jdHi6B-myT",
  "category": "redis",
  "resourceName": "3",
  "connection": {
    "category": "redis", "scheme": "redis",
    "host": "<your-host>", "port": 16379, "db": 3, "channelPrefix": "kg_a1b2c3d4"
  },
  "urls": {
    "redis": "redis://<your-host>:16379/3",
    "redisAuth": "redis://slot-slot-V1StGXR8-Z5jdHi6B-myT:<password>@<your-host>:16379/3"
  },
  "credentials": { "username": "slot-slot-V1StGXR8-Z5jdHi6B-myT", "password": "..." },
  "status": "ALLOCATED",
  "expiresAt": "2027-01-01T12:10:00Z"
}
```

The `spec` object is polymorphic, keyed by `category` — each category's
fields are documented under [Categories](../categories/redis.md), and the
full acquire lifecycle (seed, snapshot, transitional states) in
[Your First Slot](../getting-started/first-slot.md) and
[Slots & Lifecycle](../concepts/slots-lifecycle.md). No inline seed here, so
the slot lands at `ALLOCATED`; an inline `seed` object would reach
`PROVISIONED` in the same call.

Next to `spec` the body may carry optional top-level fields — `snapshotId`,
`whenFull`, `clientId` and `idempotencyKey`. The last one makes retries
safe: a 1–128 printable-ASCII string identifying one logical acquisition;
while the slot bound to your key is alive, resending the same key with an
unchanged `spec` returns the existing slot instead of creating a second one
([Idempotent acquire](../concepts/slots-lifecycle.md#idempotent-acquire)).

**Release** — `DELETE /api/slots/{slotId}`, which deprovisions the underlying
resource together with the slot record:

```bash
curl -sS -u <user>:<password> -X DELETE \
  'http://<your-host>:18080/api/slots/slot-V1StGXR8-Z5jdHi6B-myT'
```

## Getting the OpenAPI spec

The clients are generated from the server's own OpenAPI document. Get it from
a running instance:

- `GET /v3/api-docs` — this endpoint requires no credentials, and the
  document covers every category registered on that
  instance — first-party and third-party, enabled and disabled alike:

  ```bash
  curl -sS http://<your-host>:18080/v3/api-docs -o kailash-api.json
  ```

## Generating your own client

The repository's `client-codegen/` directory is a stub Maven project for
exactly this: clone the repository, `cd client-codegen`, and run
openapi-generator against your instance's spec (prerequisites: JDK 17+ and
Maven — the generator plugin is pulled from Maven Central):

```bash
# python (pydantic v2)
mvn org.openapitools:openapi-generator-maven-plugin:7.23.0:generate \
  -Dopenapi.generator.maven.plugin.inputSpec=http://<your-host>:18080/v3/api-docs \
  -Dopenapi.generator.maven.plugin.generatorName=python \
  -Dopenapi.generator.maven.plugin.output=<output-dir> \
  -Dopenapi.generator.maven.plugin.packageName=kailash_client \
  -Dopenapi.generator.maven.plugin.generateApis=true \
  -Dopenapi.generator.maven.plugin.generateSupportingFiles=true \
  -Dopenapi.generator.maven.plugin.generateApiTests=false \
  -Dopenapi.generator.maven.plugin.generateModelTests=false \
  -Dopenapi.generator.maven.plugin.generateApiDocumentation=false \
  -Dopenapi.generator.maven.plugin.generateModelDocumentation=false
```

Swap `generatorName` for your target (`rust`, `go`, `typescript-fetch`,
`javascript`, or any other openapi-generator generator) — the output is
self-contained. Because the spec comes from your instance, the generated
models cover whatever categories that instance has registered, including
third-party plugins.
