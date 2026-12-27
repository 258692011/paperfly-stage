import { page, script } from './admin.mjs';

const headers = {
  'cache-control': 'no-store',
  'x-content-type-options': 'nosniff',
  'referrer-policy': 'no-referrer',
  'content-security-policy': "default-src 'none'; script-src 'self'; style-src 'unsafe-inline'; connect-src 'self'; frame-ancestors 'none'; base-uri 'none'; form-action 'none'"
};
const json = (value, status = 200) => Response.json(value, {status, headers});
const error = status => json({error:status}, status);
const hex = /^[0-9a-f]{64}$/;
const integer = n => Number.isSafeInteger(n) && n >= 0;
const valid = (s,n) => typeof s === 'string' && s.length <= n && !s.includes('\0');
const fields = 'id,kind,message,device,state,reply,created,revision';

export async function digest(value) {
  const bytes = await crypto.subtle.digest('SHA-256', new TextEncoder().encode(value));
  return Array.from(new Uint8Array(bytes), b => b.toString(16).padStart(2,'0')).join('');
}

async function body(request) {
  if (request.headers.get('content-type')?.split(';')[0] !== 'application/json') return null;
  const length = Number(request.headers.get('content-length'));
  if (!integer(length) || length < 2 || length > 16384) return null;
  const value = await request.json().catch(() => null);
  return value && typeof value === 'object' && !Array.isArray(value) ? value : null;
}

async function api(request, env, path) {
  const admin = path.startsWith('/admin/');
  const ip = request.headers.get('cf-connecting-ip') || 'local';
  const limit = await env.LIMITER.limit({ key: (admin ? 'admin:' : path + ':') + ip });
  if (!limit.success) return error(429);
  const key = request.headers.get('authorization')?.match(/^Bearer ([0-9a-f]{64})$/)?.[1];
  if (!key) return error(401);
  const owner = await digest(key);
  if (admin && (!hex.test(env.ADMIN_HASH || '') || owner !== env.ADMIN_HASH)) return error(401);
  const data = await body(request);
  if (!data) return error(400);
  const sql = query => env.DB.prepare(query);
  if (path === '/submit') {
    const {nonce,kind,message,device} = data;
    if (!valid(nonce,36) || !/^[a-f0-9-]{36}$/.test(nonce) ||
        !['bug','idea','other'].includes(kind) || !valid(message,2000) ||
        !message.trim() || !valid(device,240)) return error(400);
    // A lost HTTP response can safely be retried with the same installation and nonce.
    const inserted = await sql(`INSERT INTO tickets(owner,nonce,kind,message,device)
      VALUES(?,?,?,?,?) ON CONFLICT(owner,nonce) DO NOTHING RETURNING id`)
      .bind(owner,nonce,kind,message,device).first();
    if (inserted) return json(inserted,201);
    const prior = await sql('SELECT id FROM tickets WHERE owner=? AND nonce=? AND kind=? AND message=? AND device=?')
      .bind(owner,nonce,kind,message,device).first();
    return prior ? json(prior) : error(409);
  }
  if (path === '/admin/save') {
    const {id,state,reply,revision} = data;
    if (!integer(id) || !integer(revision) || !['new','active','done'].includes(state)
        || !valid(reply,2000)) return error(400);
    const saved = await sql(`UPDATE tickets SET state=?,reply=?,revision=revision+1
      WHERE id=? AND revision=? RETURNING id,revision`).bind(state,reply,id,revision).first();
    return saved ? json(saved) : error(409);
  }
  const before = data.before ?? 0;
  if (!integer(before)) return error(400);
  const args = admin ? [] : [owner];
  const where = admin ? '' : 'owner=? AND ';
  const rows = await sql(`SELECT ${fields} FROM tickets WHERE ${where}id<? ORDER BY id DESC LIMIT 11`)
    .bind(...args,before || Number.MAX_SAFE_INTEGER).all();
  return json({tickets:rows.results.slice(0,10),more:rows.results.length>10});
}

export default {
  async fetch(request,env) {
    const path = new URL(request.url).pathname;
    if (request.method === 'GET' && (path === '/admin' || path === '/admin.js')) {
      const html = path === '/admin';
      return new Response(html ? page : script,{headers:{...headers,
        'content-type':(html ? 'text/html' : 'text/javascript') + '; charset=utf-8'}});
    }
    if (request.method !== 'POST' ||
        !['/submit','/mine','/admin/list','/admin/save'].includes(path)) return error(404);
    try { return await api(request,env,path); }
    catch (e) { return error(String(e).includes('daily_limit') ? 429 : 503); }
  }
};
