const $ = selector => document.querySelector(selector);
const input = $('textarea');
const page = 20;
let active = null;
let oldest = null;
let busy = false;
let ready = false;

async function api(path, options) {
  const response = await account.request('/api/' + path, { cache: 'no-store', ...options });
  if (!response.ok) {
    const errors = {
      400: '请检查消息内容，长度不能超过 4000 个字符。',
      404: '找不到这条对话，可能已在其他窗口删除。请新建对话。',
      502: '模型暂时不可用，请检查配置后重试。',
      504: '模型响应超时，本轮没有保存，请重试。'
    };
    throw new Error(errors[response.status] || '请求失败，请检查服务。');
  }
  return response.status === 204 ? null : response.json();
}

function refreshSend() {
  $('#send').disabled = busy || !ready || !input.value.trim();
}

// Serialize view changes so a slow response cannot land in another conversation.
async function run(action) {
  if (busy) return;
  busy = true;
  $('#notice').textContent = '';
  input.readOnly = true;
  refreshSend();
  try {
    await action();
  } catch (error) {
    $('#notice').textContent = error instanceof TypeError
      ? '连接失败，请确认后端已启动，再刷新页面。' : error.message;
  } finally {
    busy = false;
    input.readOnly = false;
    $('#send').textContent = '发送 ↑';
    refreshSend();
  }
}

function element(tag, text) {
  const node = document.createElement(tag);
  node.textContent = text;
  return node;
}

function turn(question, answer) {
  const item = document.createElement('article');
  const q = element('p', question);
  q.className = 'question';
  item.append(q, element('p', answer));
  return item;
}

function select(id, title) {
  active = id;
  $('#title').textContent = title;
  $('#intro').hidden = !!id;
  $('#delete').hidden = !id;
  document.body.classList.remove('open');
  for (const item of document.querySelectorAll('nav button')) {
    item.setAttribute('aria-current', String(item.dataset.id === id));
  }
}

async function list(append = false) {
  const nav = $('nav');
  const offset = append ? nav.childElementCount : 0;
  const rows = await api('conversations?limit=' + (page + 1) + '&offset=' + offset);
  if (!append) nav.replaceChildren();
  if (!offset && !rows.length) nav.append(element('p', '还没有对话'));
  $('#more').hidden = rows.length <= page;
  for (const row of rows.slice(0, page)) {
    const button = element('button', row.title);
    button.dataset.id = row.id;
    button.title = row.title;
    button.setAttribute('aria-current', String(row.id === active));
    button.onclick = () => run(() => load(row));
    nav.append(button);
  }
}

async function load(row) {
  const id = row ? row.id : active;
  const query = '?limit=' + (page + 1) + (row ? '' : '&before=' + oldest);
  const rows = await api('conversations/' + id + '/turns' + query);
  const scroll = $('#scroll');
  const height = scroll.scrollHeight;
  if (row) {
    select(row.id, row.title);
    $('#turns').replaceChildren();
    input.value = '';
  }
  $('#older').hidden = rows.length <= page;
  for (const item of rows.slice(0, page)) {
    $('#turns').prepend(turn(item.question, item.answer));
    oldest = item.id;
  }
  scroll.scrollTop = row ? scroll.scrollHeight : scroll.scrollHeight - height;
}

function reset() {
  select(null, '新对话');
  $('#turns').replaceChildren();
  $('#older').hidden = true;
  input.value = '';
  input.focus();
}

$('#menu').onclick = () => document.body.classList.toggle('open');
$('main').addEventListener('click', event => {
  if (event.target !== $('#menu')) document.body.classList.remove('open');
});
$('#more').onclick = () => run(() => list(true));
$('#older').onclick = () => run(() => load());
$('#new').onclick = () => run(reset);
$('#delete').onclick = () => run(async () => {
  if (!confirm('确定删除整条对话及其全部问答吗？删除后无法恢复。')) return;
  await api('conversations/' + active, { method: 'DELETE' });
  reset();
  await list();
});
for (const sample of document.querySelectorAll('#samples button')) {
  sample.onclick = () => {
    if (busy) return;
    input.value = sample.textContent;
    refreshSend();
    input.focus();
  };
}
input.oninput = refreshSend;
input.onkeydown = event => {
  if (event.key === 'Enter' && !event.shiftKey && !event.isComposing) {
    event.preventDefault();
    $('form').requestSubmit();
  }
};
$('form').onsubmit = event => {
  event.preventDefault();
  const message = input.value.trim();
  if (!ready || !message) return;
  run(async () => {
    $('#send').textContent = '发送中…';
    const result = await api('chat', {
      method: 'POST', headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ message, conversationId: active })
    });
    if (!active) select(result.conversationId, Array.from(message).slice(0, 40).join(''));
    $('#turns').append(turn(message, result.answer));
    input.value = '';
    $('#scroll').scrollTop = $('#scroll').scrollHeight;
    await list();
    input.focus();
  });
};

run(async () => {
  const mode = await api('chat/mode');
  $('#mode').textContent = mode.ai ? '已配置模型' : '本地回显';
  $('#hint').textContent = mode.ai
    ? '消息将发送给已配置模型，调用可能产生费用。'
    : '当前只回显你输入的内容。试发一条消息，刷新后从历史记录找回它。';
  ready = true;
  await list();
});
