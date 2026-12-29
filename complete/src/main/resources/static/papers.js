const $ = selector => document.querySelector(selector);
const query = $('#query');
const dialog = $('dialog');
let library = [];
let selected = '';
let activePage;
let currentPaper;
let busy = false;

function notice(message, error = false) {
  $('#status').textContent = message;
  $('#status').classList.toggle('error', error);
}

async function request(path, options) {
  const res = await fetch('/api/papers' + path, { cache: 'no-store', ...options });
  if (res.status === 413) throw new Error('PDF 不能超过 12 MB。');
  const data = await res.json().catch(() => null);
  if (!res.ok || data === null) throw new Error(data?.message || '操作失败，请检查文件或服务后重试。');
  return data;
}

async function run(message, task) {
  if (busy) return;
  busy = true;
  document.body.classList.remove('open');
  const buttons = document.querySelectorAll('button:not(dialog button)');
  buttons.forEach(b => b.disabled = true);
  query.readOnly = true;
  notice(message);
  try {
    await task();
  } catch (e) {
    notice(e instanceof TypeError ? '连接失败，请确认本地服务已启动。' : e.message, true);
  } finally {
    buttons.forEach(b => b.disabled = false);
    query.readOnly = false;
    busy = false;
  }
}

function node(tag, text, style) {
  const el = document.createElement(tag);
  el.textContent = text;
  if (style) el.className = style;
  return el;
}

function scope(id) {
  selected = id;
  $('#scope').textContent = library.find(p => p.id === id)?.fileName || '全部论文';
  for (const btn of document.querySelectorAll('nav button')) {
    btn.setAttribute('aria-current', String(btn.dataset.id === id));
  }
  $('#results').replaceChildren();
  $('#start').hidden = false;
  $('#first').hidden = !!library.length;
  $('#guide').textContent = library.length
    ? '使用与原文相同语言的关键词，点击结果可查看 PDF 对应页。'
    : '导入带文字层的 PDF，单篇最多 12 MB、200 页。';
  notice(library.length ? '本地关键词检索 · 仅展示原文，不调用模型' : '文件保存在本机，请只导入可信论文。');
}

async function refresh() {
  library = await request('');
  const nav = $('nav');
  nav.replaceChildren();
  for (const paper of [{id: '', fileName: '全部论文'}, ...library]) {
    const btn = document.createElement('button');
    btn.dataset.id = paper.id;
    btn.title = paper.fileName;
    btn.append(node('span', paper.fileName), node('small', paper.id ? paper.pageCount + ' 页' : library.length + ' 篇'));
    btn.onclick = () => run('', async () => {
      scope(paper.id);
      if (query.value.trim()) await lookup();
    });
    nav.append(btn);
  }
  scope('');
}

$('#menu').onclick = () => document.body.classList.toggle('open');
$('main').addEventListener('click', e => {
  if (e.target !== $('#menu')) document.body.classList.remove('open');
});
for (const id of ['#first', '#new', '#mobileUpload']) {
  $(id).onclick = () => $('#file').click();
}
$('#file').onchange = () => {
  const file = $('#file').files[0];
  $('#file').value = '';
  if (!file) return;
  run('正在提取文字并建立索引…', async () => {
    if (file.size > 12 * 1024 * 1024) throw new Error('PDF 不能超过 12 MB。');
    const body = new FormData();
    body.append('file', file);
    const result = await request('', {method: 'POST', body});
    query.value = '';
    await refresh();
    notice((result.duplicate ? '已在论文库，未重复导入' : '导入完成') + ' · ' +
      result.paper.fileName + ' · ' + result.paper.pageCount + ' 页');
    query.focus();
  });
};

async function lookup() {
  const params = new URLSearchParams({ q: query.value.trim() });
  if (selected) params.set('paperId', selected);
  $('#results').replaceChildren();
  $('#start').hidden = true;
  const rows = await request('/search?' + params);
  notice(rows.length ? '显示 ' + rows.length + ' 条原文 · 点击片段查看 PDF 文件页'
    : '没有找到相关原文。请尝试论文中的关键词，或切换到全部论文。');
  for (const hit of rows) {
    const btn = node('button', '', 'hit');
    const meta = node('span', '', 'meta');
    meta.append(node('b', hit.fileName), node('span', '第 ' + hit.page + ' 页 ↗'));
    const excerpt = node('span', '', 'excerpt');
    const end = hit.offset + hit.span;
    excerpt.append(hit.snippet.slice(0, hit.offset), node('mark', hit.snippet.slice(hit.offset, end)),
      hit.snippet.slice(end));
    btn.append(meta, excerpt);
    btn.onclick = () => {
      currentPaper = library.find(p => p.id === hit.id);
      if (!currentPaper) return notice('论文库已更新，请刷新页面后重试。', true);
      dialog.showModal();
      showPage(hit.page);
    };
    $('#results').append(btn);
  }
}

$('form').onsubmit = e => {
  e.preventDefault();
  run('正在检索…', lookup);
};

function showPage(page) {
  activePage = page;
  const base = '/api/papers/' + currentPaper.id;
  $('#original').href = base + '/pdf#page=' + page;
  $('#location').textContent = currentPaper.fileName;
  $('#position').textContent = '第 ' + page + ' / ' + currentPaper.pageCount + ' 页';
  $('#prev').disabled = page === 1;
  $('#next').disabled = page === currentPaper.pageCount;
  const img = $('.sheet img');
  const info = $('.sheet p');
  img.hidden = true;
  info.hidden = false;
  info.textContent = '正在加载原页…';
  img.onload = () => {
    info.hidden = true;
    img.hidden = false;
    $('.sheet').scrollTop = 0;
  };
  img.onerror = () => info.textContent = '预览失败，请点击上方“打开 PDF”核对原页。';
  img.src = base + '/pages/' + page;
}
$('#prev').onclick = () => showPage(activePage - 1);
$('#next').onclick = () => showPage(activePage + 1);
$('#close').onclick = () => dialog.close();
run('正在打开论文库…', refresh);
