---
tags: [guide]
---

# MCP Server

kailash embeds an [MCP](https://modelcontextprotocol.io) server (streamable HTTP) — the same
16 tools as the REST API, callable from ZCode, Claude, Codex and any MCP client that speaks
streamable HTTP.

## Connect

- **URL**: `http://<kailash-host>:<port>/api/mcp` (e.g. `http://127.0.0.1:48080/api/mcp` for a
  local stack)
- **Auth**: HTTP **Basic** — your own kailash account (tools run as *you*; ownership rules apply)
- **Accept**: every request must carry `Accept: application/json, text/event-stream` (the MCP
  streamable-HTTP spec requires it; mainstream clients send it by default)

Typical client config is just the URL plus the `Authorization: Basic <base64(user:password)>`
header — see your client's MCP configuration docs for the carrier format.

## Stateless by design

The MCP endpoint keeps **no server-side session state**:

| Aspect | Behavior |
|---|---|
| `Mcp-Session-Id` | never issued, never validated — a stale header (e.g. from before a restart) is simply ignored |
| kailash restart | transparent to connected clients — no re-handshake, no "Session not found" |
| `initialize` | idempotent — every call returns the full result |
| `GET /api/mcp` (server-push stream) | `405` — kailash never pushes server-initiated messages |
| `DELETE /api/mcp` (session close) | `405` — there is no session to close |
| `logging/setLevel` | not supported (was a per-session capability kailash never exposed) |

Every tool call is independent and authenticated per request; nothing depends on a prior
handshake.

## Tools

The tool list mirrors the REST API one-to-one — discovery (`list_categories`,
`describe_category`), slot lifecycle (`acquire_slot`, `release_slot`, `provision_slot`,
`snapshot_slot`, `restore_snapshot`, `delete_snapshot`), and read-only queries (`list_slots`, `get_slot_health`,
`get_slot_logs`, `get_slot_stats`, `list_snapshots`, `get_slot_history`,
`search_audit_events`, `list_instances`). Call `describe_category` first when unsure how to
acquire a category — it returns the spec field list and a copy-paste acquire example.

Tool-level errors come back as `isError: true` results with an `ERROR <code> (<messageKey>):
<message>` text payload — the same error codes as the REST API.

`acquire_slot` takes: `category` and `timeoutSeconds` (both required),
`specJson` (category-specific fields), `callerRun`, `whenFull`
(`FAIL_FAST`/`WAIT`), `snapshotId` (template flow), and `idempotencyKey`
(optional) — set the key when a timed-out acquire may be retried: resending
the same key with an unchanged spec returns the existing slot instead of
creating a second one, and the key frees up once the slot is released. See
[Idempotent acquire](../concepts/slots-lifecycle.md#idempotent-acquire).

## Troubleshooting

- **401 on every call**: wrong/stale Basic credentials — regenerate the header.
- **400 mentioning "Accept"**: your client sends a single Accept value — it must send both
  `application/json` and `text/event-stream`.
- **All tools unreachable**: the kailash stack is down — check `GET /actuator/health`.
- **"Session not found"**: cannot happen — the endpoint is stateless; treat reachability issues
  as "stack down" instead.
