'use strict';

function backupData() {
  const { columns, cards, published } = state;
  return { version: 5, columns, cards, published };
}
function exportWorkspace() {
  const blob = new Blob([JSON.stringify(backupData(), null, 2)], { type: 'application/json' });
  const url = URL.createObjectURL(blob);
  const link = Object.assign(document.createElement('a'), { href: url, download: 'webstation-config.json' });
  document.body.append(link);
  link.click();
  link.remove();
  setTimeout(() => URL.revokeObjectURL(url), 3000);
}
function normalizeBackup(raw) {
  const check = condition => { if (!condition) throw new Error('配置格式、布局或卡片内容无效。'); };
  const idOK = value => typeof value === 'string' && /^(?!__proto__$|constructor$|prototype$)[a-z][a-z0-9-]{0,79}$/.test(value);
  const stringOK = (value, max) => typeof value === 'string' && value.length <= max;
  check([1, 2, 3, 4, 5].includes(raw?.version));
  if (raw.version === 5) check(raw.columns === COLUMNS);
  const sourceColumns = raw.version === 5 ? COLUMNS : LEGACY_COLUMNS;
  if (raw.version === 1) {
    check(Array.isArray(raw.links) && raw.links.length <= 1000 && raw.links.every(Boolean));
    check(stringOK(raw.memo, 1000) && ['12','24'].includes(raw.clockFormat));
  }
  const records = raw.version === 1 ? legacyCards(raw) : raw.cards;
  check(Array.isArray(records) && records.length <= 1000);
  const cardMap = new Map();
  const cards = records.map(record => {
    check(record && idOK(record.id) && StationComponents.definition(record.kind) && !cardMap.has(record.id));
    check(stringOK(record.name, 64) && record.name.trim());
    const { id, kind } = record;
    const fields = StationComponents.definition(kind).normalize(record, pluginApi);
    const card = { ...fields, id, kind, name: record.name.trim(), style: styleFor(kind, record.style), public: false };
    cardMap.set(id, card);
    return card;
  });
  const placed = new Set();
  function validateLayout(entries, maxRows) {
    check(Array.isArray(entries) && entries.length <= cardMap.size);
    const layout = [];
    for (const item of entries) {
      const card = cardMap.get(item?.id);
      check(card && !placed.has(item.id));
      const { id, x, y, w, h } = item;
      check([x, y, w, h].every(Number.isInteger) && y + h <= maxRows);
      const geometry = rescaleCardColumns({ id, x, y, w, h }, sourceColumns);
      check(validPlacement(geometry, layout, StationComponents.get(card.kind)));
      placed.add(id); layout.push(geometry);
    }
    return layout;
  }
  if (raw.version >= 4) return { columns: COLUMNS, cards, published: validateLayout(raw.published, MAX_ROWS) };

  check(Array.isArray(raw.groups) && raw.groups.length > 0 && raw.groups.length <= 100);
  check(raw.published && typeof raw.published === 'object' && !Array.isArray(raw.published) && Object.keys(raw.published).length === raw.groups.length);
  const sections = Object.create(null);
  for (const group of raw.groups) {
    check(group && idOK(group.id) && !Object.hasOwn(sections, group.id) && Object.hasOwn(raw.published, group.id));
    sections[group.id] = validateLayout(raw.published[group.id], LEGACY_ROWS_PER_GROUP);
  }
  return { columns: COLUMNS, cards, published: flattenLegacyLayout(sections, raw.groups) };
}
function stageBackup(raw) {
  const backup = normalizeBackup(raw);
  staged = { kind: 'restore', backup };
  const count = backup.published.length;
  const visibilityNotice = Station.canPublishCards() ? '恢复的卡片均为私有，不会自动向访客公开。' : '';
  showDialog(`<h2 id="dialog-title">恢复个人配置</h2><p>将恢复 ${backup.cards.length} 张卡片，其中 ${count} 张已放置。</p><p class="import-warning">当前工作区将被替换，账号资料和站点配置不变。${visibilityNotice}</p><div class="dialog-actions">${cancelButton}<button class="button primary" type="button" data-import-confirm>确认恢复</button></div>`);
}
let staged = null;
function stageBookmarks(html) {
  const link = StationComponents.get('link');
  if (!link?.listed) throw new Error('链接组件已下架，暂不能导入书签。');
  const template = document.createElement('template');
  template.innerHTML = html;
  const rows = [...template.content.querySelectorAll('a[href]')];
  const links = [];
  const maxAdds = Math.max(0, Math.min(300, 1000 - state.cards.length));
  for (const anchor of rows) {
    const url = anchor.getAttribute('href')?.trim();
    if (!url || url.length > 2048 || !validURL(url) || links.length >= maxAdds) continue;
    links.push({ id: `link-${crypto.randomUUID()}`, kind: 'link', style: link.style, public: false, name: (anchor.textContent.trim() || url).slice(0, 64), note: '', lan: '', wan: url, icon: 'link' });
  }
  if (!links.length) throw new Error('没有可以导入的链接，或工作区已达到容量限制。');
  staged = { kind: 'bookmarks', links };
  showDialog(`<h2 id="dialog-title">导入浏览器书签</h2><p>${links.length} 条链接将加入卡片列表，${rows.length - links.length} 条跳过。导入后可在布局配置中放置。</p><div class="dialog-actions">${cancelButton}<button class="button primary" type="button" data-import-confirm>确认导入</button></div>`);
}
function confirmImport() {
  if (!staged) return;
  if (staged.kind === 'bookmarks' && !StationComponents.get('link')?.listed) { staged = null; closeDialog(); notify('链接组件已下架，暂不能导入书签。'); return; }
  const previous = structuredClone({ columns: state.columns, cards: state.cards, published: state.published, draft: state.draft });
  if (staged.kind === 'restore') {
    Object.assign(state, staged.backup);
    state.draft = structuredClone(state.published);
  } else state.cards.push(...staged.links);
  if (!persistWorkspace()) {
    Object.assign(state, previous);
    return;
  }
  staged = null;
  closeDialog();
  notify('导入完成。');
}
async function prepareImport(event, format) {
  const file = event.target.files[0];
  event.target.value = '';
  if (!file) return;
  if (file.size > 2 * 1024 * 1024) return notify('请使用 2 MB 以内的配置文件。');
  try {
    const content = await file.text();
    if (format === 'json') stageBackup(JSON.parse(content));
    else stageBookmarks(content);
  } catch (error) { notify(error instanceof SyntaxError ? '不是有效的 JSON 配置文件。' : error.message); }
}
if (Station.user && state.route === 'backup') {
  $('export-workspace').addEventListener('click', exportWorkspace);
  $('import-workspace').addEventListener('change', event => prepareImport(event, 'json'));
  $('import-bookmarks').addEventListener('change', event => prepareImport(event, 'html'));
  dialog.addEventListener('click', event => { if (event.target.closest('[data-import-confirm]')) confirmImport(); });
}
