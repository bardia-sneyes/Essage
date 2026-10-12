#!/usr/bin/env node
// essage-channel: a Claude Code channel (MCP server over stdio) that also serves the
// Essage HTTP API (see PROTOCOL.md) so the Essage Android app can chat with this session.
//
// stdout is the MCP stdio channel. Never write anything else to it (except in --print-token
// mode, which does not start MCP). All logging goes to stderr.

import http from 'node:http'
import fs from 'node:fs'
import os from 'node:os'
import path from 'node:path'
import net from 'node:net'
import { randomBytes, randomUUID, createHash, timingSafeEqual } from 'node:crypto'
import { Server } from '@modelcontextprotocol/sdk/server/index.js'
import { StdioServerTransport } from '@modelcontextprotocol/sdk/server/stdio.js'
import { ListToolsRequestSchema, CallToolRequestSchema } from '@modelcontextprotocol/sdk/types.js'
import { z } from 'zod'

const VERSION = '0.1.0'
const PROTOCOL = 1
const DEFAULT_HOST = '127.0.0.1'
const DEFAULT_PORT = 8790
const MAX_EVENTS = 500
const HEARTBEAT_MS = 15_000
const MAX_BODY_BYTES = 1024 * 1024
const MAX_ID_LENGTH = 200
const SEEN_IDS_LIMIT = 5000

function log(...args) {
  process.stderr.write(`[essage-channel] ${args.join(' ')}\n`)
}

// ---------------------------------------------------------------------------
// CLI / config

function usage() {
  return [
    'Usage: essage-channel [--host <addr>] [--port <n>] [--print-token]',
    '',
    '  --host <addr>    HTTP bind address (default 127.0.0.1, env ESSAGE_CHANNEL_HOST).',
    '                   Use your Tailscale address (100.x.y.z) or keep 127.0.0.1 behind',
    '                   `tailscale serve`. Wildcard addresses (0.0.0.0, ::) are refused.',
    '  --port <n>       HTTP port (default 8790, env ESSAGE_CHANNEL_PORT).',
    '  --print-token    Print the access token and the addresses to type into Essage, then exit.',
    '',
    'Normally Claude Code starts this as an MCP server; see README.md.',
  ].join('\n')
}

function parseArgs(argv) {
  const opts = { host: undefined, port: undefined, printToken: false, help: false }
  for (let i = 0; i < argv.length; i++) {
    const a = argv[i]
    const eq = a.indexOf('=')
    const key = a.startsWith('--') && eq > 0 ? a.slice(0, eq) : a
    const inline = a.startsWith('--') && eq > 0 ? a.slice(eq + 1) : undefined
    const value = () => {
      if (inline !== undefined) return inline
      const v = argv[++i]
      if (v === undefined) throw new Error(`${key} needs a value`)
      return v
    }
    switch (key) {
      case '--host': opts.host = value(); break
      case '--port': opts.port = value(); break
      case '--print-token': opts.printToken = true; break
      case '-h': case '--help': opts.help = true; break
      default: throw new Error(`unknown argument: ${a}`)
    }
  }
  return opts
}

function isWildcardHost(host) {
  const h = host.trim().replace(/^\[|\]$/g, '').toLowerCase()
  if (h === '' || h === '*' || h === '0.0.0.0' || h === '0') return true
  if (net.isIPv6(h)) {
    // all-zero IPv6 address in any spelling (::, ::0, 0:0:0:0:0:0:0:0, ::ffff:0.0.0.0)
    if (h === '::ffff:0.0.0.0') return true
    return h.split(':').every(part => part === '' || /^0+$/.test(part))
  }
  return false
}

function configDir() {
  return process.env.ESSAGE_CHANNEL_HOME || path.join(os.homedir(), '.config', 'essage-channel')
}

function ensureDir(dir) {
  fs.mkdirSync(dir, { recursive: true, mode: 0o700 })
}

function loadToken(dir) {
  const fromEnv = process.env.ESSAGE_CHANNEL_TOKEN
  if (fromEnv && fromEnv.trim()) return fromEnv.trim()
  const file = path.join(dir, 'token')
  try {
    const t = fs.readFileSync(file, 'utf8').trim()
    if (t) return t
  } catch (e) {
    if (e.code !== 'ENOENT') throw e
  }
  const token = randomBytes(32).toString('base64url')
  ensureDir(dir)
  fs.writeFileSync(file, token + '\n', { mode: 0o600 })
  fs.chmodSync(file, 0o600)
  log(`created a new access token in ${file}`)
  return token
}

function tailscaleAddresses() {
  const out = []
  for (const list of Object.values(os.networkInterfaces())) {
    for (const a of list || []) {
      if (a.family !== 'IPv4' && a.family !== 4) continue
      const [p0, p1] = a.address.split('.').map(Number)
      // Tailscale hands out addresses from 100.64.0.0/10
      if (p0 === 100 && p1 >= 64 && p1 <= 127) out.push(a.address)
    }
  }
  return [...new Set(out)]
}

function printToken(token, host, port) {
  const lines = []
  lines.push(`Token:   ${token}`)
  lines.push('')
  lines.push('Addresses:')
  lines.push(`  http://${host.includes(':') ? `[${host}]` : host}:${port}   (what the bridge binds to)`)
  if (host !== '127.0.0.1') lines.push(`  http://127.0.0.1:${port}`)
  const ts = tailscaleAddresses()
  for (const ip of ts) {
    const note = ip === host ? '' : `   (needs --host ${ip})`
    if (ip !== host) lines.push(`  http://${ip}:${port}${note}`)
  }
  if (ts.length === 0) lines.push('  (no Tailscale 100.x.y.z address found on this machine)')
  lines.push(`  https://<this-machine>.<tailnet>.ts.net:${port}   (with: tailscale serve --bg --https=${port} http://127.0.0.1:${port})`)
  lines.push('')
  lines.push('In Essage, enter one of the addresses reachable from the phone and the token.')
  process.stdout.write(lines.join('\n') + '\n')
}

// ---------------------------------------------------------------------------
// Event log

class EventLog {
  constructor(file) {
    this.file = file
    this.seq = 0
    this.events = []
    this.listeners = new Set()
    this.load()
  }

  load() {
    let raw
    try {
      raw = fs.readFileSync(this.file, 'utf8')
    } catch (e) {
      if (e.code === 'ENOENT') return
      throw e
    }
    try {
      const data = JSON.parse(raw)
      const events = Array.isArray(data) ? data : Array.isArray(data.events) ? data.events : []
      this.events = events.filter(e => e && Number.isInteger(e.seq) && typeof e.type === 'string').slice(-MAX_EVENTS)
      const lastStored = this.events.length ? this.events[this.events.length - 1].seq : 0
      const declared = Number.isInteger(data.seq) ? data.seq : 0
      this.seq = Math.max(lastStored, declared)
    } catch (e) {
      const bad = `${this.file}.corrupt-${Date.now()}`
      log(`could not parse ${this.file} (${e.message}); moved it to ${bad} and starting a new log`)
      try { fs.renameSync(this.file, bad) } catch {}
    }
  }

  save() {
    const tmp = `${this.file}.tmp`
    fs.writeFileSync(tmp, JSON.stringify({ version: 1, seq: this.seq, events: this.events }), { mode: 0o600 })
    fs.renameSync(tmp, this.file)
  }

  append(type, fields) {
    const event = { seq: ++this.seq, type, ts: Date.now(), ...fields }
    this.events.push(event)
    if (this.events.length > MAX_EVENTS) this.events.splice(0, this.events.length - MAX_EVENTS)
    try {
      this.save()
    } catch (e) {
      log(`failed to persist events: ${e.message}`)
    }
    for (const fn of this.listeners) {
      try { fn(event) } catch (e) { log(`listener error: ${e.message}`) }
    }
    return event
  }

  after(seq) {
    return this.events.filter(e => e.seq > seq)
  }
}

// ---------------------------------------------------------------------------
// HTTP helpers

function sendJson(res, status, body) {
  const data = JSON.stringify(body)
  res.writeHead(status, {
    'Content-Type': 'application/json; charset=utf-8',
    'Content-Length': Buffer.byteLength(data),
    'Cache-Control': 'no-store',
  })
  res.end(data)
}

function sendError(res, status, message, extraHeaders) {
  if (extraHeaders) for (const [k, v] of Object.entries(extraHeaders)) res.setHeader(k, v)
  sendJson(res, status, { error: message })
}

class HttpError extends Error {
  constructor(status, message) { super(message); this.status = status }
}

function readJson(req) {
  return new Promise((resolve, reject) => {
    const chunks = []
    let size = 0
    let failed = false
    req.on('data', chunk => {
      if (failed) return
      size += chunk.length
      if (size > MAX_BODY_BYTES) {
        failed = true
        reject(new HttpError(413, 'request body too large'))
        req.resume()
        return
      }
      chunks.push(chunk)
    })
    req.on('end', () => {
      if (failed) return
      const text = Buffer.concat(chunks).toString('utf8')
      if (!text.trim()) return reject(new HttpError(400, 'request body must be JSON'))
      try {
        resolve(JSON.parse(text))
      } catch {
        reject(new HttpError(400, 'request body is not valid JSON'))
      }
    })
    req.on('error', reject)
  })
}

function makeAuthCheck(token) {
  const expected = createHash('sha256').update(token, 'utf8').digest()
  return req => {
    const header = req.headers.authorization
    if (typeof header !== 'string') return false
    const m = /^Bearer\s+(.+)$/i.exec(header.trim())
    if (!m) return false
    // hash both sides so the compare is constant-time regardless of length
    const given = createHash('sha256').update(m[1].trim(), 'utf8').digest()
    return timingSafeEqual(given, expected)
  }
}

function parseSeq(value) {
  if (value === undefined || value === null || value === '') return 0
  const n = Number(value)
  return Number.isFinite(n) && n >= 0 ? Math.floor(n) : null
}

function sseFrame(event) {
  return `id: ${event.seq}\nevent: ${event.type}\ndata: ${JSON.stringify(event)}\n\n`
}

// ---------------------------------------------------------------------------
// Main

const INSTRUCTIONS = [
  'Messages from the user\'s phone arrive as <channel source="essage" message_id="...">text</channel>.',
  'They are sent from the Essage app on the user\'s Android phone.',
  'The phone cannot see this terminal: anything you want the user to read must be sent with the `reply` tool',
  '(argument `text`; markdown is fine). Always reply through the tool, including short acknowledgements',
  'and the final "done" summary of what you did, otherwise the user sees nothing.',
  'Keep replies phone-friendly: concise, short paragraphs or bullet lists, no wide tables, and only short',
  'code snippets when they matter.',
].join(' ')

async function main() {
  let opts
  try {
    opts = parseArgs(process.argv.slice(2))
  } catch (e) {
    process.stderr.write(`essage-channel: ${e.message}\n\n${usage()}\n`)
    process.exit(2)
  }
  if (opts.help) {
    process.stderr.write(usage() + '\n')
    process.exit(0)
  }

  const host = (opts.host ?? process.env.ESSAGE_CHANNEL_HOST ?? DEFAULT_HOST).trim().replace(/^\[|\]$/g, '')
  const portRaw = opts.port ?? process.env.ESSAGE_CHANNEL_PORT ?? String(DEFAULT_PORT)
  const port = Number(portRaw)
  if (!Number.isInteger(port) || port < 0 || port > 65535) {
    process.stderr.write(`essage-channel: invalid port: ${portRaw}\n`)
    process.exit(2)
  }
  if (isWildcardHost(host)) {
    process.stderr.write(
      `essage-channel: refusing to bind to wildcard address "${host}": that would expose the bridge on every network.\n` +
      '  Use --host <your Tailscale 100.x.y.z address>, or keep the default 127.0.0.1 and run\n' +
      `  tailscale serve --bg --https=${port} http://127.0.0.1:${port}\n`,
    )
    process.exit(2)
  }

  const dir = configDir()
  ensureDir(dir)
  const token = loadToken(dir)

  if (opts.printToken) {
    printToken(token, host, port)
    process.exit(0)
  }

  const events = new EventLog(path.join(dir, 'events.json'))
  const isAuthorized = makeAuthCheck(token)

  // message id -> ack seq, seeded from stored ack events so retries after a restart are
  // still recognized as duplicates
  const seen = new Map()
  for (const e of events.events) if (e.type === 'ack' && typeof e.id === 'string') seen.set(e.id, e.seq)
  const pending = new Map() // message id -> promise of ack seq while delivery is in flight
  const sseClients = new Set()

  // ---- MCP side ----------------------------------------------------------
  const mcp = new Server(
    { name: 'essage', version: VERSION },
    {
      capabilities: {
        experimental: { 'claude/channel': {}, 'claude/channel/permission': {} },
        tools: {},
      },
      instructions: INSTRUCTIONS,
    },
  )

  mcp.setRequestHandler(ListToolsRequestSchema, async () => ({
    tools: [{
      name: 'reply',
      description:
        'Send a message to the user\'s phone (Essage app). The phone cannot see the terminal, so use this ' +
        'for every answer, question, and "done" summary. Markdown is supported; keep it concise.',
      inputSchema: {
        type: 'object',
        properties: {
          text: { type: 'string', description: 'The message to show on the phone (markdown OK).' },
        },
        required: ['text'],
      },
    }],
  }))

  mcp.setRequestHandler(CallToolRequestSchema, async req => {
    if (req.params.name !== 'reply') {
      return { isError: true, content: [{ type: 'text', text: `unknown tool: ${req.params.name}` }] }
    }
    const text = req.params.arguments?.text
    if (typeof text !== 'string' || text.length === 0) {
      return { isError: true, content: [{ type: 'text', text: 'reply needs a non-empty string `text`' }] }
    }
    events.append('reply', { id: randomUUID(), text })
    events.append('status', { state: 'idle' })
    return { content: [{ type: 'text', text: 'sent' }] }
  })

  const PermissionRequestSchema = z.object({
    method: z.literal('notifications/claude/channel/permission_request'),
    params: z.object({
      request_id: z.string(),
      tool_name: z.string(),
      description: z.string(),
      input_preview: z.string(),
    }).passthrough(),
  })

  mcp.setNotificationHandler(PermissionRequestSchema, async ({ params }) => {
    events.append('permission', {
      request_id: params.request_id,
      tool_name: params.tool_name,
      description: params.description,
      input_preview: params.input_preview,
    })
  })

  let shuttingDown = false
  let httpServer
  const shutdown = (why, code = 0) => {
    if (shuttingDown) return
    shuttingDown = true
    log(`shutting down (${why})`)
    try { httpServer?.close() } catch {}
    for (const res of sseClients) { try { res.end() } catch {} }
    setTimeout(() => process.exit(code), 50).unref()
  }

  mcp.onclose = () => shutdown('MCP connection closed')
  mcp.onerror = err => log(`MCP error: ${err?.message ?? err}`)
  process.stdin.on('end', () => shutdown('stdin closed'))
  process.on('SIGTERM', () => shutdown('SIGTERM'))
  process.on('SIGINT', () => shutdown('SIGINT'))

  await mcp.connect(new StdioServerTransport())

  async function deliver(id, text) {
    await mcp.notification({
      method: 'notifications/claude/channel',
      params: { content: text, meta: { message_id: id } },
    })
    const ack = events.append('ack', { id })
    events.append('status', { state: 'working' })
    seen.set(id, ack.seq)
    if (seen.size > SEEN_IDS_LIMIT) seen.delete(seen.keys().next().value)
    return ack.seq
  }

  // ---- HTTP side ---------------------------------------------------------
  const session = path.basename(process.cwd()) || process.cwd()

  async function handle(req, res) {
    const url = new URL(req.url, 'http://localhost')
    if (!isAuthorized(req)) {
      req.resume()
      return sendError(res, 401, 'unauthorized', { 'WWW-Authenticate': 'Bearer' })
    }
    const route = url.pathname.replace(/\/+$/, '') || '/'
    const allow = methods => {
      if (methods.includes(req.method)) return true
      req.resume()
      sendError(res, 405, 'method not allowed', { Allow: methods.join(', ') })
      return false
    }

    if (route === '/v1/info') {
      if (!allow(['GET'])) return
      return sendJson(res, 200, { protocol: PROTOCOL, kind: 'claude-code', name: 'Claude Code', session })
    }

    if (route === '/v1/messages') {
      if (!allow(['POST'])) return
      const body = await readJson(req)
      const id = body?.id
      const text = body?.text
      if (typeof id !== 'string' || id.length === 0 || id.length > MAX_ID_LENGTH) {
        throw new HttpError(400, `"id" must be a non-empty string of at most ${MAX_ID_LENGTH} characters`)
      }
      if (typeof text !== 'string' || text.trim().length === 0) {
        throw new HttpError(400, '"text" must be a non-empty string')
      }
      if (seen.has(id)) return sendJson(res, 200, { accepted: true, seq: seen.get(id) })
      let p = pending.get(id)
      if (!p) {
        p = deliver(id, text).finally(() => pending.delete(id))
        pending.set(id, p)
      }
      const seq = await p
      return sendJson(res, 200, { accepted: true, seq })
    }

    if (route === '/v1/permissions') {
      if (!allow(['POST'])) return
      const body = await readJson(req)
      const requestId = typeof body?.request_id === 'string' ? body.request_id.trim().toLowerCase() : ''
      const behavior = typeof body?.behavior === 'string' ? body.behavior.trim().toLowerCase() : ''
      if (!requestId || requestId.length > 64) throw new HttpError(400, '"request_id" must be a non-empty string')
      if (behavior !== 'allow' && behavior !== 'deny') throw new HttpError(400, '"behavior" must be "allow" or "deny"')
      await mcp.notification({
        method: 'notifications/claude/channel/permission',
        params: { request_id: requestId, behavior },
      })
      events.append('permission_resolved', { request_id: requestId, behavior })
      return sendJson(res, 200, { ok: true })
    }

    if (route === '/v1/events') {
      if (!allow(['GET'])) return
      const fromQuery = parseSeq(url.searchParams.get('after'))
      const fromHeader = parseSeq(req.headers['last-event-id'])
      if (fromQuery === null) throw new HttpError(400, '"after" must be a non-negative integer')
      const after = Math.max(fromQuery, fromHeader ?? 0)
      return openStream(req, res, after)
    }

    req.resume()
    return sendError(res, 404, 'not found')
  }

  function openStream(req, res, after) {
    res.writeHead(200, {
      'Content-Type': 'text/event-stream; charset=utf-8',
      'Cache-Control': 'no-cache, no-transform',
      Connection: 'keep-alive',
      'X-Accel-Buffering': 'no',
    })
    req.socket.setNoDelay(true)
    req.socket.setKeepAlive(true)
    req.socket.setTimeout(0)
    res.write(': connected\n\n')
    // Replay and subscription happen in the same tick, so no event can slip in between.
    for (const e of events.after(after)) res.write(sseFrame(e))
    const onEvent = e => { if (e.seq > after) res.write(sseFrame(e)) }
    events.listeners.add(onEvent)
    sseClients.add(res)
    const ping = setInterval(() => res.write(': ping\n\n'), HEARTBEAT_MS)
    const close = () => {
      clearInterval(ping)
      events.listeners.delete(onEvent)
      sseClients.delete(res)
    }
    req.on('close', close)
    res.on('close', close)
    res.on('error', close)
  }

  httpServer = http.createServer((req, res) => {
    handle(req, res).catch(err => {
      if (err instanceof HttpError) {
        if (!res.headersSent) sendError(res, err.status, err.message)
        return
      }
      log(`request error on ${req.method} ${req.url}: ${err?.stack ?? err}`)
      if (!res.headersSent) sendError(res, 500, 'internal error')
      else res.end()
    })
  })
  httpServer.requestTimeout = 0
  httpServer.headersTimeout = 30_000

  httpServer.on('error', err => {
    log(`HTTP server error on ${host}:${port}: ${err.message}`)
    if (err.code === 'EADDRINUSE') log('another process (maybe a stale bridge) is using that port')
    shutdown('HTTP listen failed', 1)
  })

  httpServer.listen(port, host, () => {
    const addr = httpServer.address()
    const shown = addr.family === 'IPv6' || addr.family === 6 ? `[${addr.address}]` : addr.address
    log(`listening on http://${shown}:${addr.port} (events seq ${events.seq}, config ${dir})`)
  })
}

main().catch(err => {
  log(`fatal: ${err?.stack ?? err}`)
  process.exit(1)
})
