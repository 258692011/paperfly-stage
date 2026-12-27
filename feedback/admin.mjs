export const page = `<!doctype html>
<html lang="zh-CN"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<title>纸飞工作台 · 反馈管理</title>
<style>
*{box-sizing:border-box}body{background:#f3f5f7;color:#202934;font:15px/1.6 system-ui;margin:0}
main{max-width:780px;margin:auto;padding:5vh 18px}h1{font-size:27px;margin:6px 0 20px}
label,small,#notice{color:#586574}small{display:block;overflow-wrap:anywhere}
article,form{background:white;padding:22px;border:1px solid #dde3e9;border-radius:18px;margin-bottom:16px}
input,textarea,select,button{color:inherit;font:inherit;padding:10px 14px;border:1px solid #cdd5df;border-radius:11px;background:#fff}
textarea,input{display:block;width:100%;margin:8px 0 14px}textarea{resize:vertical}
button{cursor:pointer}button.primary{background:#263c51;color:white;border-color:transparent}button:disabled{opacity:.55}
.row{display:flex;align-items:center;gap:10px;flex-wrap:wrap}strong{flex:1}p{white-space:pre-wrap;overflow-wrap:anywhere}
#notice{min-height:26px;margin:10px 0}article p{font-size:16px;margin:14px 0 20px}
</style></head><body><main>
<small>纸飞工作台　/　开发者</small><h1>反馈收件箱</h1>
<form id="login"><label>管理密钥<input id="key" type="password" autocomplete="off" required></label>
<button class="primary">打开收件箱</button></form>
<div id="tools" hidden><button id="refresh">刷新列表</button> <button id="logout">退出</button></div>
<div role="status" id="notice"></div><section id="list"></section><button id="more" hidden>更早的反馈</button>
</main><script src="/admin.js"></script></body></html>`;

// Keep browser code independent of the Worker bundler's runtime helpers.
export const script = String.raw`function dashboard() {
  const el = id => document.getElementById(id);
  let token = '', cursor = 0, loading = false;
  async function call(action, data) {
    const response = await fetch('/admin/' + action,{
      method:'POST',headers:{Authorization:'Bearer ' + token,'Content-Type':'application/json'},
      body:JSON.stringify(data),credentials:'omit',redirect:'error'
    });
    if (!response.ok) throw new Error(({
      401:'密钥无效',409:'这条反馈已被修改，请刷新后再试',429:'操作过于频繁，请稍后再试'
    })[response.status] || '暂时无法访问，请稍后重试');
    return response.json();
  }
  function card(item) {
    const node = document.createElement('article');
    node.innerHTML = '<div class="row"><strong></strong><small></small></div><small></small><p></p>' +
      '<label>给用户的回复<textarea rows="3" maxlength="2000"></textarea></label>' +
      '<div class="row"><select aria-label="处理状态"><option value="new">待处理</option>' +
      '<option value="active">处理中</option><option value="done">已完成</option></select>' +
      '<button class="primary">保存并同步</button><small role="status"></small></div>';
    const find = q => node.querySelector(q);
    find('strong').textContent = '#' + item.id + '　' + ({bug:'问题反馈',idea:'功能建议',other:'其他'})[item.kind];
    find('small').textContent = new Date(item.created*1000).toLocaleString();
    find('article > small').textContent = item.device;
    find('p').textContent = item.message;
    const reply = find('textarea'), state = find('select'), button = find('button'), status = find('button + small');
    reply.value = item.reply;
    state.value = item.state;
    reply.oninput = state.onchange = () => status.textContent = '未保存';
    button.onclick = async () => {
      button.disabled = state.disabled = reply.disabled = true;
      status.textContent = '保存中…';
      try {
        const saved = await call('save',{id:item.id,revision:item.revision,state:state.value,reply:reply.value});
        item.revision = saved.revision;
        status.textContent = '已同步';
      } catch(e) { status.textContent = e.message; }
      finally { button.disabled = state.disabled = reply.disabled = false; }
    };
    return node;
  }
  async function load(append) {
    if (loading) return;
    loading = true;
    el('notice').textContent = '读取中…';
    try {
      const result = await call('list',{before:append ? cursor : 0});
      if (!append) el('list').replaceChildren();
      for (const ticket of result.tickets) {
        el('list').append(card(ticket));
        cursor = ticket.id;
      }
      el('login').hidden = true;
      el('key').value = '';
      el('tools').hidden = false;
      el('more').hidden = !result.more;
      el('notice').textContent = el('list').children.length ? '最近提交的反馈排在最前' : '暂时没有反馈';
    } catch(e) { el('notice').textContent = e.message; }
    finally { loading = false; }
  }
  el('login').onsubmit = e => {
    e.preventDefault();
    if (!loading) { token = el('key').value.trim(); load(false); }
  };
  el('logout').onclick = () => location.reload();
  el('refresh').onclick = () => load(false);
  el('more').onclick = () => load(true);
}
dashboard();`;
