import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { DatabaseSync } from 'node:sqlite';
import worker, { digest } from './worker.mjs';

const key = () => crypto.randomUUID().replaceAll('-','').repeat(2);
const alice = key(), bob = key(), admin = key();
const ticket = () => ({nonce:crypto.randomUUID(),kind:'bug',message:'test',device:''});

async function setup() {
  const db = new DatabaseSync(':memory:');
  db.exec(readFileSync(new URL('./schema.sql',import.meta.url),'utf8'));
  const env = {
    ADMIN_HASH:await digest(admin), LIMITER:{limit:()=>({success:true})},
    DB:{prepare:sql=>({bind:(...args)=>({
      first:()=>db.prepare(sql).get(...args), all:()=>({results:db.prepare(sql).all(...args)})
    })})}
  };
  function call(path, token, data = {}) {
    const body = JSON.stringify(data);
    return worker.fetch(new Request('https://example.org/' + path,{method:'POST',body,
      headers:{'Content-Type':'application/json','Content-Length':String(Buffer.byteLength(body)),
        Authorization:'Bearer ' + token}}),env);
  }
  return {call,db,env};
}

test('isolation, idempotency, reply lifecycle and stale edits',async()=>{
  const {call} = await setup();
  const input = ticket();
  assert.equal((await call('submit',alice,input)).status,201);
  assert.equal((await call('submit',alice,input)).status,200);
  assert.equal((await call('submit',alice,{...input,message:'changed'})).status,409);
  assert.equal((await call('admin/list',bob)).status,401);
  assert.equal((await call('admin/save',alice)).status,401);
  assert.equal((await (await call('mine',bob,{owner:alice})).json()).tickets.length,0);
  const {tickets} = await (await call('admin/list',admin)).json();
  assert.equal(tickets.length,1);
  assert.equal(tickets[0].owner,undefined);
  const edit = {id:tickets[0].id,revision:0,state:'done',reply:'fixed'};
  assert.equal((await call('admin/save',admin,edit)).status,200);
  assert.equal((await call('admin/save',admin,edit)).status,409);
  const mine = await (await call('mine',alice)).json();
  assert.equal(mine.tickets[0].reply,'fixed');
  assert.equal(mine.tickets[0].state,'done');
});

test('reject invalid input, missing credentials, over-quota and missing secret',async()=>{
  const {call,env,db} = await setup();
  assert.equal((await call('mine','')).status,401);
  for (const message of [' ','x'.repeat(2001),{},null,'\0']) {
    assert.equal((await call('submit',alice,{...ticket(),message})).status,400);
  }
  env.ADMIN_HASH = undefined;
  assert.equal((await call('admin/list',admin)).status,401);
  db.exec("INSERT INTO daily VALUES(date('now'),1500)");
  assert.equal((await call('submit',alice,ticket())).status,429);
  assert.equal((await (await call('mine',alice)).json()).tickets.length,0);
  env.LIMITER.limit=()=>({success:false});
  assert.equal((await call('mine',alice)).status,429);
});

test('pagination respects ownership',async()=>{
  const {call} = await setup();
  for (let i=0;i<12;i++) await call('submit',i===4 ? bob : alice,ticket());
  const first = await (await call('mine',alice)).json();
  assert.equal(first.tickets.length,10);
  assert.ok(first.more);
  const last = await (await call('mine',alice,{before:first.tickets[9].id})).json();
  assert.equal(last.tickets.length,1);
  assert.equal(last.more,false);
});

test('daily quota isolates owners, preserves retries, and resets on a new day',async()=>{
  const {call,db} = await setup();
  const input=ticket();
  assert.equal((await call('submit',alice,input)).status,201);
  for(let i=1;i<20;i++)assert.equal((await call('submit',alice,ticket())).status,201);
  assert.equal((await call('submit',alice,ticket())).status,429);
  assert.equal((await call('submit',alice,input)).status,200);
  assert.equal((await call('submit',bob,ticket())).status,201);
  db.exec("UPDATE tickets SET created=unixepoch('now','-1 day')");
  assert.equal((await call('submit',alice,ticket())).status,201);
});
