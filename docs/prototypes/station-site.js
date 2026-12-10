'use strict';

if (Station.user) {
  const form = document.getElementById('site-config-form');
  const owner = Station.user.name;
  const personal = !Station.canManageSite();
  const defaults = Station.defaultPresentation();
  const draft = Station.editablePresentation();
  const visibilityFields = { logo: 'showLogo', name: 'showName', filings: 'showFilings' };
  const input = name => form.elements.namedItem(name);
  const byId = id => document.getElementById(id);
  const MAX_BACKGROUNDS = 8;
  const MAX_BYTES = 1024 * 1024;
  const MIME = new Set(['image/png', 'image/jpeg', 'image/webp', 'image/gif']);
  const imageBytes = data => {
    const payload = data.slice(data.indexOf(',') + 1);
    return Math.floor(payload.length * 3 / 4) - (payload.endsWith('==') ? 2 : payload.endsWith('=') ? 1 : 0);
  };
  let logoRequest = 0;
  let pending = 0;
  function loading() {
    pending++;
    byId('save-site-config').disabled = true;
    byId('restore-personal-site').disabled = true;
    return () => {
      byId('save-site-config').disabled = --pending !== 0;
      byId('restore-personal-site').disabled = pending !== 0;
    };
  }
  function readImage(file, max) {
    if (file.size > max || file.size < 1 || !MIME.has(file.type)) return Promise.resolve(null);
    return new Promise(resolve => {
      const reader = new FileReader();
      reader.addEventListener('load', () => resolve(Station.validSiteImage(reader.result) ? reader.result : null));
      reader.addEventListener('error', () => resolve(null));
      reader.addEventListener('abort', () => resolve(null));
      reader.readAsDataURL(file);
    });
  }
  function readVisibility() {
    return Object.fromEntries(Object.entries(visibilityFields).map(([key, name]) => {
      const mode = input(name).value;
      return [key, mode === 'hide' ? false : (mode === 'inherit' ? null : true)];
    }));
  }
  function previewBrand() {
    const visibility = readVisibility();
    const preview = Station.brandContents(input('siteName').value.trim() || (personal ? defaults.name : 'webStation'), draft.logo || (personal ? defaults.logo : ''), {
      logo: visibility.logo ?? defaults.visibility.logo, name: visibility.name ?? defaults.visibility.name,
    });
    byId('site-brand-preview').innerHTML = preview || '<span class="small-note site-brand-hidden">导航页顶部不显示 Logo 和名称</span>';
    byId('remove-site-logo').disabled = !draft.logo;
  }
  function renderMode() {
    const inherit = personal && !draft.backgrounds.length;
    input('backgroundMode').value = inherit ? defaults.mode : draft.mode;
    byId('site-background-mode-options').disabled = inherit;
    const rotating = !inherit && draft.mode === 'rotation';
    const fixed = !inherit && draft.mode === 'fixed';
    byId('site-rotation-field').hidden = !rotating;
    input('rotationInterval').disabled = !rotating;
    input('rotationInterval').required = rotating;
    byId('site-fixed-field').hidden = !fixed;
    input('fixedBackground').disabled = !fixed || !draft.backgrounds.length;
  }
  function renderBackgrounds() {
    if (!draft.backgrounds.some(image => image.id === draft.fixedId)) draft.fixedId = draft.backgrounds[0]?.id || '';
    input('fixedBackground').innerHTML = draft.backgrounds.length ? draft.backgrounds.map(image => `<option value="${Station.text(image.id)}">${Station.text(image.name)}</option>`).join('') : '<option value="">请先添加图片</option>';
    input('fixedBackground').value = draft.fixedId;
    const fixed = draft.mode === 'fixed';
    const emptyMessage = personal ? '未添加个人图片，当前使用站点默认背景和展示模式。' : '未设置图片，导航页将使用默认背景。';
    byId('site-background-list').innerHTML = draft.backgrounds.length ? draft.backgrounds.map((image, index) => {
      const name = Station.text(image.name);
      const id = Station.text(image.id);
      return `<figure class="site-background-item" data-image-id="${id}"><img src="${Station.text(image.data)}" alt="${name}"><figcaption><span class="background-image-name" title="${name}">${index + 1}. ${name}</span>${fixed && image.id === draft.fixedId ? '<span class="pill">固定</span>' : ''}<div class="inline image-actions"><button class="button compact" type="button" data-image-action="up" aria-label="上移 ${name}"${index === 0 ? ' disabled' : ''}>上移</button><button class="button compact" type="button" data-image-action="down" aria-label="下移 ${name}"${index === draft.backgrounds.length - 1 ? ' disabled' : ''}>下移</button><button class="button compact danger" type="button" data-image-action="remove" aria-label="删除 ${name}">删除</button></div></figcaption></figure>`;
    }).join('') : `<p class="site-empty-background">${emptyMessage}</p>`;
    byId('site-background-limit').textContent = `已添加 ${draft.backgrounds.length} / ${MAX_BACKGROUNDS} 张 · 单张最大 1 MB，总计最大 2 MB。`;
    renderMode();
  }
  function error(message = '') {
    const target = byId('site-config-error');
    target.textContent = message;
    target.hidden = !message;
    if (message) target.scrollIntoView({ block: 'nearest' });
  }

  function renderForm() {
    input('siteName').value = draft.name;
    input('icpLabel').value = draft.filings.icp.label;
    input('icpUrl').value = draft.filings.icp.url;
    input('policeLabel').value = draft.filings.police.label;
    input('policeUrl').value = draft.filings.police.url;
    input('rotationInterval').value = draft.interval;
    for (const [key, name] of Object.entries(visibilityFields)) {
      const value = draft.visibility[key];
      input(name).value = value === null ? 'inherit' : (value ? 'show' : 'hide');
    }
    previewBrand();
    renderBackgrounds();
  }
  if (personal) {
    byId('site-config-description').textContent = '这些设置只应用于你自己的工作区。未设置的项目沿用管理员的站点默认值。';
    byId('site-identity-description').textContent = '站名留空或未上传 Logo 时，分别沿用站点默认值。';
    byId('site-filings-description').textContent = '两种备案号分别继承。填写个人备案号后，也可为该号码设置专属链接。';
    byId('site-background-description').textContent = '上传个人背景图后可选择展示模式；清空图片会重新使用站点背景。';
    byId('save-site-config').textContent = '保存个人配置';
    byId('remove-site-logo').textContent = '使用站点默认 Logo';
    byId('restore-personal-site').hidden = false;
    input('siteName').required = false;
    input('siteName').placeholder = defaults.name;
    input('icpLabel').placeholder = defaults.filings.icp.label;
    input('policeLabel').placeholder = defaults.filings.police.label;
  }
  for (const [key, name] of Object.entries(visibilityFields)) {
    input(name).innerHTML = (personal ? `<option value="inherit">跟随站点默认（${defaults.visibility[key] ? '显示' : '隐藏'}）</option>` : '')
      + '<option value="show">显示</option><option value="hide">隐藏</option>';
  }
  renderForm();

  byId('restore-personal-site').addEventListener('click', () => {
    if (!personal || pending) return;
    logoRequest++;
    Object.assign(draft, { name: '', logo: '', filings: { icp: { label: '', url: '' }, police: { label: '', url: '' } }, backgrounds: [], mode: 'random', interval: 15, fixedId: '' });
    draft.visibility = Object.fromEntries(Object.keys(visibilityFields).map(key => [key, null]));
    error();
    renderForm();
    notify('已恢复为站点默认，保存后生效。');
  });
  if (personal) for (const key of ['icp', 'police']) input(`${key}Label`).addEventListener('input', event => {
    if (!event.target.value.trim()) input(`${key}Url`).value = '';
  });

  input('siteName').addEventListener('input', previewBrand);
  byId('site-logo-upload').addEventListener('change', async event => {
    const current = ++logoRequest;
    const file = event.target.files[0];
    event.target.value = '';
    if (!file) return;
    const loaded = loading();
    try {
      const image = await readImage(file, MAX_BYTES / 2);
      if (current !== logoRequest) return;
      if (!image) { notify('请选择 512 KB 以内的 PNG、JPG、WebP 或 GIF 图片。'); return; }
      draft.logo = image;
      previewBrand();
    } finally { loaded(); }
  });
  byId('remove-site-logo').addEventListener('click', () => { logoRequest++; draft.logo = ''; previewBrand(); });
  form.addEventListener('change', event => {
    if (event.target.name === visibilityFields.logo || event.target.name === visibilityFields.name) previewBrand();
    if (event.target.name === 'backgroundMode' && event.target.checked) { draft.mode = event.target.value; renderBackgrounds(); }
    if (event.target.name === 'fixedBackground') { draft.fixedId = event.target.value; renderBackgrounds(); }
  });
  byId('site-background-upload').addEventListener('change', async event => {
    const control = event.target;
    const files = [...control.files];
    control.value = '';
    if (!files.length) return;
    const loaded = loading();
    control.disabled = true;
    let added = 0;
    try {
      for (const file of files) {
        if (draft.backgrounds.length >= MAX_BACKGROUNDS) break;
        const total = draft.backgrounds.reduce((sum, image) => sum + imageBytes(image.data), 0);
        const image = await readImage(file, Math.min(MAX_BYTES, 2 * MAX_BYTES - total));
        if (!image) continue;
        draft.backgrounds.push({ id: crypto.randomUUID(), name: file.name.slice(0, 100), data: image });
        added++;
      }
      renderBackgrounds();
      if (added < files.length) notify(`已添加 ${added} 张；部分文件格式不受支持或超出数量／容量限制。`);
    } finally { control.disabled = false; loaded(); }
  });
  byId('site-background-list').addEventListener('click', event => {
    const button = event.target.closest('[data-image-action]');
    if (!button) return;
    const id = button.closest('[data-image-id]').dataset.imageId;
    const index = draft.backgrounds.findIndex(image => image.id === id);
    if (index < 0) return;
    if (button.dataset.imageAction === 'remove') draft.backgrounds.splice(index, 1);
    else {
      const other = index + (button.dataset.imageAction === 'up' ? -1 : 1);
      if (!draft.backgrounds[other]) return;
      [draft.backgrounds[index], draft.backgrounds[other]] = [draft.backgrounds[other], draft.backgrounds[index]];
    }
    renderBackgrounds();
    if (button.dataset.imageAction !== 'remove') byId('site-background-list').querySelector(`[data-image-id="${id}"] [data-image-action="${button.dataset.imageAction}"]:not(:disabled)`)?.focus();
    else byId('site-background-upload').focus();
  });
  form.addEventListener('submit', event => {
    event.preventDefault();
    if (pending) return;
    error();
    const current = Station.account();
    if (current?.name !== owner || current.role !== Station.user.role) { error('当前账号已变更，请重新打开此页面。'); return; }
    const name = input('siteName').value.trim();
    if ((!personal && !name) || name.length > 40) { error('请填写 1–40 个字符的站点名称。'); input('siteName').focus(); return; }
    const filings = {};
    for (const key of ['icp', 'police']) {
      const label = input(`${key}Label`).value.trim();
      const url = input(`${key}Url`).value.trim();
      if (url && (!label || url.length > 2048 || !Station.filingURL(url))) {
        error('备案链接需填写对应的备案号，并使用 HTTP 或 HTTPS 地址。');
        input(`${key}Url`).focus();
        return;
      }
      filings[key] = { label, url };
    }
    const mode = draft.mode;
    const interval = Number(input('rotationInterval').value);
    if (!input('rotationInterval').disabled && (!Number.isInteger(interval) || interval < 5 || interval > 120)) { error('轮播间隔应为 5–120 秒。'); return; }
    const visibility = readVisibility();
    if (!Station.savePresentation({ ...draft, name, filings, mode, interval, visibility }, owner)) { error('无法保存，请检查浏览器存储空间。'); return; }
    Station.applySiteIdentity();
    notify(personal ? '个人配置已保存。' : '站点默认配置已保存。');
  });
}
