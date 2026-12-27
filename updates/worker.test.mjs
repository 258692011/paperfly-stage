import test from 'node:test'
import assert from 'node:assert/strict'
import worker from './worker.mjs'
import { readFileSync } from 'node:fs'

const url = 'https://updates.example.org/v1/latest'
const release = { id: 17, tag_name: 'v2.0.4', draft: false, prerelease: false, assets: [] }
function fixture(t, reply) {
  const calls = [], writes = []
  let cached
  t.mock.method(globalThis, 'fetch', async (target, init) => {
    calls.push([target, init])
    return reply(target)
  })
  globalThis.caches = { default: {
    async match() { return cached?.clone() },
    async put(key, response) { writes.push(key); cached = response }
  } }
  t.after(() => { delete globalThis.caches })
  const send = (u = url, method = 'GET') => worker.fetch(new Request(u, {
    method, headers: { Authorization: 'private', Cookie: 'private', 'CF-Connecting-IP': 'private' }
  }), {}, { waitUntil() {} })
  return { send, calls, writes }
}

test('isolated service with Workers logs disabled and no database', () => {
  const config = JSON.parse(readFileSync(new URL('./wrangler.jsonc', import.meta.url)))
  assert.equal(config.observability.enabled, false)
  assert.equal(config.preview_urls, false)
  assert.equal(config.d1_databases, undefined)
})
test('fixed routes and shared cache carry no incoming metadata', async t => {
  const { send, calls, writes } = fixture(t, u => Response.json(u.endsWith('/attach_files') ? [] : release))
  const expected = { github: release, gitee: { release, files: [] } }
  for (let n = 0; n < 2; n++) assert.deepEqual(await (await send()).json(), expected)
  assert.equal(calls.length, 3)
  assert.equal(calls[2][0], 'https://gitee.com/api/v5/repos/judydragon/paperfly-stage/releases/17/attach_files')
  for (const [target, init] of calls) {
    assert.ok(['api.github.com', 'gitee.com'].includes(new URL(target).hostname))
    assert.equal(init.redirect, 'manual')
    assert.deepEqual(Object.keys(init.headers), ['Accept', 'User-Agent'])
  }
  assert.equal(writes.length, 1)
  assert.equal(writes[0].url, 'https://updates.example.org/cache/v1/latest')
  assert.deepEqual([...writes[0].headers], [])
})
test('manual, query and unrelated requests cannot trigger upstream fetches', async t => {
  const { send, calls } = fixture(t, () => Response.json(release))
  for (const [u, method] of [[url, 'POST'], [url + '?id=x'], [url + '/other']])
    assert.equal((await send(u, method)).status, 404)
  assert.equal(calls.length, 0)
})
test('a missing mirror does not suppress the other response', async t => {
  const { send, calls } = fixture(t, u => Response.json(u.includes('github') ? release : { ...release, id: '../' }))
  const response = await send()
  assert.deepEqual(await response.json(), { github: release, gitee: null })
  assert.equal(calls.length, 2)
})
test('invalid, oversized and unavailable upstreams fail without caching', async t => {
  const { send, writes } = fixture(t, u => u.includes('github')
    ? new Response('x'.repeat(131073)) : Response.json({ ...release, prerelease: true }))
  assert.equal((await send()).status, 503)
  assert.equal(writes.length, 0)
})
test('redirects are never accepted as public release data', async t => {
  const { send, calls, writes } = fixture(t, () => Response.redirect('https://other.example.org/', 302))
  assert.equal((await send()).status, 503)
  assert.equal(calls.length, 2)
  assert.equal(writes.length, 0)
})
