'use strict';

const Station = (() => {
  const key = 'webstation.local.v1.';
  const escapes = { '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' };
  const text = value => String(value ?? '').replace(/[&<>"']/g, character => escapes[character]);
  const icon = name => `<svg class="ico" aria-hidden="true"><use href="#icon-${name}"></use></svg>`;
  const page = document.body.dataset.page;
  const defaultWorkspace = 'lin';
  const localTestHost = location.protocol === 'file:' || ['localhost', '127.0.0.1', '[::1]'].includes(location.hostname);
  const isFixedTestAccount = name => localTestHost && (name === defaultWorkspace || name === 'momo');
  const initialAccounts = [
    { name: 'lin', role: 'admin', enabled: true, created: '2026-12-07', revision: 0 },
    { name: 'momo', role: 'member', enabled: true, created: '2026-12-08', revision: 0 },
    { name: 'qiao', role: 'member', enabled: false, created: '2026-12-08', revision: 0 },
  ];
  function get(name, fallback) {
    try {
      const raw = window.localStorage.getItem(key + name);
      return raw === null ? fallback : JSON.parse(raw);
    } catch { return fallback; }
  }
  function put(name, value) {
    try { window.localStorage.setItem(key + name, JSON.stringify(value)); return true; }
    catch { return false; }
  }
  function accounts() {
    const stored = get('accounts', null);
    if (!Array.isArray(stored)) return structuredClone(initialAccounts);
    // Make the local fixtures available to existing browser profiles without replacing their data.
    for (const preset of initialAccounts.filter(row => isFixedTestAccount(row.name))) {
      if (!stored.some(row => row.name === preset.name)) stored.push({ ...preset });
    }
    return stored;
  }
  const settings = () => get('site', { signup: true, origins: ['https://station.home.example.com'], audit: [] });
  function account() {
    const session = get('session', null);
    return accounts().find(record => session && record.name === session.name && record.enabled && (record.revision || 0) === session.revision) || null;
  }
  const user = account();
  const homeQuery = new URLSearchParams(location.search);
  // Older per-account public links remain a view of the administrator's public site.
  const visitorHome = page === 'home' && (!user || homeQuery.has('workspace') || homeQuery.get('view') === 'public');
  const publicEntry = ['login', 'register', 'setup', 'help', 'privacy'].includes(page);
  const isPublishingAccount = record => record?.name === defaultWorkspace && record.role === 'admin' && record.enabled;
  const canPublishCards = () => isPublishingAccount(account());
  const isPublishingWorkspace = name => name === defaultWorkspace && accounts().some(isPublishingAccount);
  const canManageSite = () => account()?.role === 'admin';
  const validSiteImage = value => typeof value === 'string' && /^data:image\/(?:png|jpeg|webp|gif);base64,[\da-z+/]+=*$/i.test(value);
  const avatarMaxBytes = 512 * 1024;
  function avatarSource(value) {
    if (typeof value !== 'string' || value.length > Math.ceil(avatarMaxBytes / 3) * 4 + 32) return '';
    return /^data:image\/(?:png|jpeg|webp);base64,[\da-z+/]+={0,2}$/i.test(value) ? value : '';
  }
  function renderAvatar(node, owner) {
    const initial = owner.name.charAt(0).toUpperCase();
    const source = avatarSource(owner.avatar);
    if (!source) { node.textContent = initial; return; }
    const image = document.createElement('img');
    image.alt = '';
    image.addEventListener('error', () => {
      if (node.firstChild === image) node.textContent = initial;
    }, { once: true });
    image.src = source;
    node.replaceChildren(image);
  }
  function applyUserAvatar(owner = user) {
    if (!owner || visitorHome) return;
    document.querySelectorAll('[data-user-avatar]').forEach(node => renderAvatar(node, owner));
  }
  function filingURL(value) {
    if (typeof value !== 'string' || !/^https?:\/\//i.test(value)) return '';
    try {
      const url = new URL(value);
      return !url.username && !url.password ? url.href : '';
    } catch { return ''; }
  }
  const visibilityKeys = Object.freeze(['logo', 'name', 'filings']);
  function normalizePresentation(input, personal = false) {
    const shortText = (value, max) => typeof value === 'string' ? value.trim().slice(0, max) : '';
    const seen = new Set();
    const backgrounds = (Array.isArray(input?.backgrounds) ? input.backgrounds : []).filter(image => {
      if (!image || typeof image.id !== 'string' || !/^[a-z0-9-]{1,64}$/.test(image.id) || seen.has(image.id) || !validSiteImage(image.data)) return false;
      seen.add(image.id);
      return true;
    }).slice(0, 8).map(image => ({ id: image.id, name: shortText(image.name, 100) || '背景图片', data: image.data }));
    const filings = Object.fromEntries(['icp', 'police'].map(key => {
      const label = shortText(input?.filings?.[key]?.label, 100);
      return [key, { label, url: label ? filingURL(input?.filings?.[key]?.url) : '' }];
    }));
    const visibility = Object.fromEntries(visibilityKeys.map(key => {
      const value = input?.visibility?.[key];
      return [key, typeof value === 'boolean' ? value : (personal ? null : true)];
    }));
    return {
      name: shortText(input?.name, 40) || (personal ? '' : 'webStation'), logo: validSiteImage(input?.logo) ? input.logo : '', filings, backgrounds, visibility,
      mode: ['random', 'rotation', 'fixed'].includes(input?.mode) ? input.mode : 'random',
      interval: Number.isInteger(input?.interval) && input.interval >= 5 && input.interval <= 120 ? input.interval : 15,
      fixedId: backgrounds.some(image => image.id === input?.fixedId) ? input.fixedId : (backgrounds[0]?.id || ''),
    };
  }
  const defaultPresentation = () => normalizePresentation(get('site.presentation', null));
  const personalPresentation = editor => normalizePresentation(get(`presentation.${editor.name}`, null), true);
  function editablePresentation() {
    const editor = account();
    return !editor || editor.role === 'admin' ? defaultPresentation() : personalPresentation(editor);
  }
  function presentation() {
    const defaults = defaultPresentation();
    const viewer = account();
    if (!viewer || viewer.role === 'admin' || visitorHome || publicEntry) return defaults;
    const personal = personalPresentation(viewer);
    const background = personal.backgrounds.length ? personal : defaults;
    const filings = Object.fromEntries(['icp', 'police'].map(key => [key, personal.filings[key].label ? personal.filings[key] : defaults.filings[key]]));
    const visibility = Object.fromEntries(visibilityKeys.map(key => [key, personal.visibility[key] ?? defaults.visibility[key]]));
    return {
      name: personal.name || defaults.name, logo: personal.logo || defaults.logo, filings, visibility,
      backgrounds: background.backgrounds, mode: background.mode, interval: background.interval, fixedId: background.fixedId,
    };
  }
  function savePresentation(value, owner) {
    const editor = account();
    if (!editor || editor.name !== owner || editor.role !== user?.role) return false;
    const personal = editor.role !== 'admin';
    return put(personal ? `presentation.${editor.name}` : 'site.presentation', normalizePresentation(value, personal));
  }
  const brand = '<a class="brand" href="index.html" data-site-brand></a>';
  function brandContents(name, logo, visibility = {}) {
    const hasImage = validSiteImage(logo);
    const logoHTML = visibility.logo === false ? '' : `<span class="brand-mark${hasImage ? ' uploaded' : ''}">${hasImage ? `<img src="${text(logo)}" alt="" width="35" height="35">` : icon('grid')}</span>`;
    const nameHTML = visibility.name === false ? '' : `<span class="brand-name">${text(name)}</span>`;
    return logoHTML + nameHTML;
  }
  const titlePrefix = document.title.replace(/\s*·\s*webStation$/u, '');
  function applySiteIdentity(config = presentation()) {
    document.querySelectorAll('[data-site-brand]').forEach(node => {
      const visibility = node.hasAttribute('data-home-brand') ? (config.visibility ?? {}) : {};
      node.innerHTML = brandContents(config.name, config.logo, visibility);
      node.hidden = visibility.logo === false && visibility.name === false;
      node.title = config.name;
      if (visibility.name === false && !node.hidden) node.setAttribute('aria-label', `${config.name} · 导航首页`);
      else node.removeAttribute('aria-label');
    });
    document.querySelectorAll('[data-site-name]').forEach(node => { node.textContent = config.name; });
    document.title = `${titlePrefix} · ${config.name}`;
    const favicon = document.head.querySelector('[data-site-favicon]');
    if (!config.logo) favicon?.remove();
    else {
      const link = favicon || document.createElement('link');
      link.rel = 'icon'; link.href = config.logo; link.dataset.siteFavicon = '';
      if (!favicon) document.head.append(link);
    }
    document.querySelectorAll('[data-site-filings]').forEach(footer => {
      const entries = config.visibility?.filings === false ? [] : Object.values(config.filings).filter(filing => filing.label);
      footer.innerHTML = entries.map(({ label, url }) => url ? `<a href="${text(url)}" target="_blank" rel="noopener noreferrer">${text(label)}</a>` : `<span>${text(label)}</span>`).join('');
      footer.hidden = !entries.length;
    });
  }
  const workspaceLinks = [['layout', '布局配置', 'grid'], ['data', '数据管理', 'list']];
  const settingsLinks = [['backup', '导入与导出', 'external'], ['account', '账号设置', 'user']];
  const siteConfigLink = ['site-config', '站点配置', 'sliders'];
  const adminLinks = [siteConfigLink, ['components', '组件库', 'grid'], ['admin', '站点管理', 'shield']];
  const labels = Object.fromEntries([...workspaceLinks, ...settingsLinks, ...adminLinks].map(([id, label]) => [id, label]));
  function buildNavigation() {
    const sidebar = document.getElementById('workspace-sidebar');
    if (!sidebar || !user) return;
    const render = entries => entries.map(([id, label, mark]) => `<a href="${id}.html"${page === id ? ' aria-current="page"' : ''}>${icon(mark)}${label}</a>`).join('');
    const isAdmin = user.role === 'admin';
    const userSettings = isAdmin ? settingsLinks : [siteConfigLink, ...settingsLinks];
    sidebar.innerHTML = `${brand}<div class="work-badge"><span class="avatar" data-user-avatar aria-hidden="true"></span><div><strong>个人工作区</strong><small>${text(user.name)}</small></div></div><p class="side-caption">工作区</p><nav class="side-nav" aria-label="工作区">${render(workspaceLinks)}</nav><p class="side-caption">设置</p><nav class="side-nav settings-nav" aria-label="工作区设置">${render(userSettings)}</nav>${isAdmin ? `<p class="side-caption">站点</p><nav class="side-nav" aria-label="站点设置">${render(adminLinks)}</nav>` : ''}<div class="side-bottom"><a href="index.html">${icon('back')} 返回导航首页</a></div>`;
    const bar = document.getElementById('workspace-header');
    const guestPreview = isPublishingAccount(user) && ['layout', 'data'].includes(page) ? '<a class="button subtle" href="index.html?view=public">查看访客页</a>' : '';
    bar.innerHTML = `<div class="crumb"><span>${isAdmin && adminLinks.some(([id]) => id === page) ? '站点' : '个人工作区'}</span><span aria-hidden="true">/</span><strong>${labels[page] || '站点管理'}</strong></div><div class="inline admin-bar-actions">${guestPreview}<a class="button subtle" href="index.html">${icon('monitor')} 查看导航</a></div>`;
  }
  if (['layout', 'data', 'site-config', 'backup', 'account', 'components', 'admin'].includes(page) && !user) {
    document.body.hidden = true;
    location.replace('login.html');
  } else if (['admin', 'components'].includes(page) && !canManageSite()) {
    document.body.hidden = true;
    location.replace('layout.html');
  } else {
    buildNavigation();
    applyUserAvatar();
    const publicHeader = document.getElementById('public-header');
    if (publicHeader) {
      publicHeader.innerHTML = `${brand}<nav class="inline public-links" aria-label="站点信息"><a href="index.html">${user ? '我的导航' : '导航首页'}</a><a href="help.html">帮助</a><a href="privacy.html">隐私</a></nav>`;
      document.body.classList.add('public-site-page');
      document.querySelector('main')?.insertAdjacentHTML('afterend', '<footer class="site-filings max-home" data-site-filings aria-label="站点备案" hidden></footer>');
    }
    applySiteIdentity();
  }
  return { page, text, icon, get, put, accounts, account, user, settings, defaultWorkspace, isFixedTestAccount, canPublishCards, isPublishingWorkspace, canManageSite, visitorHome, defaultPresentation, editablePresentation, presentation, savePresentation, applySiteIdentity, brandContents, validSiteImage, filingURL, avatarMaxBytes, avatarSource, renderAvatar, applyUserAvatar };
})();
