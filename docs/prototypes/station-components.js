'use strict';

// Only bundled scripts register executable plugin definitions. Administrators edit metadata, not code.
const StationComponents = (() => {
  const definitions = new Map();
  const styles = Object.freeze({ light: '浅色', soft: '淡彩', dark: '深色' });
  const columns = 24;
  const maxDefaultHeight = 24;
  const storageKey = 'platform.components';
  const changes = () => Station.get(storageKey, {}) || {};

  function register(definition) {
    if (definitions.has(definition.id)) throw new Error(`Duplicate component: ${definition.id}`);
    definitions.set(definition.id, Object.freeze({ ...definition }));
  }
  const definition = id => definitions.get(id);
  function forDisplay(base, stored) {
    const value = stored && ownOverrides(stored, base);
    return {
      id: base.id, version: base.version, icon: base.icon, minW: base.minW, minH: base.minH,
      name: value?.name ?? base.name, detail: value?.detail ?? base.detail,
      style: value?.style ?? base.style, w: value?.w ?? base.w, h: value?.h ?? base.h,
      listed: value?.listed ?? true,
    };
  }
  function ownOverrides(value, base) {
    const next = {};
    for (const [key, max] of [['name', 32], ['detail', 100]]) {
      if (typeof value[key] === 'string' && value[key].trim() && value[key].trim().length <= max) next[key] = value[key].trim();
    }
    if (Object.hasOwn(styles, value.style)) next.style = value.style;
    if (Number.isInteger(value.w) && value.w >= base.minW && value.w <= columns) next.w = value.w;
    if (Number.isInteger(value.h) && value.h >= base.minH && value.h <= maxDefaultHeight) next.h = value.h;
    if (typeof value.listed === 'boolean') next.listed = value.listed;
    return next;
  }
  function get(id) {
    const base = definition(id);
    return base ? forDisplay(base, changes()[id]) : null;
  }
  function list(listedOnly = false) {
    const stored = changes();
    return Array.from(definitions.values(), base => forDisplay(base, stored[base.id]))
      .filter(component => !listedOnly || component.listed);
  }
  function update(id, fields) {
    if (!Station.canManageSite()) throw new Error('只有管理员可以维护平台组件。');
    const base = definition(id);
    if (!base) throw new Error('组件不存在。');
    const previous = changes();
    const merged = { ...ownOverrides(previous[id] || {}, base), ...fields };
    const next = ownOverrides(merged, base);
    if (Object.keys(merged).some(key => !Object.hasOwn(next, key))) throw new Error('请检查组件名称、说明、样式和默认尺寸。');
    if (!Station.put(storageKey, { ...previous, [id]: next })) throw new Error('无法保存组件设置，请检查浏览器存储空间。');
    return forDisplay(base, next);
  }
  return { register, definition, get, list, update, styles, columns, maxDefaultHeight };
})();
