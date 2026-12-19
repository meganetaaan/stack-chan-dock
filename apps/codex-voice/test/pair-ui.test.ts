import assert from 'node:assert/strict'
import { spawn } from 'node:child_process'
import { once } from 'node:events'
import { mkdtempSync, rmSync } from 'node:fs'
import { createServer } from 'node:net'
import { tmpdir } from 'node:os'
import { join } from 'node:path'
import { test } from 'node:test'
import { fileURLToPath } from 'node:url'
import { setTimeout as delay } from 'node:timers/promises'
import { peerPhase } from '../src/peer/pair-page.js'

test('closing a peer after Hub disconnect waits for fresh registration', () => {
  const ready = peerPhase('online', 'PTT ready')
  assert.equal(ready, 'ready')
  assert.equal(peerPhase(ready, 'peer closed'), 'online')
  const disconnected = peerPhase(ready, 'Hub disconnected')
  assert.equal(peerPhase(disconnected, 'peer closed'), 'connecting')
  assert.equal(peerPhase(disconnected, 'PTT ready'), 'connecting')
  assert.equal(peerPhase(disconnected, 'Hub registered webrtc.ptt.v1'), 'online')
})

test('loopback pairing rejects foreign origins and never returns the credential', { timeout: 15000 }, async t => {
  const dir = mkdtempSync(join(tmpdir(), 'pair-ui-'))
  const probe = createServer().listen(0, '127.0.0.1')
  await once(probe, 'listening')
  const address = probe.address()
  assert(address && typeof address !== 'string')
  probe.close()
  await once(probe, 'close')
  const url = 'http://127.0.0.1:' + address.port
  const mock = `globalThis.fetch = async (url, opts) => {
    if (url.endsWith('/pair') && JSON.parse(opts.body).code === 'ABCD-1234-ABCD')
      return Response.json({name:'Desk', credential:'private-value'})
    if (url.endsWith('/assignment') && opts.headers.Authorization === 'Bearer private-value')
      return Response.json({name:'Desk', deviceId:null})
    return new Response(null, {status:401})
  }`
  const child = spawn(process.execPath, [
    '--import', 'data:text/javascript,' + encodeURIComponent(mock),
    fileURLToPath(new URL('../src/peer/pair-ui.js', import.meta.url)),
    'https://example.test', 'unused', '192.168.1.2', dir, String(address.port),
  ])
  t.after(() => {
    child.kill()
    rmSync(dir, { recursive: true, force: true })
  })
  await once(child.stdout, 'data', { signal: AbortSignal.timeout(6000) })
  const html = await (await fetch(url)).text()
  const nonce = html.match(/<script nonce="([^"]+)"/)?.[1]
  assert(nonce)
  const headers = { 'X-Dock': nonce, Origin: url }
  const pair = (body: string, Origin = url) => fetch(url + '/pair', { method: 'POST', headers: { ...headers, Origin }, body })
  assert.equal((await fetch(url + '/status')).status, 403)
  assert.equal((await pair('abcd1234abcd', 'https://foreign.test')).status, 403)
  assert.equal((await pair('bad')).status, 400)
  assert.equal((await pair('0000-0000-0000')).status, 400)
  assert.deepEqual(await (await pair('abcd1234abcd')).json(), {})
  const status = async () => (await fetch(url + '/status', { headers })).json()
  let data = await status()
  for (let i = 0; i < 30 && data.phase === 'connecting'; i++) {
    await delay(50)
    data = await status()
  }
  assert.deepEqual(data, { phase: 'waiting', name: 'Desk', origin: 'https://example.test' })
})
