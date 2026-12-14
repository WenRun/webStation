'use strict';

const COLUMNS = StationComponents.columns;
const LEGACY_COLUMNS = 12;
const LEGACY_ROWS_PER_GROUP = 24;
const MAX_ROWS = 100 * LEGACY_ROWS_PER_GROUP;
const STYLES = StationComponents.styles;
const NETWORK_MODES = new Set(['auto', 'lan', 'wan']);
const sampleLinks = [
  { id: 'nas', name: '家用 NAS', note: '文件与家庭备份', lan: 'https://nas.home.example.com', wan: 'https://nas.example.com', icon: 'drive' },
  { id: 'photos', name: '家庭相册', note: '照片与日常回忆', lan: '', wan: 'https://photos.example.com', icon: 'image' },
  { id: 'router', name: '家庭路由器', note: '仅在家中网络访问', lan: 'https://router.home.example.com', wan: '', icon: 'wifi' },
  { id: 'docs', name: '开发文档', note: 'Web 开发参考', lan: '', wan: 'https://developer.mozilla.org/zh-CN/', icon: 'note' },
  { id: 'git', name: '代码仓库', note: '项目与代码', lan: '', wan: 'https://github.com/', icon: 'code' },
  { id: 'status', name: '服务状态页', note: '服务运行状态', lan: '', wan: 'https://status.example.com', icon: 'link' },
];
const sampleLayout = [
  { id: 'clock', x: 0, y: 0, w: 8, h: 2 }, { id: 'nas', x: 8, y: 0, w: 8, h: 2 },
  { id: 'memo', x: 16, y: 0, w: 8, h: 3 }, { id: 'photos', x: 0, y: 2, w: 6, h: 1 },
  { id: 'router', x: 6, y: 2, w: 6, h: 1 }, { id: 'docs', x: 12, y: 2, w: 4, h: 1 },
  { id: 'git', x: 0, y: 3, w: 8, h: 1 },
];
const guestHome = Station.visitorHome;
const workspaceKey = `workspace.${Station.user?.name || 'anonymous'}`;
const $ = id => document.getElementById(id);
const e = Station.text;
const svg = Station.icon;
const styleFor = (kind, style) => Object.hasOwn(STYLES, style) ? style : StationComponents.get(kind).style;
const pluginApi = { e, svg, fieldText, validURL, iconTile };
function fieldText(value, max, message, trim = false) {
  if (typeof value !== 'string') throw new Error(message);
  const text = trim ? value.trim() : value;
  if (text.length > max) throw new Error(message);
  return text;
}
const order = items => [...items].sort((a, b) => (a.y - b.y) || (a.x - b.x));
const overlaps = (a, b) => a.x < b.x + b.w && a.x + a.w > b.x && a.y < b.y + b.h && a.y + a.h > b.y;
const layoutRows = items => items.reduce((height, item) => Math.max(height, item.y + item.h), 0);
const isPlaced = (layout, id) => layout.some(item => item.id === id);

function rescaleCardColumns(card, sourceColumns) {
  const scale = COLUMNS / sourceColumns;
  return { ...card, x: card.x * scale, w: card.w * scale };
}

// Old layouts displayed sections in sequence. Stack them in that same order without changing each card's size or column.
function flattenLegacyLayout(layout, groups) {
  if (Array.isArray(layout)) return layout;
  const sections = new Map(Object.entries(layout || {}));
  const ids = new Set([...(Array.isArray(groups) ? groups.map(group => group?.id) : []), ...sections.keys()]);
  const result = [];
  let offset = 0;
  for (const id of ids) {
    const section = sections.get(id);
    if (!Array.isArray(section)) continue;
    for (const item of section) result.push({ ...item, y: item.y + offset });
    offset += layoutRows(section);
  }
  return result;
}

function legacyCards(data) {
  const links = (data.links || []).map(({ group, ...link }) => ({ ...link, kind: 'link', style: 'light', public: link.public === true }));
  const contains = (layout, id) => (Array.isArray(layout) ? [layout] : Object.values(layout || {})).some(items => Array.isArray(items) && items.some(item => item?.id === id));
  for (const id of ['clock', 'memo']) {
    const customized = id === 'memo' ? Boolean(data.memo) : data.clockFormat === '12';
    if (!contains(data.draft, id) && !contains(data.published, id) && !customized && !data.widgetPublic?.[id]) continue;
    const contents = id === 'memo' ? { note: data.memo ?? '' } : { format: data.clockFormat === '12' ? '12' : '24' };
    links.push({ id, kind: id, name: StationComponents.definition(id).name, style: StationComponents.definition(id).style, public: data.widgetPublic?.[id] === true, ...contents });
  }
  return links;
}
function workspaceFor(name) {
  const seed = name === Station.defaultWorkspace;
  const stored = name ? Station.get(`workspace.${name}`, null) : null;
  const data = stored || { columns: COLUMNS, links: seed ? structuredClone(sampleLinks) : [], published: seed ? structuredClone(sampleLayout) : [], clockFormat: '24', memo: seed ? '把旧书签导入工作区\n确认备份与相册入口\n周末整理家庭服务' : '' };
  const { links, clockFormat, memo, widgetPublic, groups, layoutGroup, homeGroup, theme, wallpaper, columns: savedColumns, published: savedLayout, draft: savedDraft, cards: savedCards, ...saved } = data;
  const sourceColumns = savedColumns === COLUMNS ? COLUMNS : LEGACY_COLUMNS;
  const upgrade = layout => flattenLegacyLayout(layout, groups).map(card => rescaleCardColumns(card, sourceColumns));
  const published = upgrade(savedLayout);
  const draft = savedDraft ? upgrade(savedDraft) : structuredClone(published);
  const allowedPublic = Station.isPublishingWorkspace(name);
  const cards = (Array.isArray(savedCards) ? savedCards : legacyCards(data)).map(({ group, ...card }) => ({ ...card, public: allowedPublic && card.public === true }));
  return {
    ...saved, network: NETWORK_MODES.has(saved.network) ? saved.network : 'auto', columns: COLUMNS, cards, published, draft,
  };
}
function onlyPublicCard(card) {
  const { id, kind, name } = card;
  const plugin = StationComponents.definition(kind);
  return { ...plugin.publicFields(card, pluginApi), id, kind, name, style: styleFor(kind, card.style) };
}
function publicWorkspace() {
  const empty = { columns: COLUMNS, cards: [], published: [], draft: [], network: 'wan' };
  const owner = Station.defaultWorkspace;
  if (!Station.isPublishingWorkspace(owner)) return empty;
  const source = workspaceFor(owner);
  const visible = new Map(source.cards.filter(card => card.public === true && StationComponents.definition(card.kind)).map(card => [card.id, card]));
  const cards = [], published = [];
  for (const item of order(source.published)) {
    const card = visible.get(item.id);
    if (!card) continue;
    const { w, h } = item;
    if (![w, h].every(Number.isInteger) || w < 1 || h < 1 || w > COLUMNS || h > MAX_ROWS) continue;
    // Pack public cards without exposing the positions of private cards.
    let y = 0, cell;
    while (!cell) {
      for (let x = 0; x <= COLUMNS - w; x++) {
        const next = { id: card.id, x, y, w, h };
        if (!published.some(other => overlaps(next, other))) { cell = next; break; }
      }
      y++;
    }
    published.push(cell); cards.push(onlyPublicCard(card)); visible.delete(card.id);
  }
  return { ...empty, cards, published };
}
const state = {
  ...(guestHome ? publicWorkspace() : workspaceFor(Station.user?.name)),
  route: Station.page, selected: Station.user?.name === Station.defaultWorkspace ? 'nas' : null, dataTab: 'all',
};
document.documentElement.style.setProperty('--grid-columns', String(COLUMNS));
const dirty = () => JSON.stringify(state.published) !== JSON.stringify(state.draft);
const spanStyle = ({ x, y, w, h }) => `grid-area:${y + 1}/${x + 1}/span ${h}/span ${w}`;
const getCard = id => state.cards.find(card => card.id === id);
function descriptor(id) {
  const card = getCard(id);
  const template = card && StationComponents.get(card.kind);
  if (!template) return null;
  const plugin = StationComponents.definition(card.kind);
  const icon = plugin.resolveIcon ? plugin.resolveIcon(card.icon) : template.icon;
  return { ...template, ...card, icon, style: styleFor(card.kind, card.style) };
}
function persistWorkspace() {
  if (!Station.user || guestHome) return false;
  const { route, selected, dataTab, ...data } = state;
  if (Station.put(workspaceKey, data)) return true;
  notify('无法保存，请检查浏览器是否允许保存网站数据，或释放一些空间。');
  return false;
}

let toastTimer;
function notify(message) {
  const toast = $('station-toast');
  if (!toast) return;
  toast.textContent = message; toast.hidden = false;
  clearTimeout(toastTimer);
  toastTimer = setTimeout(() => { toast.hidden = true; }, 3500);
}
// 自动模式只看访问本页的主机是不是内网地址。原型没有服务端，不含正式版里反向代理看到的访客地址。
function selectedMode() {
  if (guestHome) return 'wan';
  if (state.network !== 'auto') return state.network;
  return isLanHostname(location.hostname) ? 'lan' : 'wan';
}
function isLanHostname(hostname) {
  const host = hostname.trim().toLowerCase().replace(/^\[|\]$/g, '').replace(/\.$/, '');
  if (!host) return false;
  if (host === 'localhost' || host.endsWith('.localhost') || host.endsWith('.local')) return true;
  const v4 = /^(\d{1,3})\.(\d{1,3})\.(\d{1,3})\.(\d{1,3})$/.exec(host);
  if (v4) {
    const octets = v4.slice(1).map(Number);
    if (octets.some(value => value > 255)) return false;
    const [a, b] = octets;
    return a === 10 || a === 127 || (a === 172 && b >= 16 && b <= 31) || (a === 192 && b === 168)
      || (a === 169 && b === 254) || (a === 100 && b >= 64 && b <= 127);
  }
  if (host.includes(':')) {
    const mapped = /^::ffff:(\d{1,3}(?:\.\d{1,3}){3})$/.exec(host);
    if (mapped) return isLanHostname(mapped[1]);
    const first = parseInt(host.split(':')[0] || '0', 16);
    return host === '::1' || (first & 0xfe00) === 0xfc00 || (first & 0xffc0) === 0xfe80;
  }
  return false;
}
function iconTile(card, extra = '') {
  const tint = card.kind === 'weather' || ['code', 'note'].includes(card.icon) ? 'blue' : card.icon === 'wifi' ? 'amber' : '';
  return `<span class="tile-icon ${tint} ${extra}">${svg(card.icon)}</span>`;
}
function homeTile(item) {
  const card = descriptor(item.id);
  if (!card) return '';
  const plugin = StationComponents.definition(card.kind);
  const small = item.h === 1;
  const tabletSpan = Math.max(plugin.compact ? 4 : 6, Math.min(12, Math.ceil(item.w / 2)));
  const fullPhone = !plugin.compact || !small || item.w >= 12;
  const base = `data-kind="${card.kind}" data-tile="${e(card.id)}"${fullPhone ? ' data-phone-full' : ''}${plugin.refresh ? ' data-refresh' : ''} style="${spanStyle(item)};--tablet-span:${tabletSpan}"`;
  const tileClass = plugin.tileClass?.(small) || '';
  const title = `<div class="tile-type">${svg(card.icon)} <span>${e(card.name)}</span></div>`;
  return `<article class="tile ${card.kind} style-${card.style} ${tileClass}" ${base}>${plugin.render(card, { title, guest: guestHome, api: pluginApi })}</article>`;
}
function matches(query, ...values) { return values.join(' ').toLocaleLowerCase().includes(query.toLocaleLowerCase()); }
function renderHome() {
  const cards = order(state.published).map(homeTile).join('');
  $('home-stage').innerHTML = cards ? `<div class="home-grid">${cards}</div>` : '';
}
function renderHomeShell() {
  $('private-actions').hidden = guestHome;
  $('visitor-login').hidden = !guestHome;
  const networkMenu = $('network-mode');
  networkMenu.hidden = guestHome;
  if (!guestHome) {
    const trigger = networkMenu.querySelector('summary');
    networkMenu.querySelectorAll('[data-network-mode]').forEach(option => {
      const active = option.dataset.networkMode === state.network;
      option.setAttribute('aria-pressed', String(active));
      if (active) {
        trigger.textContent = option.textContent;
        trigger.setAttribute('aria-label', `网络模式：${option.textContent}`);
      }
    });
  }
  // 只改文字节点，保留徽标里的响应时间角标。
  $('actual-network-label').textContent = selectedMode() === 'lan' ? '内网' : '外网';
  if (guestHome && Station.user) {
    $('visitor-login').href = 'index.html';
    $('visitor-login').textContent = '我的导航';
  }
}
// 原型没有服务端：角标量的是取一次静态文件的时间，代替正式版的 /api/ping；分档和正式应用相同。
let latencyProbe;
async function measureLatency() {
  const badge = $('network-latency');
  const status = $('actual-network');
  if (!badge || !status) return;
  const started = performance.now();
  latencyProbe?.abort();
  latencyProbe = new AbortController();
  const probe = latencyProbe;
  const timer = setTimeout(() => probe.abort(), 5000);
  let tier = 'poor';
  let label = '无法测得到站点的响应时间，点击重试';
  try {
    const response = await fetch('station.css', { cache: 'reload', signal: probe.signal });
    if (!response.ok) throw new Error('probe');
    await response.arrayBuffer();
    if (latencyProbe !== probe) return;
    const ms = Math.max(1, Math.round(performance.now() - started));
    tier = ms <= 100 ? 'good' : ms <= 300 ? 'fair' : 'poor';
    badge.textContent = `${ms}ms`;
    label = `到站点的响应时间 ${ms} 毫秒，点击重新测量`;
  } catch {
    if (latencyProbe !== probe) return;
    badge.textContent = '—';
  } finally {
    clearTimeout(timer);
  }
  badge.dataset.tier = tier;
  status.dataset.tier = tier;
  badge.setAttribute('aria-label', label);
  badge.hidden = false;
}
$('network-latency')?.addEventListener('click', measureLatency);
function validPlacement(candidate, list, type = descriptor(candidate.id)) {
  if (!type || ![candidate.x, candidate.y, candidate.w, candidate.h].every(Number.isInteger)) return false;
  if (candidate.x < 0 || candidate.y < 0 || candidate.w < type.minW || candidate.h < type.minH || candidate.x + candidate.w > COLUMNS || candidate.y + candidate.h > MAX_ROWS) return false;
  return !list.some(other => other.id !== candidate.id && overlaps(candidate, other));
}
function firstFit(id, list, size = descriptor(id), type = descriptor(id)) {
  if (!size || !type) return null;
  for (let y = 0; y <= MAX_ROWS - size.h; y++) {
    for (let x = 0; x <= COLUMNS - size.w; x++) {
      const item = { id, x, y, w: size.w, h: size.h };
      if (validPlacement(item, list, type)) return item;
    }
  }
  return null;
}
function libraryRow(card, value, isTemplate, detail) {
  const attrs = isTemplate ? `data-add-template="${value}"` : `data-add="${e(value)}"`;
  return `<div class="lib-row"><button type="button" class="editor-handle" data-drag="${isTemplate ? 'template' : 'add'}" data-id="${e(value)}" ${attrs} aria-label="拖放${e(card.name)}">${svg(card.icon)}</button><span class="lib-text"><strong>${e(card.name)}</strong><small>${e(detail)}</small></span><button class="lib-add" type="button" ${attrs} aria-label="添加${e(card.name)}">${svg('add')}</button></div>`;
}
function renderLibrary() {
  const pending = state.cards.filter(card => !isPlaced(state.draft, card.id));
  const available = StationComponents.list(true).map(template => libraryRow(template, template.id, true, template.detail)).join('');
  $('library-items').innerHTML = `<div class="library-items"><h3 class="lib-heading">平台组件</h3>${available || '<p class="small-note">暂无可添加的平台组件。</p>'}<h3 class="lib-heading">我的未放置卡片</h3>${pending.length ? pending.map(card => libraryRow(descriptor(card.id), card.id, false, StationComponents.get(card.kind).name)).join('') : '<p class="small-note">暂无待放置卡片。</p>'}</div>`;
}
function visibilityControl(kind, card, inInspector = false) {
  if (!Station.canPublishCards()) return '';
  const description = StationComponents.definition(kind).publicDescription;
  return `<label class="visibility-control"><input type="checkbox" name="public"${inInspector ? ` data-public-card="${e(card.id)}"` : ''}${card?.public ? ' checked' : ''}><span><strong>设为公共（访客可见）</strong><small>${e(description)}</small></span></label>`;
}
function renderInspector(selected) {
  if (!selected) {
    $('inspector-fields').innerHTML = '<div class="inspector-inner"><p class="small-note">选中卡片后，可修改内容、样式和位置。</p></div>';
    return;
  }
  const card = descriptor(selected.id);
  const fields = [['x', '起始列', selected.x + 1, 1, COLUMNS], ['y', '起始行', selected.y + 1, 1, MAX_ROWS], ['w', '宽 · 列数', selected.w, card.minW, COLUMNS], ['h', '高 · 行数', selected.h, card.minH, MAX_ROWS]];
  $('inspector-fields').innerHTML = `<div class="inspector-inner"><div class="inspector-title">${svg(card.icon)} ${e(card.name)}</div><p class="small-note">${e(StationComponents.get(card.kind).name)} · ${e(STYLES[card.style])}</p><button class="button subtle compact block" type="button" data-edit-card="${e(card.id)}">卡片设置</button><form id="geometry-form"><div class="inspector-grid">${fields.map(([name, label, value, min, max]) => `<label class="field">${label}<input type="number" name="${name}" value="${value}" min="${min}" max="${max}" required></label>`).join('')}</div><button class="button tint compact block" type="submit">应用位置尺寸</button></form><p class="small-note">位置从 1 起算。可用这些数值代替拖拽。</p>${visibilityControl(card.kind, card, true)}<button class="button danger compact block" type="button" data-remove="${e(card.id)}">移出布局</button></div>`;
}
function renderLayout() {
  const ordered = order(state.draft).filter(item => getCard(item.id));
  const selected = ordered.find(item => item.id === state.selected) || ordered[0];
  state.selected = selected?.id || null;
  const changed = dirty();
  $('draft-state').textContent = changed ? '草稿未保存' : '已保存';
  $('draft-state').classList.toggle('warn', changed);
  $('reset-layout').disabled = !changed;
  $('publish-layout').disabled = !changed;
  $('board-count').textContent = `${ordered.length} 张卡片`;
  const rows = Math.min(MAX_ROWS, Math.max(5, layoutRows(ordered) + 1));
  const grid = $('edit-grid');
  grid.style.setProperty('--rows', String(rows));
  const large = rows > 48;
  grid.innerHTML = `<div class="cells${large ? ' large-grid' : ''}" aria-hidden="true">${large ? '' : '<span></span>'.repeat(rows * COLUMNS)}</div>` + ordered.map(item => {
    const card = descriptor(item.id);
    const context = card.kind === 'weather' ? `${card.city} · ` : '';
    return `<article class="edit-tile style-${card.style} ${state.selected === item.id ? 'selected' : ''}" data-kind="${card.kind}" data-edit-tile="${e(item.id)}" data-x="${item.x}" data-y="${item.y}" data-w="${item.w}" data-h="${item.h}" style="${spanStyle(item)}"><div class="edit-card-top"><button class="editor-handle" type="button" data-drag="move" data-id="${e(item.id)}" data-select="${e(item.id)}" aria-label="移动${e(card.name)}">${svg('move')}</button><button class="edit-select" type="button" data-select="${e(item.id)}" aria-pressed="${state.selected === item.id}">${e(card.name)}</button></div><div class="edit-detail">${e(context)}${item.w} × ${item.h}</div><button class="resizer" type="button" data-drag="resize" data-id="${e(item.id)}" data-select="${e(item.id)}" aria-label="调整${e(card.name)}的尺寸">${svg('resize')}</button></article>`;
  }).join('');
  renderLibrary();
  renderInspector(selected);
  syncBoardViewport();
}
function syncBoardViewport() {
  const viewport = $('board-scroll');
  const scrollable = viewport.scrollWidth > viewport.clientWidth + 1;
  $('board-mobile-tip').hidden = !scrollable;
  if (scrollable) viewport.setAttribute('aria-describedby', 'board-mobile-tip');
  else viewport.removeAttribute('aria-describedby');
}
function revealSelectedCard() {
  const viewport = $('board-scroll');
  const card = $('edit-grid').querySelector('.edit-tile.selected');
  if (!card || (viewport.scrollWidth <= viewport.clientWidth && viewport.scrollHeight <= viewport.clientHeight)) return;
  const frame = viewport.getBoundingClientRect();
  const tile = card.getBoundingClientRect();
  const shift = (start, end, frameStart, size) => {
    if (start < frameStart || end - start > size) return start - frameStart;
    return Math.max(0, end - (frameStart + size));
  };
  viewport.scrollBy(shift(tile.left, tile.right, frame.left, viewport.clientWidth), shift(tile.top, tile.bottom, frame.top, viewport.clientHeight));
}
function place(id, placement) {
  const list = state.draft, card = getCard(id);
  if (!card || isPlaced(list, id)) return;
  const candidate = placement || firstFit(id, list);
  if (!candidate || !validPlacement(candidate, list)) return notify('这里放不下，请换个位置。');
  list.push(candidate); state.selected = id;
  persistWorkspace(); renderLayout(); revealSelectedCard();
}
function startTemplate(kind, placement) {
  const template = StationComponents.get(kind);
  if (!template?.listed) return notify('该组件已下架，暂不能新增。');
  const candidate = placement || firstFit('', state.draft, template, template);
  if (!candidate || !validPlacement(candidate, state.draft, template)) return notify('这里放不下，请换个位置。');
  openCardEditor(kind, null, candidate);
}
function editGeometry(candidate) {
  const list = state.draft;
  const original = list.find(item => item.id === candidate.id);
  if (!original || !validPlacement(candidate, list)) { notify('位置或尺寸无效：卡片不能越界或重叠。'); return false; }
  Object.assign(original, candidate); state.selected = candidate.id;
  persistWorkspace(); renderLayout(); revealSelectedCard();
  return true;
}

let drag = null;
let suppressUntil = 0;
function dragMetrics() {
  const grid = $('edit-grid');
  const css = getComputedStyle(grid);
  const rect = grid.getBoundingClientRect();
  const gapX = parseFloat(css.columnGap) || 0;
  const gapY = parseFloat(css.rowGap) || 0;
  // 行高是随画布宽度变化的算式，gridAutoRows 读不出数值；取已排版的首行高度。
  const row = parseFloat(css.gridTemplateRows) || parseFloat(css.gridAutoRows);
  return { grid, rect, stepX: (rect.width + gapX) / COLUMNS, stepY: row + gapY };
}
function startDrag(event) {
  const handle = event.target.closest('[data-drag]');
  if (!handle || handle.disabled || drag || event.button !== 0 || state.route !== 'layout') return;
  const kind = handle.dataset.drag;
  const adding = kind === 'template' || kind === 'add';
  const template = kind === 'template' ? handle.dataset.id : null;
  const id = template ? '' : handle.dataset.id;
  const item = state.draft.find(card => card.id === id);
  const type = template ? StationComponents.get(template) : descriptor(id);
  if (!type || (template && !type.listed) || (!adding && !item)) return;
  drag = { kind, adding, template, id, type, item: item && { ...item }, pointer: event.pointerId, x: event.clientX, y: event.clientY, moved: false, candidate: null, okay: false };
}
function updateDrag(event) {
  if (!drag || event.pointerId !== drag.pointer) return;
  const dx = event.clientX - drag.x;
  const dy = event.clientY - drag.y;
  if (!drag.moved && Math.hypot(dx, dy) < 5) return;
  drag.moved = true;
  event.preventDefault();
  const { grid, rect, stepX, stepY } = dragMetrics();
  grid.querySelector('.drag-target')?.remove();
  let candidate;
  if (drag.adding) {
    const viewport = $('board-scroll').getBoundingClientRect();
    if (event.clientX >= Math.max(rect.left, viewport.left) && event.clientX < Math.min(rect.right, viewport.right) && event.clientY >= Math.max(rect.top, viewport.top) && event.clientY < Math.min(rect.bottom, viewport.bottom)) {
      candidate = { id: drag.id, x: Math.floor((event.clientX - rect.left) / stepX), y: Math.floor((event.clientY - rect.top) / stepY), w: drag.type.w, h: drag.type.h };
    }
  } else {
    grid.querySelector(`[data-edit-tile="${drag.id}"]`)?.classList.add('held');
    const cx = Math.round(dx / stepX);
    const cy = Math.round(dy / stepY);
    candidate = drag.kind === 'move' ? { ...drag.item, x: drag.item.x + cx, y: drag.item.y + cy } : { ...drag.item, w: drag.item.w + cx, h: drag.item.h + cy };
  }
  drag.candidate = candidate;
  drag.okay = Boolean(candidate && validPlacement(candidate, state.draft, drag.type));
  if (!candidate) return;
  const boardRows = Number(grid.style.getPropertyValue('--rows'));
  const outline = {
    x: Math.min(COLUMNS - 1, Math.max(0, candidate.x)), y: Math.min(boardRows - 1, Math.max(0, candidate.y)),
    w: 1, h: 1,
  };
  outline.w = Math.max(1, Math.min(COLUMNS - outline.x, candidate.w));
  outline.h = drag.okay ? candidate.h : Math.max(1, Math.min(boardRows - outline.y, candidate.h));
  if (drag.okay) outline.y = candidate.y;
  const target = document.createElement('div');
  target.className = `drag-target${drag.okay ? '' : ' invalid'}`;
  target.style.cssText = spanStyle(outline);
  target.setAttribute('aria-hidden', 'true');
  grid.append(target);
}
function finishDrag(event) {
  if (!drag || event.pointerId !== drag.pointer) return;
  const { moved, okay, kind, template, id, candidate } = drag;
  drag = null;
  $('edit-grid').querySelector('.drag-target')?.remove();
  $('edit-grid').querySelector('.held')?.classList.remove('held');
  if (!moved) return;
  suppressUntil = Date.now() + 200;
  if (event.type === 'pointercancel') return;
  if (!okay) return notify('未调整：请选择未占用的网格，卡片不能越界。');
  if (kind === 'template') startTemplate(template, candidate);
  else if (kind === 'add') place(id, candidate);
  else editGeometry(candidate);
}

function renderDataTabs() {
  $('data-tabs').innerHTML = '<button type="button" data-data-tab="all">全部卡片</button>' + StationComponents.list().map(component => `<button type="button" data-data-tab="${e(component.id)}">${e(component.name)}</button>`).join('');
}
function renderData() {
  const publishedIds = new Set(state.published.map(item => item.id));
  const placed = state.cards.filter(card => publishedIds.has(card.id)).length;
  $('data-stats').innerHTML = [[state.cards.length, '我的卡片'], [placed, '首页已展示'], [state.cards.length - placed, '尚未放置']].map(([n, label]) => `<div class="metric"><strong>${n}</strong>${label}</div>`).join('');
  $('data-tabs').querySelectorAll('button').forEach(button => button.setAttribute('aria-pressed', button.dataset.dataTab === state.dataTab));
  const query = $('data-search').value.trim();
  const list = state.cards.filter(card => (state.dataTab === 'all' || card.kind === state.dataTab) && matches(query, card.name, card.lan, card.wan, card.city));
  $('link-rows').innerHTML = list.map(record => {
    const card = descriptor(record.id);
    const shown = publishedIds.has(card.id);
    const visibility = Station.canPublishCards() ? `<small>${card.public === true ? (shown ? '访客可见' : '放置后公开') : '仅自己可见'}</small>` : '';
    return `<tr role="row"><td role="cell"><div class="inline">${iconTile(card, 'icon-small')}<div><strong>${e(card.name)}</strong><small>${e(StationComponents.get(card.kind).name)} · ${e(STYLES[card.style])}</small></div></div></td><td role="cell">${StationComponents.definition(card.kind).summary(card, pluginApi)}</td><td role="cell"><div class="card-status"><span class="pill ${shown ? '' : 'neutral'}">${shown ? '已展示' : '未放置'}</span>${visibility}</div></td><td role="cell"><div class="inline"><button class="button compact" type="button" data-edit-card="${e(card.id)}">编辑</button><button class="button compact danger" type="button" data-delete-card="${e(card.id)}">删除</button></div></td></tr>`;
  }).join('') || '<tr role="row"><td role="cell" colspan="4">没有匹配的卡片。</td></tr>';
  $('data-foot').textContent = `显示 ${list.length} 张。未放置的卡片可到布局配置添加。`;
}
const dialog = $('station-dialog');
const cancelButton = '<button type="button" class="button" data-close>取消</button>';
const closeButton = '<button type="button" class="button" data-close>关闭</button>';
function showDialog(markup) {
  dialog.innerHTML = markup;
  if (!dialog.open) dialog.showModal();
}
function closeDialog() { if (dialog.open) dialog.close(); }
function validURL(value) {
  if (!value) return true;
  try { const url = new URL(value); return /^https?:\/\//i.test(value) && !url.username && !url.password; }
  catch { return false; }
}
function followURL(url) {
  if (url && validURL(url)) window.open(url, '_blank', 'noopener,noreferrer');
}
function openAddress(id, showChoices = false) {
  const link = descriptor(id);
  if (link?.kind !== 'link') return;
  if (guestHome) {
    if (link.wan) return followURL(link.wan);
    showDialog(`<h2 id="dialog-title">${e(link.name)}</h2><p>这张卡片未提供公开地址。</p><div class="dialog-actions">${closeButton}</div>`);
    return;
  }
  const mode = selectedMode();
  if (!showChoices && link[mode]) return followURL(link[mode]);
  const hint = !link[mode] && !showChoices ? (mode === 'wan' ? '这张卡片没有外网地址。' : '这张卡片没有内网地址。') : '这次选择不会改变当前网络模式。';
  showDialog(`<h2 id="dialog-title">${e(link.name)}</h2><p>${hint}</p><div class="dialog-body">${link.lan ? `<p class="address"><span>内网</span>${e(link.lan)}</p>` : ''}${link.wan ? `<p class="address"><span>外网</span>${e(link.wan)}</p>` : ''}</div><div class="dialog-actions">${cancelButton}${link.lan ? `<button class="button tint" type="button" data-open-address="lan" data-id="${e(id)}">本次打开内网地址</button>` : ''}${link.wan ? `<button class="button tint" type="button" data-open-address="wan" data-id="${e(id)}">本次打开外网地址</button>` : ''}</div>`);
}
function chooseTemplate() {
  const options = StationComponents.list(true).map(template => `<button class="button subtle template-option" type="button" data-template-choice="${e(template.id)}">${svg(template.icon)}<span><strong>${e(template.name)}</strong><small>${e(template.detail)}</small></span></button>`).join('');
  showDialog(`<h2 id="dialog-title">选择卡片组件</h2><div class="dialog-body">${options ? `<div class="template-options">${options}</div>` : '<p>暂无可添加的平台组件。</p>'}</div><div class="dialog-actions">${cancelButton}</div>`);
}
let cardPlacement = null;
function openCardEditor(kind, id, placement = null) {
  const template = StationComponents.get(kind), card = id ? getCard(id) : null;
  if (!template || (id && card?.kind !== kind)) return;
  if (!id && !template.listed) return notify('该组件已下架，暂不能新增。');
  const plugin = StationComponents.definition(kind);
  const style = styleFor(kind, card?.style);
  cardPlacement = placement ? { ...placement } : null;
  showDialog(`<h2 id="dialog-title">${id ? '编辑' : '新建'}${e(template.name)}卡片</h2><form id="card-form" data-kind="${kind}" data-id="${e(id)}"><div class="dialog-body"><label class="field">卡片名称<input name="name" value="${e(card?.name ?? template.name)}" maxlength="64" required></label>${plugin.fields(card, pluginApi)}<fieldset class="card-styles"><legend>卡片样式</legend><div class="card-style-options">${Object.entries(STYLES).map(([value, label]) => `<label><input type="radio" name="style" value="${value}"${style === value ? ' checked' : ''}><span class="card-swatch swatch-${kind}-${value}">${svg(template.icon)}<span>${e(label)}</span></span></label>`).join('')}</div></fieldset>${visibilityControl(kind, card)}<p id="form-error" class="form-error" role="alert" hidden></p></div><div class="dialog-actions">${cancelButton}<button type="submit" class="button primary">${placement ? '添加到布局' : '保存卡片'}</button></div></form>`);
}
function saveCard(form) {
  const { kind, id } = form.dataset;
  const type = StationComponents.get(kind);
  if (!type || (id && getCard(id)?.kind !== kind)) return;
  const error = message => { $('form-error').textContent = message; $('form-error').hidden = false; };
  if (!id && !type.listed) return error('该组件已下架，暂不能新增。');
  const formData = new FormData(form);
  const name = (formData.get('name') || '').trim();
  if (!name || name.length > 64) return error('请填写卡片名称。');
  let fields;
  try { fields = StationComponents.definition(kind).normalize(Object.fromEntries(formData), pluginApi); }
  catch (invalid) { return error(invalid.message); }
  const card = { ...fields, id: id || `card-${crypto.randomUUID()}`, kind, name, style: styleFor(kind, formData.get('style')), public: Station.canPublishCards() && formData.has('public') };
  const placement = cardPlacement && { ...cardPlacement, id: card.id };
  if (placement && !validPlacement(placement, state.draft, type)) return error('该位置已没有空间，请重新选择。');
  const backup = structuredClone({ cards: state.cards, draft: state.draft, selected: state.selected });
  if (id) {
    const index = state.cards.findIndex(item => item.id === id);
    if (index < 0) return;
    state.cards[index] = card;
  } else state.cards.push(card);
  if (placement) { state.draft.push(placement); state.selected = card.id; }
  if (!persistWorkspace()) { Object.assign(state, backup); return; }
  cardPlacement = null; closeDialog();
  if (state.route === 'layout') { renderLayout(); if (placement) revealSelectedCard(); }
  if (state.route === 'data') renderData();
  notify(placement ? '已放入草稿，保存到首页后可见。' : '卡片已保存。');
}
function confirmDelete(id) {
  const card = getCard(id);
  if (!card) return;
  showDialog(`<h2 id="dialog-title">删除「${e(card.name)}」？</h2><p>删除卡片会从首页及草稿移除它和所填信息。</p><div class="dialog-actions">${cancelButton}<button class="button danger" type="button" data-confirm-delete="${e(id)}">确认删除</button></div>`);
}
function deleteCard(id) {
  state.cards = state.cards.filter(card => card.id !== id);
  state.published = state.published.filter(item => item.id !== id);
  state.draft = state.draft.filter(item => item.id !== id);
  closeDialog(); renderData();
  if (persistWorkspace()) notify('卡片已删除。');
}

function focusBack(selector) { document.querySelector(selector)?.focus({ preventScroll: true }); }
document.querySelector('.skip')?.addEventListener('click', event => { event.preventDefault(); $('main-content').focus(); });
$('data-search')?.addEventListener('input', renderData);
if (state.route === 'home' && !guestHome) {
  const menus = document.querySelectorAll('.home-actions .header-menu');
  const networkMenu = $('network-mode');
  const closeAndFocus = menu => { menu.open = false; menu.querySelector('summary').focus(); };
  document.addEventListener('click', event => {
    for (const menu of menus) if (menu.open && !menu.contains(event.target)) menu.open = false;
  });
  menus.forEach(menu => {
    menu.addEventListener('keydown', event => {
      if (event.key !== 'Escape' || !menu.open) return;
      event.preventDefault();
      closeAndFocus(menu);
    });
  });
  networkMenu.addEventListener('click', event => {
    const mode = event.target.closest('[data-network-mode]')?.dataset.networkMode;
    if (!NETWORK_MODES.has(mode)) return;
    if (state.network !== mode) {
      state.network = mode;
      persistWorkspace();
      renderHomeShell();
    }
    closeAndFocus(networkMenu);
  });
}
if (state.route === 'layout' && Station.user) $('inspector-fields').addEventListener('change', event => {
  const input = event.target;
  if (!Station.canPublishCards()) return;
  const card = getCard(input.dataset.publicCard);
  if (!card) return;
  const previous = card.public;
  card.public = input.checked;
  if (!persistWorkspace()) { card.public = previous; input.checked = previous === true; return; }
  notify(input.checked ? (isPlaced(state.published, card.id) ? '卡片已对访客显示。' : '已保存设置，发布布局后访客可见。') : '已关闭访客显示。');
});
window.addEventListener('pageshow', event => { if (event.persisted) location.reload(); });
document.addEventListener('pointerdown', startDrag);
document.addEventListener('pointermove', updateDrag, { passive: false });
document.addEventListener('pointerup', finishDrag);
document.addEventListener('pointercancel', finishDrag);
document.addEventListener('click', event => {
  const button = event.target.closest('button');
  if (!button) return;
  const data = button.dataset;
  if (data.drag && Date.now() < suppressUntil) return;
  if ('close' in data) { closeDialog(); return; }
  if (state.route === 'home') {
    if (data.go) openAddress(data.go);
    else if (data.addresses) openAddress(data.addresses, true);
    else if (data.readMemo) {
      const card = getCard(data.readMemo);
      if (card?.kind === 'memo') showDialog(`<h2 id="dialog-title">${e(card.name)}</h2><p class="memo-full">${e(card.note || '暂无内容')}</p><div class="dialog-actions">${closeButton}</div>`);
    } else if (data.openAddress) {
      const card = getCard(data.id); closeDialog();
      if (card?.kind === 'link') followURL(guestHome ? card.wan : card[data.openAddress]);
    }
    return;
  }
  if (!Station.user || !['layout', 'data'].includes(state.route)) return;
  if (data.editCard) {
    const card = getCard(data.editCard);
    if (card) openCardEditor(card.kind, card.id);
  } else if (state.route === 'layout') {
    if (data.select) { state.selected = data.select; renderLayout(); focusBack(`.edit-select[data-select="${data.select}"]`); }
    else if (data.addTemplate) startTemplate(data.addTemplate);
    else if (data.add) { place(data.add); focusBack(`.edit-select[data-select="${data.add}"]`); }
    else if (data.remove) { state.draft = state.draft.filter(item => item.id !== data.remove); renderLayout(); if (persistWorkspace()) notify('已从草稿移出，卡片资料仍保留。'); }
    else if (button.id === 'publish-layout') {
      const previous = state.published;
      state.published = structuredClone(state.draft);
      const saved = persistWorkspace();
      if (!saved) state.published = previous;
      renderLayout();
      if (saved) notify('布局已保存。');
    } else if (button.id === 'reset-layout') {
      showDialog(`<h2 id="dialog-title">还原布局草稿？</h2><p>丢弃未保存的布局调整。已保存的首页和卡片资料不会变化。</p><div class="dialog-actions">${cancelButton}<button type="button" class="button danger" id="confirm-reset">确认还原</button></div>`);
    } else if (button.id === 'confirm-reset') {
      state.draft = structuredClone(state.published);
      closeDialog(); renderLayout();
      if (persistWorkspace()) notify('已还原成上次保存的布局。');
    }
  } else if (button.id === 'new-card') chooseTemplate();
  else if (data.templateChoice) openCardEditor(data.templateChoice);
  else if (data.dataTab) { state.dataTab = data.dataTab; renderData(); }
  else if (data.deleteCard) confirmDelete(data.deleteCard);
  else if (data.confirmDelete) deleteCard(data.confirmDelete);
});
document.addEventListener('submit', event => {
  const form = event.target;
  if (!Station.user || !['geometry-form', 'card-form'].includes(form.id)) return;
  event.preventDefault();
  if (form.id === 'card-form') saveCard(form);
  else {
    const fields = new FormData(form);
    if (editGeometry({ id: state.selected, x: Number(fields.get('x')) - 1, y: Number(fields.get('y')) - 1, w: Number(fields.get('w')), h: Number(fields.get('h')) })) focusBack('#geometry-form button');
  }
});
function applySiteBackground() {
  const home = $('screen-home');
  if (!home) return;
  const { backgrounds, mode, fixedId, interval } = Station.presentation();
  if (!backgrounds.length) return;
  const show = image => {
    home.dataset.siteBackground = image.id;
    home.style.backgroundImage = `linear-gradient(#f0f6f0b5, #f0f6f060), url("${image.data}")`;
  };
  if (mode === 'fixed') show(backgrounds.find(image => image.id === fixedId) || backgrounds[0]);
  else if (mode === 'random') show(backgrounds[Math.floor(Math.random() * backgrounds.length)]);
  else {
    let index = 0;
    show(backgrounds[index]);
    if (backgrounds.length > 1) setInterval(() => { index = (index + 1) % backgrounds.length; show(backgrounds[index]); }, interval * 1000);
  }
}
if (state.route === 'home') {
  const previousPages = { '#layout': 'layout.html', '#data': 'data.html' };
  if (previousPages[location.hash]) location.replace(previousPages[location.hash]);
  else {
    renderHomeShell(); renderHome(); applySiteBackground(); measureLatency();
    setInterval(() => {
      const now = new Date();
      document.querySelectorAll('.home-grid [data-refresh]').forEach(tile => {
        const card = getCard(tile.dataset.tile);
        if (card) StationComponents.definition(card.kind)?.refresh?.(tile, card, now);
      });
    }, 1000);
  }
} else if (Station.user && state.route === 'layout') {
  $('board-ruler').innerHTML = Array.from({ length: COLUMNS }, (_, index) => `<span>${String(index + 1).padStart(2, '0')}</span>`).join('');
  renderLayout();
  window.addEventListener('resize', syncBoardViewport);
} else if (Station.user && state.route === 'data') { renderDataTabs(); renderData(); }

window.addEventListener('storage', event => {
  if (!event.key?.endsWith('.platform.components') || !Station.user) return;
  if (state.route === 'layout') renderLibrary();
  if (state.route === 'data') { renderDataTabs(); renderData(); }
});
