const account = (() => {
  const login = '/login.html' + (location.pathname === '/papers.html' ? '?papers' : '');
  let leaving = false;
  function leave() {
    leaving = true;
    document.body.hidden = true;
    location.replace(login);
  }
  window.addEventListener('storage', e => {
    if (e.key === 'reader-session-change') leave();
  });
  window.addEventListener('pageshow', e => { if (e.persisted) leave(); });
  window.addEventListener('pagehide', () => { document.body.hidden = true; });
  async function checked(url, options) {
    const r = await fetch(url, {cache:'no-store', ...options});
    if (r.status === 401 || r.status === 403) {
      leave();
      throw new Error('请重新登录。');
    }
    return r;
  }
  const ready = (async () => {
    const {username} = await (await checked('/api/auth/me')).json();
    const {token} = await (await checked('/api/auth/csrf')).json();
    document.querySelector('#username').textContent = username;
    document.body.hidden = false;
    return token;
  })();
  document.querySelector('#logout').onclick = async () => {
    try {
      const r = await request('/api/auth/logout',{method:'POST'});
      if (!r.ok) throw new Error();
      localStorage.setItem('reader-session-change', crypto.randomUUID());
      leave();
    } catch { alert('请刷新页面确认登录状态。'); }
  };
  async function request(url, options = {}) {
    const token = await ready;
    return checked(url, {...options,headers:{...options.headers,'X-CSRF-TOKEN':token}});
  }
  ready.catch(() => { if (!leaving) document.body.hidden = false; });
  return {request};
})();
