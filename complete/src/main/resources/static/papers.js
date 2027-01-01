const $ = selector => document.querySelector(selector);
const query = $('#query');
const keywords = $('#keywords');
const useModel = $('#useModel');
const dialog = $('dialog');
let view = 'search';
let modelAvailable = false;
let library = [];
let selected = '';
let activePage;
let currentPaper;
let citation;
let readingText = false;
let pageRequest = 0;
let busy = false;

function notice(message, error = false) {
  $('#status').textContent = message;
  $('#status').classList.toggle('error', error);
}

async function request(path, options) {
  const res = await account.request('/api/papers' + path, { cache: 'no-store', ...options });
  if (res.status === 204) return;
  if (res.status === 413) throw new Error('PDF 不能超过 12 MB。');
  const data = await res.json().catch(() => null);
  if (!res.ok || data === null) {
    const error = new Error(data?.message || '操作失败，请检查文件或服务后重试。');
    error.status = res.status;
    throw error;
  }
  return data;
}

async function run(message, task) {
  if (busy) return;
  busy = true;
  $('#recover').hidden = true;
  document.body.classList.remove('open');
  const buttons = document.querySelectorAll('button:not(dialog button)');
  buttons.forEach(b => b.disabled = true);
  query.readOnly = keywords.readOnly = useModel.disabled = true;
  notice(message);
  try {
    await task();
  } catch (e) {
    const retry = view === 'ask' && useModel.checked && [502, 503, 504].includes(e.status);
    $('#recover').hidden = !retry;
    const message = e instanceof TypeError ? '连接失败，请确认本地服务已启动。' : e.message;
    notice((e.status ? 'HTTP ' + e.status + ' · ' : '') + message, true);
  } finally {
    buttons.forEach(b => b.disabled = false);
    query.readOnly = keywords.readOnly = useModel.disabled = false;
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
  $('#remove').hidden = !id;
  $('#scope').textContent = library.find(p => p.id === id)?.fileName || '全部论文';
  for (const btn of document.querySelectorAll('nav button')) {
    btn.setAttribute('aria-current', String(btn.dataset.id === id));
  }
  resetView();
}

function resetView() {
  $('#workspace').scrollTop = 0;
  $('#results').replaceChildren();
  $('#start').hidden = view === 'history';
  $('#controls').hidden = view === 'history';
  $('#options').hidden = view !== 'ask';
  const asking = view === 'ask';
  for (const button of document.querySelectorAll('[data-view]')) {
    button.setAttribute('aria-pressed', String(button.dataset.view === view));
  }
  query.placeholder = asking ? '输入你想核实的问题' : '输入问题或原文关键词';
  query.setAttribute('aria-label', asking ? '论文问题' : '检索问题');
  $('#send').textContent = asking ? '提问' : '检索';
  $('#start h1').textContent = asking ? '带着问题读论文' : '从论文中找到原文';
  $('#first').hidden = !!library.length;
  $('#guide').textContent = library.length
    ? (asking ? '先选论文再提问。回答下方的引文可以打开对应的 PDF 文件页。'
      : '使用与原文相同语言的关键词，点击结果可查看 PDF 对应页。')
    : '导入带文字层的 PDF，单篇最多 12 MB、200 页。';
  notice(library.length ? (asking ? '未填检索词时，系统会直接检索你的问题。'
    : '本地关键词检索 · 仅展示原文，不调用模型') : '文件保存在本机，请只导入可信论文。');
}

function policy() {
  $('#ai').hidden = !modelAvailable;
  $('#policy').textContent = useModel.checked
    ? '提问会将问题和最多 3 段原文发送到已配置的模型服务，可能产生费用。'
    : (modelAvailable ? '当前仅在本机摘录原文。' : '本地摘录模式 · 无需密钥，不会调用模型。');
}
useModel.onchange = () => {
  $('#recover').hidden = true;
  policy();
};

$('#recover').onclick = () => {
  useModel.checked = false;
  policy();
  $('#recover').hidden = true;
  notice('已切换到本地摘录。检查问题后点“提问”，不会请求模型。');
  query.focus();
};

for (const button of document.querySelectorAll('[data-view]')) {
  button.onclick = () => run('', async () => {
    view = button.dataset.view;
    resetView();
    if (view === 'history') await loadHistory();
    else query.focus();
  });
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
      if (selected !== paper.id) keywords.value = '';
      scope(paper.id);
      if (view === 'history') await loadHistory();
      if (view === 'search' && query.value.trim()) await lookup();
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
    query.value = keywords.value = '';
    if (view === 'history') view = 'ask';
    await refresh();
    notice((result.duplicate ? '已在论文库，未重复导入' : '导入完成') + ' · ' +
      result.paper.fileName + ' · ' + result.paper.pageCount + ' 页');
    query.focus();
  });
};

$('#remove').onclick = () => {
  const paper = library.find(p => p.id === selected);
  if (!paper || !confirm('删除论文库中的「' + paper.fileName +
      '」及其索引和全部论文问答记录？此操作无法撤销。电脑上的源文件会保留。')) return;
  run('正在删除…', async () => {
    await request('/' + paper.id, {method: 'DELETE'});
    query.value = keywords.value = '';
    view = 'search';
    clearResult();
    await refresh();
    notice('已从论文库删除 ' + paper.fileName + ' 及其问答记录。');
  });
};

function clearResult() {
  $('#results').replaceChildren();
  $('#start').hidden = true;
  $('#workspace').scrollTop = 0;
}

function citationButton(id, name, page, excerpt) {
  const btn = node('button', '', 'hit');
  const meta = node('span', '', 'meta');
  meta.append(node('b', name), node('span', '第 ' + page + ' 页 ↗'));
  btn.append(meta, excerpt);
  btn.onclick = () => {
    currentPaper = library.find(p => p.id === id);
    if (!currentPaper) return notice('论文库已更新，请刷新页面后重试。', true);
    citation = {page, quote: excerpt.textContent.replace(/^…|…$/g, '').trim()};
    readingText = false;
    dialog.showModal();
    showPage(page);
  };
  return btn;
}

async function lookup() {
  const params = new URLSearchParams({ q: query.value.trim() });
  if (selected) params.set('paperId', selected);
  clearResult();
  const rows = await request('/search?' + params);
  notice(rows.length ? '显示 ' + rows.length + ' 条原文 · 点击片段查看 PDF 文件页'
    : '没有找到相关原文。请尝试论文中的关键词，或切换到全部论文。');
  for (const hit of rows) {
    const excerpt = node('span', '', 'excerpt');
    const end = hit.offset + hit.span;
    excerpt.append(hit.snippet.slice(0, hit.offset), node('mark', hit.snippet.slice(hit.offset, end)),
      hit.snippet.slice(end));
    $('#results').append(citationButton(hit.id, hit.fileName, hit.page, excerpt));
  }
}

function exportNote(entry) {
  const c = entry.citation;
  const lines = [entry.question, '', '记录时间　' + new Date(entry.createdAt).toLocaleString('zh-CN'),
    '检索词　' + (entry.keywords || entry.question), '模式　' + (entry.mode === 'model' ? '模型回答' : '本地摘录')];
  if (entry.mode === 'model') lines.push('', '回答', entry.answer);
  lines.push('', '原文', c.excerpt, '', c.fileName + ' · PDF 文件第 ' + c.page + ' 页',
    '文件 SHA-256　' + c.paperId, location.origin + '/api/papers/' + c.paperId + '/pdf#page=' + c.page);
  const blob = new Blob(['\uFEFF' + lines.join('\r\n')], {type: 'text/plain;charset=utf-8'});
  const a = document.createElement('a');
  a.href = URL.createObjectURL(blob);
  a.download = '研读-' + c.paperId.slice(0, 8) + '-' + entry.createdAt + '.txt';
  a.click();
  setTimeout(() => URL.revokeObjectURL(a.href), 1000);
}

function display(entry) {
  const card = node('article', '', 'entry');
  const model = entry.mode === 'model';
  const info = [model ? '模型回答' : '本地摘录', new Date(entry.createdAt).toLocaleString('zh-CN')];
  if (entry.keywords) info.push('检索词　' + entry.keywords);
  const bar = node('div', '', 'recordTools');
  const save = node('button', '导出笔记', 'export');
  save.onclick = () => exportNote(entry);
  bar.append(node('small', info.join('　·　')), save);
  card.append(bar, node('h3', entry.question));
  if (model) card.append(node('p', entry.answer));
  const c = entry.citation;
  card.append(citationButton(c.paperId, c.fileName, c.page, node('span', c.excerpt, 'excerpt')));
  $('#results').append(card);
}

function postQuestion(path) {
  const data = {question: query.value.trim(), keywords: keywords.value.trim(),
    paperId: selected || null, useModel: path === '/ask' && useModel.checked};
  return request(path, {method: 'POST', headers: {'Content-Type': 'application/json'},
    body: JSON.stringify(data)});
}

$('#preview').onclick = () => {
  if (!$('#paperForm').reportValidity()) return;
  run('正在本地筛选原文…', async () => {
    clearResult();
    const {passages, characters} = await postQuestion('/evidence');
    if (!passages.length) {
      notice('证据不足。请核对论文范围、检索词或问题中的计量单位。', true);
      return;
    }
    notice('本地预览 · ' + passages.length + ' 段，共 ' + characters +
      ' 个 UTF-16 单元。未调用模型，未写入记录。提问时会重新检索。');
    passages.forEach((c, i) => {
      const label = '片段 ' + (i + 1) + '　' + c.fileName;
      $('#results').append(citationButton(c.paperId, label, c.page, node('span', c.excerpt, 'excerpt')));
    });
  });
};

for (const input of [keywords, query]) {
  input.addEventListener('input', () => {
    if (view === 'ask' && !busy) {
      clearResult();
      $('#recover').hidden = true;
      notice('可先预览证据，确认相关后再提问。');
    }
  });
}

async function ask() {
  clearResult();
  const result = await postQuestion('/ask');
  notice(result.message, result.status === 'insufficient');
  if (result.entry) display(result.entry);
}

async function loadHistory() {
  clearResult();
  const entries = await request('/answers' + (selected ? '?paperId=' + selected : ''));
  notice(entries.length ? '最近 ' + entries.length + ' 条 · 最多显示 20 条，点击引文即可核对原页。'
    : '这里还没有记录。到“论文问答”提问，有引用的回答会自动保存在本机。');
  entries.forEach(display);
}

$('form').onsubmit = e => {
  e.preventDefault();
  if (view === 'ask') run(useModel.checked ? '正在查找证据并请求模型…' : '正在摘录原文…', ask);
  else if (view === 'search') run('正在检索…', lookup);
};

async function showPage(page) {
  const requestId = ++pageRequest;
  activePage = page;
  const base = '/api/papers/' + currentPaper.id;
  $('#original').href = base + '/pdf#page=' + page;
  $('#location').textContent = currentPaper.fileName;
  $('#position').textContent = '第 ' + page + ' / ' + currentPaper.pageCount + ' 页';
  $('#prev').disabled = page === 1;
  $('#next').disabled = page === currentPaper.pageCount;
  const img = $('.sheet img');
  const info = $('.sheet p');
  const text = $('#pageText');
  $('#toggleText').textContent = readingText ? '看原页' : '本页文字';
  $('#toggleText').setAttribute('aria-pressed', String(readingText));
  text.hidden = true;
  text.replaceChildren();
  img.hidden = true;
  info.hidden = false;
  if (readingText) {
    info.textContent = '正在加载本页文字…';
    try {
      const data = await request('/' + currentPaper.id + '/pages/' + page + '/text');
      if (requestId !== pageRequest) return;
      if (!data.text) {
        info.textContent = '本页没有提取到文字，请切回原页。';
        return;
      }
      const quote = citation.page === page ? citation.quote : '';
      const pos = quote ? data.text.indexOf(quote) : -1;
      if (pos >= 0) {
        text.append(data.text.slice(0, pos), node('mark', quote), data.text.slice(pos + quote.length));
      } else {
        text.textContent = data.text;
      }
      text.hidden = false;
      info.hidden = true;
      $('.sheet').scrollTop = 0;
      text.querySelector('mark')?.scrollIntoView({block: 'center'});
    } catch (error) {
      if (requestId === pageRequest) info.textContent = '文字加载失败，请重新打开原页。';
    }
    return;
  }
  info.textContent = '正在加载原页…';
  img.onload = () => {
    if (requestId !== pageRequest) return;
    info.hidden = true;
    img.hidden = false;
    $('.sheet').scrollTop = 0;
  };
  img.onerror = () => {
    if (requestId === pageRequest) info.textContent = '预览失败，请点击上方“打开 PDF”核对原页。';
  };
  img.src = base + '/pages/' + page;
}
$('#toggleText').onclick = () => {
  readingText = !readingText;
  showPage(activePage);
};
dialog.onclose = () => {
  pageRequest++;
  $('#pageText').replaceChildren();
};
$('#prev').onclick = () => showPage(activePage - 1);
$('#next').onclick = () => showPage(activePage + 1);
$('#close').onclick = () => dialog.close();
run('正在打开论文库…', async () => {
  const mode = await account.request('/api/chat/mode', {cache: 'no-store'})
    .then(res => res.json()).catch(() => null);
  modelAvailable = mode?.ai === true;
  useModel.checked = false;
  policy();
  await refresh();
});
