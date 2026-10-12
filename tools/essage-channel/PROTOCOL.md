# Essage channel protocol, v1

How the Essage Android app talks to a Claude Code session on another machine. The bridge
(`essage-channel.mjs`) is a Claude Code [channel](https://code.claude.com/docs/en/channels-reference):
Claude Code spawns it over stdio as an MCP server, and it also serves this small HTTP API, which
Essage reaches over Tailscale.

```
Essage (phone) --HTTP over Tailscale--> essage-channel --MCP stdio--> Claude Code session
```

## Transport and auth

- Plain HTTP on `127.0.0.1:8790` by default (`--host`, `--port`, or `ESSAGE_CHANNEL_HOST` /
  `ESSAGE_CHANNEL_PORT`). Reach it from the phone either by binding to the machine's Tailscale
  address (`--host 100.x.y.z`) or by putting `tailscale serve` in front of it (HTTPS with a
  `*.ts.net` certificate). The bridge refuses to bind to a wildcard address (`0.0.0.0`, `::`).
- Every request carries `Authorization: Bearer <token>`. Anything else gets `401`.
  The token is created on first run (32 random bytes, base64url) and kept in
  `~/.config/essage-channel/token` (mode 0600), or taken from `ESSAGE_CHANNEL_TOKEN`.
  `node essage-channel.mjs --print-token` prints it with the addresses to type into Essage.
- Bodies are JSON (`Content-Type: application/json`), UTF-8. Errors are
  `{"error": "<message>"}` with a 4xx/5xx status.

## Endpoints

### `GET /v1/info`

```json
{ "protocol": 1, "kind": "claude-code", "name": "Claude Code", "session": "<working directory name>" }
```

### `POST /v1/messages`

A message from the phone to Claude.

```json
{ "id": "<client message id, unique>", "text": "..." }
```

Returns `200 {"accepted": true, "seq": <event seq of the ack>}`. A repeated `id` is accepted
again without being delivered twice. The text reaches Claude as a channel event
(`<channel source="essage" message_id="...">text</channel>`), and the bridge records an `ack`
event, then a `status` event with `"state": "working"`.

### `POST /v1/permissions`

The phone's answer to a permission prompt.

```json
{ "request_id": "abcde", "behavior": "allow" }
```

`behavior` is `allow` or `deny`. Returns `200 {"ok": true}` and records a `permission_resolved`
event. Unknown request ids still return 200 (Claude Code drops verdicts it didn't ask for).

### `GET /v1/events?after=<seq>`

Server-Sent Events. First replays every stored event with `seq > after` (`after` defaults to 0;
the `Last-Event-ID` header works too), then streams new ones live. A comment line `: ping` goes
out every 15 seconds. Each event:

```
id: <seq>
event: <type>
data: <json>

```

`seq` increases by one per event and survives restarts (the last 500 events are kept in
`~/.config/essage-channel/events.json`). Event `data` always includes `seq`, `type` and `ts`
(epoch milliseconds), plus:

| type | fields | meaning |
| --- | --- | --- |
| `ack` | `id` | The phone's message `id` was handed to Claude. |
| `status` | `state`: `working` or `idle` | Claude is busy with the phone's message / finished replying. |
| `reply` | `id`, `text` | A message from Claude (markdown). `id` is unique. |
| `permission` | `request_id`, `tool_name`, `description`, `input_preview` | Claude Code wants approval for a tool call. |
| `permission_resolved` | `request_id`, `behavior` | The phone answered a prompt. |

## MCP side

- Capabilities: `experimental: { "claude/channel": {}, "claude/channel/permission": {} }`, `tools: {}`.
- Tool `reply` `{ "text": string }`: sends `text` to the phone as a `reply` event, then a
  `status idle` event.
- `notifications/claude/channel/permission_request` becomes a `permission` event;
  `POST /v1/permissions` becomes `notifications/claude/channel/permission`.
