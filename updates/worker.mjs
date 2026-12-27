// A public release mirror. Only the dedicated Worker's aggregate request metric is used.
const github = 'https://api.github.com/repos/businiaoyo/paperfly-stage/releases/latest'
const gitee = 'https://gitee.com/api/v5/repos/judydragon/paperfly-stage/releases/'
const maxBytes = 128 * 1024

async function read(url, signal) {
  const response = await fetch(url, {
    signal, redirect: 'manual',
    headers: { Accept: 'application/json', 'User-Agent': 'OpenWorkbench-ReleaseMirror' }
  })
  if (response.status !== 200 || !response.body) throw new Error('Unavailable')
  const reader = response.body.getReader()
  const decoder = new TextDecoder()
  let size = 0, text = ''
  for (;;) {
    const { value, done } = await reader.read()
    if (done) break
    size += value.byteLength
    if (size > maxBytes) {
      await reader.cancel()
      throw new Error('Oversized')
    }
    text += decoder.decode(value, { stream: true })
  }
  return JSON.parse(text + decoder.decode())
}

async function release(url, signal) {
  const data = await read(url, signal)
  if (data.prerelease !== false || data.draft || !/^v\d+\.\d+\.\d+$/.test(data.tag_name)
      || !Array.isArray(data.assets)) throw new Error('No stable release')
  if (url === github) return data
  if (!Number.isSafeInteger(data.id) || data.id <= 0) throw new Error('Invalid release id')
  const files = await read(gitee + data.id + '/attach_files', signal)
  if (!Array.isArray(files)) throw new Error('Invalid attachments')
  return { release: data, files }
}

async function latest() {
  const timeout = AbortSignal.timeout(3000)
  const [gh, ge] = await Promise.all([
    release(github, timeout).catch(() => null),
    release(gitee + 'latest', timeout).catch(() => null)
  ])
  if (!gh && !ge) return null
  const body = JSON.stringify({ github: gh, gitee: ge })
  if (new TextEncoder().encode(body).length > maxBytes) return null
  return new Response(body, { headers: {
    'Content-Type': 'application/json; charset=utf-8',
    'Cache-Control': 'public, max-age=' + (gh && ge ? 600 : 120)
  } })
}

export default {
  async fetch(request, env, ctx) {
    const url = new URL(request.url)
    if (request.method !== 'GET' || url.pathname !== '/v1/latest' || url.search)
      return new Response(null, { status: 404 })
    // Cache only the shared public response. Never copy request headers to storage or upstreams.
    const key = new Request(url.origin + '/cache/v1/latest')
    const cache = caches.default
    const hit = await cache.match(key).catch(() => null)
    if (hit) return hit
    const result = await latest()
    if (!result) return new Response(null, { status: 503 })
    ctx.waitUntil(cache.put(key, result.clone()).catch(() => {}))
    return result
  }
}
