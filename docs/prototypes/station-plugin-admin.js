'use strict';

if (Station.page === 'components' && Station.canManageSite()) {
  function renderPlugins() {
    const components = StationComponents.list();
    const onShelf = components.filter(component => component.listed).length;
    $('component-stats').innerHTML = [[components.length, '全部插件'], [onShelf, '已上架'], [components.length - onShelf, '已下架']].map(([count, label]) => `<div class="metric"><strong>${count}</strong>${label}</div>`).join('');
    $('platform-components').innerHTML = components.map(component => `<article class="panel plugin-card" data-component="${e(component.id)}">
      <div class="plugin-card-top"><div class="plugin-card-identity"><span class="tile-icon">${svg(component.icon)}</span><div><h2>${e(component.name)}</h2><p><code>${e(component.id)}</code> · v${e(component.version)}</p></div></div><span class="pill${component.listed ? '' : ' neutral'}" data-shelf-status>${component.listed ? '已上架' : '已下架'}</span></div>
      <p class="plugin-description">${e(component.detail)}</p>
      <dl class="plugin-attributes"><div><dt>默认尺寸</dt><dd>${component.w} × ${component.h}</dd></div><div><dt>默认样式</dt><dd>${e(STYLES[component.style])}</dd></div></dl>
      <div class="plugin-card-actions"><button class="button subtle" type="button" data-edit-plugin="${e(component.id)}">编辑</button><button class="button ${component.listed ? 'danger' : 'primary'}" type="button" data-plugin-shelf="${e(component.id)}">${component.listed ? '下架' : '上架'}</button></div>
    </article>`).join('');
  }
  function editPlugin(component) {
    showDialog(`<h2 id="dialog-title">编辑组件「${e(component.name)}」</h2><p>插件 ${e(component.id)} · v${e(component.version)}</p><form id="plugin-form" data-id="${e(component.id)}"><div class="dialog-body"><label class="field">组件名称<input name="name" value="${e(component.name)}" maxlength="32" required></label><label class="field">组件说明<input name="detail" value="${e(component.detail)}" maxlength="100" required></label><label class="field">默认样式<select name="style">${Object.entries(STYLES).map(([value, label]) => `<option value="${e(value)}"${value === component.style ? ' selected' : ''}>${e(label)}</option>`).join('')}</select></label><div class="card-form-pair"><label class="field">默认宽度（列）<input name="w" type="number" min="${component.minW}" max="${StationComponents.columns}" step="1" value="${component.w}" required></label><label class="field">默认高度（行）<input name="h" type="number" min="${component.minH}" max="${StationComponents.maxDefaultHeight}" step="1" value="${component.h}" required></label></div><p class="plugin-help">默认样式和尺寸只用于新卡片，已保存的卡片内容和布局不会改变。</p><p class="form-error" id="plugin-form-error" role="alert" hidden></p></div><div class="dialog-actions">${cancelButton}<button class="button primary" type="submit">保存组件</button></div></form>`);
  }
  function setListing(id, listed) {
    try { StationComponents.update(id, { listed }); }
    catch (error) { notify(error.message); return; }
    closeDialog();
    renderPlugins();
    document.querySelector(`[data-plugin-shelf="${id}"]`)?.focus();
    notify(listed ? '组件已上架。' : '组件已下架，已有卡片不受影响。');
  }
  renderPlugins();
  document.addEventListener('click', event => {
    const button = event.target.closest('button');
    if (!button || !Station.canManageSite()) return;
    const { editPlugin: editId, pluginShelf: shelfId, confirmPluginOff: offId } = button.dataset;
    if (editId) {
      const component = StationComponents.get(editId);
      if (component) editPlugin(component);
    } else if (shelfId) {
      const component = StationComponents.get(shelfId);
      if (!component) return;
      if (!component.listed) setListing(shelfId, true);
      else showDialog(`<h2 id="dialog-title">下架「${e(component.name)}」？</h2><p>用户将无法再新增此组件。已有卡片仍可显示、编辑或重新放置，随时可以重新上架。</p><div class="dialog-actions">${cancelButton}<button class="button danger" type="button" data-confirm-plugin-off="${e(shelfId)}">确认下架</button></div>`);
    } else if (offId) setListing(offId, false);
  });
  dialog.addEventListener('submit', event => {
    const form = event.target;
    if (form.id !== 'plugin-form') return;
    event.preventDefault();
    const data = new FormData(form);
    try { StationComponents.update(form.dataset.id, { name: data.get('name'), detail: data.get('detail'), style: data.get('style'), w: Number(data.get('w')), h: Number(data.get('h')) }); }
    catch (error) {
      $('plugin-form-error').textContent = error.message;
      $('plugin-form-error').hidden = false;
      return;
    }
    closeDialog();
    renderPlugins();
    document.querySelector(`[data-edit-plugin="${form.dataset.id}"]`)?.focus();
    notify('组件设置已保存。');
  });
}
