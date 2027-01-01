const $ = s => document.querySelector(s);
let register = false;
const destination = location.search === '?papers' ? '/papers.html' : '/';
fetch('/api/auth/me',{cache:'no-store'}).then(r => {
  if (r.ok) location.replace(destination);
}).catch(() => {});
$('#switch').onclick = () => {
  register = !register;
  $('h1').textContent = register ? '创建本机账号' : '登录研读';
  $('#intro').textContent = register ? '注册后自动登录，用户名不区分大小写。' : '继续查看你的对话和论文。';
  $('#submit').textContent = register ? '注册并登录' : '登录';
  $('#switch').textContent = register ? '已有账号？返回登录' : '没有账号？立即注册';
  $('#rule').hidden = !register;
  $('#password').autocomplete = register ? 'new-password' : 'current-password';
  $('#password').value = $('#error').textContent = '';
  $('#username').focus();
};
$('form').onsubmit = async e => {
  e.preventDefault();
  $('#submit').disabled = $('#switch').disabled = true;
  $('#error').textContent = '';
  try {
    const {token} = await (await fetch('/api/auth/csrf',{cache:'no-store'})).json();
    const response = await fetch('/api/auth/' + (register ? 'register' : 'login'), {
      method:'POST', headers:{'Content-Type':'application/json','X-CSRF-TOKEN':token},
      body:JSON.stringify({username:$('#username').value,password:$('#password').value})
    });
    if (!response.ok) {
      const data = await response.json().catch(() => null);
      $('#error').textContent = data?.message || '登录状态已变化，请刷新后重试。';
      return;
    }
    localStorage.setItem('reader-session-change', crypto.randomUUID());
    location.replace(destination);
  } catch {
    $('#error').textContent = '连接失败，请确认本机服务已启动。';
  } finally {
    $('#submit').disabled = $('#switch').disabled = false;
  }
};
