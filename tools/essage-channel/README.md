# essage-channel

Chat with a Claude Code session from the Essage Android app, over Tailscale.

It is a Claude Code [channel](https://code.claude.com/docs/en/channels-reference): Claude Code
starts it as an MCP server, and it serves a small HTTP API for the phone (see `PROTOCOL.md`).
Tool approval prompts are relayed to the phone too.

Needs Node.js 18+, Claude Code, and Tailscale on both the computer and the phone.

## 1. Install

```bash
cd tools/essage-channel
npm install
```

## 2. Register it with Claude Code

Either from the project you want to work in:

```bash
claude mcp add essage -- node /absolute/path/to/tools/essage-channel/essage-channel.mjs
```

or with a `.mcp.json` in that project:

```json
{
  "mcpServers": {
    "essage": {
      "command": "node",
      "args": ["/absolute/path/to/tools/essage-channel/essage-channel.mjs"]
    }
  }
}
```

The server name must be `essage`. Add `"--host", "100.x.y.z"` to the args if you use option A below.

## 3. Start Claude Code with the channel

Custom channels are not on the allowlist during the research preview, so use the development flag
and confirm the warning:

```bash
claude --dangerously-load-development-channels server:essage
```

Claude Code must keep running for replies to reach the phone. Run it inside `tmux` (or `screen`)
so it survives closing the terminal or SSH session.

## 4. Make it reachable from the phone

The bridge listens on `127.0.0.1:8790` by default and refuses `0.0.0.0` / `::`. Pick one:

- **A. Bind to the Tailscale address:** pass `--host 100.x.y.z` (your machine's address from
  `tailscale ip -4`). Essage address: `http://100.x.y.z:8790`.
- **B. `tailscale serve` (HTTPS):** keep the default and run once:

  ```bash
  tailscale serve --bg --https=8790 http://127.0.0.1:8790
  ```

  Essage address: `https://<machine>.<tailnet>.ts.net:8790`.

Use `--port` (or `ESSAGE_CHANNEL_PORT`) to change the port.

## 5. Connect Essage

```bash
node essage-channel.mjs --print-token
```

prints the access token and the addresses found on this machine. In Essage, enter the
**address** from step 4 and the **token**. The token lives in `~/.config/essage-channel/token`
(delete it to rotate; set `ESSAGE_CHANNEL_TOKEN` to override). Anyone with the token can talk
to your session and approve tool calls, so keep it private.

## Troubleshooting

- `/mcp` in Claude Code shows the server status. Logs go to stderr; start Claude Code with
  `--debug` to see them in `~/.claude/debug/`.
- "address in use": an old bridge is still running; find it with `lsof -i :8790`.
- Tests: `npm test`.
