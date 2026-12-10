'use strict';

const readonlyUser = Station.user;
const usernamePattern = /^[a-z0-9_]{3,32}$/;
const LOCAL_TEST_PASSWORD = '123123';
const passwordOK = password => [...password].length >= 15 && [...password].length <= 128;
function reportForm(form, message = '') {
  const error = form.querySelector('[data-form-error]');
  if (!error) return;
  error.textContent = message;
  error.hidden = !message;
}
async function passwordHash(value, salt = [...crypto.getRandomValues(new Uint8Array(16))]) {
  const key = await crypto.subtle.importKey('raw', new TextEncoder().encode(value), 'PBKDF2', false, ['deriveBits']);
  const bytes = await crypto.subtle.deriveBits({ name: 'PBKDF2', salt: Uint8Array.from(salt), iterations: 210000, hash: 'SHA-256' }, key, 256);
  return { salt, digest: [...new Uint8Array(bytes)].map(byte => byte.toString(16).padStart(2, '0')).join('') };
}
async function matchesPassword(record, value) {
  if (record && Station.isFixedTestAccount(record.name)) return value === LOCAL_TEST_PASSWORD;
  if (!record?.password || !passwordOK(value)) return false;
  const candidate = await passwordHash(value, record.password.salt);
  return candidate.digest === record.password.digest;
}
function signIn(account) {
  if (!Station.put('session', { name: account.name, revision: account.revision || 0 })) return false;
  location.assign('index.html');
  return true;
}
function attachForm(form, callback) {
  form.addEventListener('submit', async event => {
    event.preventDefault();
    reportForm(form);
    const button = form.querySelector('[type=submit]');
    if (button.disabled) return;
    button.disabled = true;
    try { await callback(new FormData(form), form); }
    catch { reportForm(form, '暂时无法完成操作，请检查浏览器设置后重试。'); }
    finally { button.disabled = false; }
  });
}
function changeAccount(name, apply) {
  const accounts = Station.accounts();
  const record = accounts.find(row => row.name === name);
  if (!record) return null;
  apply(record);
  return Station.put('accounts', accounts) ? record : null;
}
async function readProfileAvatar(file) {
  if (!file.size || file.size > Station.avatarMaxBytes) throw new Error('请选择不超过 512 KiB 的头像图片。');
  const header = String.fromCharCode(...new Uint8Array(await file.slice(0, 12).arrayBuffer()));
  const type = /^\x89PNG\r\n\x1a\n/.test(header) ? 'image/png'
    : /^\xff\xd8\xff/.test(header) ? 'image/jpeg'
    : /^RIFF.{4}WEBP/s.test(header) ? 'image/webp' : '';
  if (!type) throw new Error('头像仅支持 PNG、JPEG 或 WebP 图片。');
  const source = await new Promise((resolve, reject) => {
    const reader = new FileReader();
    const fail = () => reject(new Error('无法读取头像图片，请重试。'));
    reader.addEventListener('load', () => {
      const data = Station.avatarSource(reader.result);
      if (data) resolve(data); else fail();
    }, { once: true });
    reader.addEventListener('error', fail, { once: true });
    reader.addEventListener('abort', fail, { once: true });
    reader.readAsDataURL(new Blob([file], { type }));
  });
  const image = new Image();
  image.src = source;
  try { await image.decode(); }
  catch { throw new Error('图片无法打开，请选择有效的头像图片。'); }
  return source;
}
function editProfileAvatar(form, owner) {
  const input = $('profile-avatar-file');
  const preview = $('profile-avatar-preview');
  const remove = $('remove-profile-avatar');
  const error = $('profile-avatar-error');
  const submit = form.querySelector('[type=submit]');
  let draft = Station.avatarSource(owner.avatar);
  let changed = false;
  let request = 0;
  const render = () => { Station.renderAvatar(preview, { name: owner.name, avatar: draft }); remove.hidden = !draft; };
  const report = (message = '') => {
    error.textContent = message;
    error.hidden = !message;
    if (message) input.setAttribute('aria-invalid', 'true');
    else input.removeAttribute('aria-invalid');
  };
  input.addEventListener('change', async () => {
    const file = input.files[0];
    if (!file) return;
    const current = ++request;
    submit.disabled = true;
    report();
    try {
      const source = await readProfileAvatar(file);
      if (current === request) { draft = source; changed = true; render(); }
    } catch (failure) {
      if (current === request) report(failure.message || '无法读取头像图片，请重试。');
    } finally {
      if (current === request) { input.value = ''; submit.disabled = false; }
    }
  });
  remove.addEventListener('click', () => {
    request++;
    input.value = '';
    submit.disabled = false;
    draft = '';
    changed = true;
    report(); render(); input.focus();
  });
  render();
  return {
    apply(record) {
      if (!changed) return;
      if (draft) record.avatar = draft;
      else delete record.avatar;
    },
    saved(record) {
      changed = false;
      draft = Station.avatarSource(record.avatar);
      report(); render(); Station.applyUserAvatar(record);
    },
  };
}
function appendAudit(site, message) {
  site.audit = [{ message, operator: readonlyUser.name, time: new Date().toISOString() }, ...site.audit].slice(0, 40);
  return Station.put('site', site);
}
function adminStatus() {
  const site = Station.settings();
  const button = $('signup-switch');
  button.setAttribute('aria-checked', site.signup);
  button.textContent = site.signup ? '已开放 · 暂停注册' : '已暂停 · 开放注册';
  button.classList.toggle('tint', site.signup);
  const accountList = Station.accounts();
  const admins = accountList.filter(row => row.role === 'admin' && row.enabled).length;
  const query = $('user-search').value.trim().toLowerCase();
  $('user-rows').innerHTML = accountList.filter(row => !query || row.name.includes(query)).map(row => {
    const protectedAccount = row.role === 'admin' && admins === 1 && row.enabled;
    const action = protectedAccount ? '<span class="small-note">最后一个站点管理员</span>' : `<div class="inline"><button class="button compact" type="button" data-account-action="revoke" data-name="${e(row.name)}">撤销会话</button><button class="button compact ${row.enabled ? 'danger' : ''}" type="button" data-account-action="toggle" data-name="${e(row.name)}">${row.enabled ? '停用' : '恢复'}</button></div>`;
    return `<tr><td><strong>${e(row.name)}</strong></td><td>${row.role === 'admin' ? '站点管理员' : '普通用户'}</td><td><span class="pill ${row.enabled ? '' : 'neutral'}">${row.enabled ? '正常' : '已停用'}</span></td><td>${e(row.created)}</td><td>${action}</td></tr>`;
  }).join('') || '<tr><td colspan="5">没有匹配的账号。</td></tr>';
  $('audit-rows').innerHTML = site.audit.length ? site.audit.map(row => `<li><strong>${e(row.message)}</strong><span>${e(row.operator)} · ${e(new Date(row.time).toLocaleString('zh-CN'))}</span></li>`).join('') : '<li>暂无操作记录。</li>';
}
if (Station.page === 'setup') {
  const form = $('setup-form');
  const initial = () => Station.accounts().find(row => row.name === Station.defaultWorkspace && row.role === 'admin' && row.enabled);
  function closeSetup() {
    form.hidden = true;
    $('setup-completed').hidden = false;
  }
  if (!initial() || Station.isFixedTestAccount(Station.defaultWorkspace) || initial().password) closeSetup();
  else {
    form.elements.username.value = initial().name;
    attachForm(form, async fields => {
      const admin = initial();
      if (!admin || admin.password) return closeSetup();
      const value = fields.get('password');
      if (!passwordOK(value) || value !== fields.get('confirm')) return reportForm(form, '请使用 15–128 个字符的密码，并确保两次输入一致。');
      const password = await passwordHash(value);
      if (initial()?.password) return closeSetup();
      const updated = changeAccount(admin.name, row => { row.password = password; });
      if (!updated || !signIn(updated)) reportForm(form, '无法保存管理员账号，请检查浏览器存储设置。');
    });
  }
} else if (Station.page === 'register') {
  const form = $('register-form');
  if (!Station.settings().signup) { reportForm(form, '当前暂停自助注册。'); form.querySelector('[type=submit]').disabled = true; }
  attachForm(form, async fields => {
    if (!Station.settings().signup) return reportForm(form, '当前暂停自助注册。');
    const name = fields.get('username').trim().toLowerCase();
    const value = fields.get('password');
    if (!usernamePattern.test(name)) return reportForm(form, '用户名格式不正确。');
    if (!passwordOK(value) || value !== fields.get('confirm')) return reportForm(form, '请使用 15–128 个字符的密码，并确保两次输入一致。');
    const accounts = Station.accounts();
    if (accounts.some(row => row.name === name)) return reportForm(form, '该用户名已被使用。');
    const record = { name, password: await passwordHash(value), role: 'member', enabled: true, revision: 0, created: new Date().toISOString().slice(0, 10) };
    if (!Station.put('accounts', [...accounts, record]) || !signIn(record)) reportForm(form, '无法保存账号，请检查浏览器存储设置。');
  });
} else if (Station.page === 'login') {
  const form = $('login-form');
  attachForm(form, async fields => {
    const name = fields.get('username').trim().toLowerCase();
    const record = Station.accounts().find(row => row.name === name && row.enabled);
    if (!await matchesPassword(record, fields.get('password'))) return reportForm(form, '用户名或密码不正确。');
    if (!signIn(record)) reportForm(form, '无法保存登录状态，请检查浏览器存储设置。');
  });
} else if (Station.page === 'account' && readonlyUser) {
  const form = $('profile-form');
  const avatar = editProfileAvatar(form, readonlyUser);
  form.elements.username.value = readonlyUser.name;
  form.elements.email.value = readonlyUser.email || '';
  form.elements.phone.value = readonlyUser.phone || '';
  $('sign-out').addEventListener('click', () => {
    if (Station.put('session', null)) location.assign('index.html');
    else notify('无法结束会话，请检查浏览器存储设置。');
  });
  attachForm(form, fields => {
    const email = fields.get('email').trim();
    const phone = fields.get('phone').trim();
    if (phone && (!/^\+?[\d ()-]+$/.test(phone) || !/^\d{7,15}$/.test(phone.replace(/\D/g, '')))) return reportForm(form, '请输入有效的手机号码，或保留为空。');
    if (Station.account()?.name !== readonlyUser.name) return reportForm(form, '登录状态已变化，请刷新后重试。');
    const updated = changeAccount(readonlyUser.name, row => { Object.assign(row, { email, phone }); avatar.apply(row); });
    if (!updated) return reportForm(form, '无法保存个人资料，请检查浏览器存储设置或释放空间。');
    avatar.saved(updated);
    notify('个人资料已保存。');
  });
  const passwordForm = $('password-form');
  if (Station.isFixedTestAccount(readonlyUser.name)) {
    passwordForm.hidden = true;
    $('fixed-password-note').hidden = false;
  } else {
    if (!readonlyUser.password) {
      $('current-password-field').hidden = true;
      passwordForm.elements.current.required = false;
    }
    attachForm(passwordForm, async fields => {
      const record = Station.account();
      if (record?.password && !await matchesPassword(record, fields.get('current'))) return reportForm(passwordForm, '当前密码不正确。');
      const value = fields.get('password');
      if (!passwordOK(value) || value !== fields.get('confirm')) return reportForm(passwordForm, '请检查密码长度及两次输入是否一致。');
      const password = await passwordHash(value);
      const updated = changeAccount(readonlyUser.name, row => { row.password = password; row.revision = (row.revision || 0) + 1; });
      if (!updated || !Station.put('session', { name: updated.name, revision: updated.revision })) return reportForm(passwordForm, '暂时无法保存密码。');
      passwordForm.reset();
      $('current-password-field').hidden = false;
      passwordForm.elements.current.required = true;
      notify('密码已保存。');
    });
  }
} else if (Station.page === 'admin' && readonlyUser?.role === 'admin') {
  const originForm = $('origin-form');
  originForm.elements.origins.value = Station.settings().origins.join('\n');
  adminStatus();
  $('user-search').addEventListener('input', adminStatus);
  $('signup-switch').addEventListener('click', () => {
    const site = Station.settings();
    site.signup = !site.signup;
    if (appendAudit(site, site.signup ? '开放注册' : '暂停注册')) adminStatus();
    else notify('无法保存站点设置。');
  });
  attachForm(originForm, fields => {
    const lines = fields.get('origins').split(/\r?\n/).map(line => line.trim()).filter(Boolean);
    const origins = [];
    for (const line of lines) {
      if (!validURL(line)) return reportForm(originForm, '入口必须是 HTTP 或 HTTPS 来源。');
      const url = new URL(line);
      if (url.pathname !== '/' || url.search || url.hash) return reportForm(originForm, '入口不能带路径、参数或定位符。');
      origins.push(url.origin);
    }
    const site = Station.settings();
    site.origins = [...new Set(origins)];
    if (!appendAudit(site, '更新内网入口')) return reportForm(originForm, '无法保存内网入口。');
    originForm.elements.origins.value = site.origins.join('\n');
    adminStatus();
    notify('内网入口已保存。');
  });
  document.addEventListener('click', event => {
    const button = event.target.closest('[data-account-action]');
    if (!button) return;
    const { accountAction, name } = button.dataset;
    const list = Station.accounts();
    const record = list.find(row => row.name === name);
    if (!record || (record.enabled && record.role === 'admin' && list.filter(row => row.role === 'admin' && row.enabled).length === 1)) return;
    const message = accountAction === 'revoke' ? '撤销会话' : record.enabled ? '停用账号' : '恢复账号';
    showDialog(`<h2 id="dialog-title">${message}</h2><p>确认对 ${e(name)} 执行此操作？</p><div class="dialog-actions">${cancelButton}<button type="button" class="button primary" data-admin-confirm>确认</button></div>`);
    dialog.querySelector('[data-admin-confirm]').addEventListener('click', () => {
      if (accountAction !== 'revoke') record.enabled = !record.enabled;
      record.revision = (record.revision || 0) + 1;
      if (!Station.put('accounts', list)) return notify('无法保存账号状态。');
      appendAudit(Station.settings(), `${message} ${record.name}`);
      closeDialog();
      adminStatus();
      notify('操作已完成。');
    });
  });
}
