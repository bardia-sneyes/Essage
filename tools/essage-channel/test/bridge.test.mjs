import { test, before, after } from 'node:test'
import assert from 'node:assert/strict'
import { spawn } from 'node:child_process'
import fs from 'node:fs'
import os from 'node:os'
import path from 'node:path'
import http from 'node:http'
import net from 'node:net'
import { fileURLToPath } from 'node:url'
import { Client } from '@modelcontextprotocol/sdk/client/index.js'
import { StdioClientTransport } from '@modelcontextprotocol/sdk/client/stdio.js'
import { z } from 'zod'

const here = path.dirname(fileURLToPath(import.meta.url))
const BRIDGE = path.resolve(here, '..', 'essage-channel.mjs')

const ChannelSchema = z.object({
  method: z.literal('notifications/claude/channel'),
  params: z.object({ content: z.string(), meta: z.record(z.string(), z.string()).optional() }),
})
const VerdictSchema = z.object({
  method: z.literal('notifications/claude/channel/permission'),
  params: z.object({ request_id: z.string(), behavior: z.string() }),
})

function freePort() {
  return new Promise((resolve, reject) => {
    const s = net.createServer()
    s.unref()
    s.on('error', reject)
    s.listen(0, '127.0.0.1', () => {
      const { port } = s.address()
      s.close(() => resolve(port))
    })
  })
}

async function waitFor(fn, { timeout = 5000, interval = 20, what = 'condition' } = {}) {
  const deadline = Date.now() + timeout
  for (;;) {
    const v = await fn()
    if (v) return v
    if (Date.now() > deadline) throw new Error(`timed out waiting for ${what}`)
    await new Promise(r => setTimeout(r, interval))
  }
}

function request(port, method, pathname, { token, body, headers = {} } = {}) {
  return new Promise((resolve, reject) => {
    const data = body === undefined ? undefined : JSON.stringify(body)
    const req = http.request({
      host: '127.0.0.1', port, method, path: pathname,
      headers: {
        ...(token ? { Authorization: `Bearer ${token}` } : {}),
        ...(data ? { 'Content-Type': 'application/json', 'Content-Length': Buffer.byteLength(data) } : {}),
        ...headers,
      },
    }, res => {
      const chunks = []
      res.on('data', c => chunks.push(c))
      res.on('end', () => {
        const text = Buffer.concat(chunks).toString('utf8')
        let json
        try { json = JSON.parse(text) } catch {}
        resolve({ status: res.statusCode, headers: res.headers, json, text })
      })
    })
    req.on('error', reject)
    if (data) req.write(data)
    req.end()
  })
}

/** Opens GET /v1/events and parses SSE frames into `events`. */
function openSse(port, token, { after, lastEventId } = {}) {
  const events = []
  const comments = []
  let req
  const ready = new Promise((resolve, reject) => {
    const q = after === undefined ? '' : `?after=${after}`
    req = http.get({
      host: '127.0.0.1', port, path: `/v1/events${q}`,
      headers: { Authorization: `Bearer ${token}`, ...(lastEventId !== undefined ? { 'Last-Event-ID': String(lastEventId) } : {}) },
    }, res => {
      if (res.statusCode !== 200) return reject(new Error(`SSE status ${res.statusCode}`))
      assert.match(res.headers['content-type'], /^text\/event-stream/)
      let buf = ''
      res.setEncoding('utf8')
      res.on('data', chunk => {
        buf += chunk
        let i
        while ((i = buf.indexOf('\n\n')) >= 0) {
          const frame = buf.slice(0, i)
          buf = buf.slice(i + 2)
          const ev = {}
          for (const line of frame.split('\n')) {
            if (line.startsWith(':')) { comments.push(line); continue }
            const c = line.indexOf(':')
            const k = line.slice(0, c)
            const v = line.slice(c + 1).replace(/^ /, '')
            if (k === 'data') ev.data = (ev.data ? ev.data + '\n' : '') + v
            else ev[k] = v
          }
          if (ev.data !== undefined) events.push({ id: Number(ev.id), event: ev.event, data: JSON.parse(ev.data) })
        }
      })
      resolve()
    })
    req.on('error', err => { if (err.code !== 'ECONNRESET') reject(err) })
  })
  return { events, comments, ready, close: () => req.destroy() }
}

class Bridge {
  constructor(home, port) {
    this.home = home
    this.port = port
    this.channel = []
    this.verdicts = []
    this.stderr = ''
  }

  async start() {
    this.transport = new StdioClientTransport({
      command: process.execPath,
      args: [BRIDGE],
      env: {
        ...process.env,
        ESSAGE_CHANNEL_HOME: this.home,
        ESSAGE_CHANNEL_PORT: String(this.port),
        ESSAGE_CHANNEL_HOST: '127.0.0.1',
        ESSAGE_CHANNEL_TOKEN: '',
      },
      stderr: 'pipe',
    })
    this.transport.stderr.on('data', d => { this.stderr += d })
    this.client = new Client({ name: 'test-client', version: '0.0.0' }, { capabilities: {} })
    this.client.setNotificationHandler(ChannelSchema, n => { this.channel.push(n.params) })
    this.client.setNotificationHandler(VerdictSchema, n => { this.verdicts.push(n.params) })
    await this.client.connect(this.transport)
    await waitFor(async () => {
      try { return (await request(this.port, 'GET', '/v1/info')).status === 401 } catch { return false }
    }, { what: `bridge HTTP on ${this.port}\n${this.stderr}` })
    this.token = fs.readFileSync(path.join(this.home, 'token'), 'utf8').trim()
    return this
  }

  req(method, pathname, body) {
    return request(this.port, method, pathname, { token: this.token, body })
  }

  sse(opts) {
    return openSse(this.port, this.token, opts)
  }

  async stop() {
    const pid = this.transport.pid
    await this.client.close()
    if (pid) await waitFor(() => { try { process.kill(pid, 0); return false } catch { return true } }, { what: 'bridge exit' })
  }
}

let tmpRoot
before(() => { tmpRoot = fs.mkdtempSync(path.join(os.tmpdir(), 'essage-channel-test-')) })
after(() => { fs.rmSync(tmpRoot, { recursive: true, force: true }) })

async function newBridge(name) {
  const home = path.join(tmpRoot, name)
  return new Bridge(home, await freePort()).start()
}

test('initialize advertises channel + permission capabilities, instructions and the reply tool', async () => {
  const b = await newBridge('init')
  try {
    const caps = b.client.getServerCapabilities()
    assert.deepEqual(caps.experimental?.['claude/channel'], {})
    assert.deepEqual(caps.experimental?.['claude/channel/permission'], {})
    assert.ok(caps.tools)
    assert.match(b.client.getInstructions(), /source="essage"/)
    assert.match(b.client.getInstructions(), /reply/)
    const { tools } = await b.client.listTools()
    const reply = tools.find(t => t.name === 'reply')
    assert.ok(reply, 'reply tool listed')
    assert.deepEqual(reply.inputSchema.required, ['text'])
    const st = fs.statSync(path.join(b.home, 'token'))
    assert.equal(st.mode & 0o777, 0o600)
    assert.equal(Buffer.from(b.token, 'base64url').length, 32)
    const info = await b.req('GET', '/v1/info')
    assert.equal(info.status, 200)
    assert.equal(info.json.protocol, 1)
    assert.equal(info.json.kind, 'claude-code')
    assert.equal(typeof info.json.session, 'string')
  } finally { await b.stop() }
})

test('requests without a valid bearer token get 401', async () => {
  const b = await newBridge('auth')
  try {
    for (const [method, p] of [['GET', '/v1/info'], ['GET', '/v1/events'], ['POST', '/v1/messages'], ['POST', '/v1/permissions']]) {
      const none = await request(b.port, method, p, { body: method === 'POST' ? { id: 'x', text: 'hi' } : undefined })
      assert.equal(none.status, 401, `${method} ${p} without token`)
      assert.equal(typeof none.json.error, 'string')
      const wrong = await request(b.port, method, p, { token: b.token + 'x', body: method === 'POST' ? { id: 'x', text: 'hi' } : undefined })
      assert.equal(wrong.status, 401, `${method} ${p} with wrong token`)
    }
    assert.equal(b.channel.length, 0)
  } finally { await b.stop() }
})

test('POST /v1/messages delivers a channel notification and records ack + status working; duplicates are not redelivered', async () => {
  const b = await newBridge('messages')
  try {
    const r = await b.req('POST', '/v1/messages', { id: 'm-1', text: 'hello from the phone' })
    assert.equal(r.status, 200)
    assert.equal(r.json.accepted, true)
    assert.equal(typeof r.json.seq, 'number')
    await waitFor(() => b.channel.length === 1, { what: 'channel notification' })
    assert.equal(b.channel[0].content, 'hello from the phone')
    assert.deepEqual(b.channel[0].meta, { message_id: 'm-1' })

    const sse = b.sse({ after: 0 })
    await sse.ready
    await waitFor(() => sse.events.length >= 2, { what: 'replayed events' })
    const [ack, status] = sse.events
    assert.equal(ack.event, 'ack')
    assert.equal(ack.data.id, 'm-1')
    assert.equal(ack.data.seq, r.json.seq)
    assert.equal(ack.id, r.json.seq)
    assert.equal(typeof ack.data.ts, 'number')
    assert.equal(status.event, 'status')
    assert.equal(status.data.state, 'working')
    assert.equal(status.data.seq, ack.data.seq + 1)

    const dup = await b.req('POST', '/v1/messages', { id: 'm-1', text: 'hello from the phone' })
    assert.equal(dup.status, 200)
    assert.equal(dup.json.accepted, true)
    assert.equal(dup.json.seq, r.json.seq)
    await new Promise(res => setTimeout(res, 200))
    assert.equal(b.channel.length, 1, 'duplicate not delivered again')
    assert.equal(sse.events.filter(e => e.event === 'ack').length, 1)
    sse.close()

    const bad = await b.req('POST', '/v1/messages', { id: 'm-2' })
    assert.equal(bad.status, 400)
    assert.equal(typeof bad.json.error, 'string')
  } finally { await b.stop() }
})

test('reply tool produces a reply event (then status idle) on a live SSE stream; ?after and Last-Event-ID replay', async () => {
  const b = await newBridge('reply')
  try {
    const sse = b.sse()
    await sse.ready
    await b.req('POST', '/v1/messages', { id: 'q1', text: 'what is up?' })
    const res = await b.client.callTool({ name: 'reply', arguments: { text: '**All good.**' } })
    assert.ok(!res.isError)
    await waitFor(() => sse.events.some(e => e.event === 'status' && e.data.state === 'idle'), { what: 'live reply + idle' })
    const types = sse.events.map(e => e.event)
    assert.deepEqual(types, ['ack', 'status', 'reply', 'status'])
    const reply = sse.events[2]
    assert.equal(reply.data.text, '**All good.**')
    assert.equal(typeof reply.data.id, 'string')
    assert.equal(reply.data.type, 'reply')
    const seqs = sse.events.map(e => e.data.seq)
    assert.deepEqual(seqs, [seqs[0], seqs[0] + 1, seqs[0] + 2, seqs[0] + 3])
    sse.close()

    const replay = b.sse({ after: seqs[1] })
    await replay.ready
    await waitFor(() => replay.events.length >= 2, { what: 'replay after' })
    await new Promise(r => setTimeout(r, 100))
    assert.deepEqual(replay.events.map(e => e.data.seq), [seqs[2], seqs[3]])
    replay.close()

    const viaHeader = b.sse({ lastEventId: seqs[2] })
    await viaHeader.ready
    await waitFor(() => viaHeader.events.length >= 1, { what: 'Last-Event-ID replay' })
    await new Promise(r => setTimeout(r, 100))
    assert.deepEqual(viaHeader.events.map(e => e.data.seq), [seqs[3]])
    viaHeader.close()

    const r2 = await b.client.callTool({ name: 'reply', arguments: {} })
    assert.ok(r2.isError)
  } finally { await b.stop() }
})

test('permission relay: permission_request -> permission event -> POST /v1/permissions -> verdict notification', async () => {
  const b = await newBridge('perm')
  try {
    const sse = b.sse()
    await sse.ready
    await b.client.notification({
      method: 'notifications/claude/channel/permission_request',
      params: { request_id: 'abcde', tool_name: 'Bash', description: 'List files', input_preview: '{"command":"ls -la"}' },
    })
    await waitFor(() => sse.events.some(e => e.event === 'permission'), { what: 'permission event' })
    const p = sse.events.find(e => e.event === 'permission').data
    assert.equal(p.request_id, 'abcde')
    assert.equal(p.tool_name, 'Bash')
    assert.equal(p.description, 'List files')
    assert.equal(p.input_preview, '{"command":"ls -la"}')

    const r = await b.req('POST', '/v1/permissions', { request_id: 'abcde', behavior: 'allow' })
    assert.equal(r.status, 200)
    assert.deepEqual(r.json, { ok: true })
    await waitFor(() => b.verdicts.length === 1, { what: 'verdict notification' })
    assert.deepEqual(b.verdicts[0], { request_id: 'abcde', behavior: 'allow' })
    await waitFor(() => sse.events.some(e => e.event === 'permission_resolved'), { what: 'permission_resolved' })
    const resolved = sse.events.find(e => e.event === 'permission_resolved').data
    assert.equal(resolved.request_id, 'abcde')
    assert.equal(resolved.behavior, 'allow')

    const unknown = await b.req('POST', '/v1/permissions', { request_id: 'zzzzz', behavior: 'deny' })
    assert.equal(unknown.status, 200)
    await waitFor(() => b.verdicts.length === 2, { what: 'second verdict' })
    assert.deepEqual(b.verdicts[1], { request_id: 'zzzzz', behavior: 'deny' })

    const bad = await b.req('POST', '/v1/permissions', { request_id: 'abcde', behavior: 'maybe' })
    assert.equal(bad.status, 400)
    sse.close()
  } finally { await b.stop() }
})

test('event log persists across restarts and seq keeps increasing', async () => {
  const home = path.join(tmpRoot, 'persist')
  const b1 = await new Bridge(home, await freePort()).start()
  const r1 = await b1.req('POST', '/v1/messages', { id: 'p1', text: 'first' })
  await b1.client.callTool({ name: 'reply', arguments: { text: 'one' } })
  await b1.stop()
  const stored = JSON.parse(fs.readFileSync(path.join(home, 'events.json'), 'utf8'))
  assert.equal(stored.events.length, 4)

  const b2 = await new Bridge(home, await freePort()).start()
  try {
    assert.equal(b2.token, b1.token, 'token reused')
    const dup = await b2.req('POST', '/v1/messages', { id: 'p1', text: 'first' })
    assert.equal(dup.json.seq, r1.json.seq, 'id from before the restart is still a duplicate')
    const r2 = await b2.req('POST', '/v1/messages', { id: 'p2', text: 'second' })
    assert.equal(r2.json.seq, r1.json.seq + 4)
    await waitFor(() => b2.channel.length === 1)
    assert.equal(b2.channel[0].content, 'second')
    const sse = b2.sse({ after: 0 })
    await sse.ready
    await waitFor(() => sse.events.length >= 6, { what: 'full replay' })
    const seqs = sse.events.map(e => e.data.seq)
    assert.deepEqual(seqs, seqs.map((_, i) => seqs[0] + i))
    assert.deepEqual(sse.events.map(e => e.event), ['ack', 'status', 'reply', 'status', 'ack', 'status'])
    sse.close()
  } finally { await b2.stop() }
})

test('wildcard bind hosts are refused with exit code 2', async () => {
  for (const host of ['0.0.0.0', '::', '[::]']) {
    const child = spawn(process.execPath, [BRIDGE, '--host', host], {
      env: { ...process.env, ESSAGE_CHANNEL_HOME: path.join(tmpRoot, 'wild') },
      stdio: ['pipe', 'pipe', 'pipe'],
    })
    let stderr = ''
    let stdout = ''
    child.stderr.on('data', d => { stderr += d })
    child.stdout.on('data', d => { stdout += d })
    const code = await new Promise(resolve => child.on('exit', resolve))
    assert.equal(code, 2, `exit code for ${host}`)
    assert.match(stderr, /wildcard/)
    assert.equal(stdout, '')
  }
})
