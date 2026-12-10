'use strict';

(() => {
  const icons = { link: '链接', drive: '存储', image: '相册', wifi: '网络', note: '文档', code: '代码' };
  const resolveIcon = icon => Object.hasOwn(icons, icon) ? icon : 'link';
  StationComponents.register({
    id: 'link', version: '1.0.0', name: '链接', detail: '网站或服务入口', icon: 'link', w: 6, h: 1, minW: 4, minH: 1, style: 'light',
    publicDescription: '已放置并保存的卡片会对访客显示。外网地址公开，内网地址不公开。',
    compact: true,
    resolveIcon,
    fields(card, { e }) {
      return `<div class="card-form-pair"><label class="field">内网地址<input name="lan" placeholder="https://…" value="${e(card?.lan)}" maxlength="2048"></label><label class="field">外网地址<input name="wan" placeholder="https://…" value="${e(card?.wan)}" maxlength="2048"></label></div><div class="card-form-pair"><label class="field">备注<input name="note" maxlength="200" value="${e(card?.note)}"></label><label class="field">图标<select name="icon">${Object.entries(icons).map(([id, label]) => `<option value="${id}"${card?.icon === id ? ' selected' : ''}>${e(label)}</option>`).join('')}</select></label></div><p class="small-note">内网和外网地址至少填写一个，只接受 HTTP 或 HTTPS。</p>`;
    },
    normalize(record, { fieldText, validURL }) {
      const addressError = '请输入至少一个有效的 HTTP 或 HTTPS 地址。';
      const lan = fieldText(record.lan, 2048, addressError, true);
      const wan = fieldText(record.wan, 2048, addressError, true);
      if (!(lan || wan) || !validURL(lan) || !validURL(wan)) throw new Error(addressError);
      return { lan, wan, note: fieldText(record.note, 200, '备注最多 200 字。', true), icon: resolveIcon(record.icon) };
    },
    publicFields(card, { validURL }) {
      return { icon: resolveIcon(card.icon), note: card.note, wan: validURL(card.wan) ? card.wan : '' };
    },
    summary(card, { e }) {
      return `${card.lan ? `<div class="address"><span>内网</span>${e(card.lan)}</div>` : ''}${card.wan ? `<div class="address"><span>外网</span>${e(card.wan)}</div>` : ''}`;
    },
    tileClass: small => small ? 'tile-short-link' : 'tile-tall-link',
    render(card, { guest, api: { e, svg, iconTile } }) {
      const note = card.note ? `<div class="tile-desc link-note">${e(card.note)}</div>` : '';
      const meta = `<div class="link-row">${iconTile(card)}<div class="tile-meta"><strong class="tile-name">${e(card.name)}</strong>${note}</div></div>`;
      const main = `<button type="button" class="tile-go" data-go="${e(card.id)}" aria-label="打开${e(card.name)}">${meta}</button>`;
      const more = !guest && card.lan && card.wan ? `<button class="tile-action" type="button" data-addresses="${e(card.id)}" aria-label="选择${e(card.name)}的地址">${svg('more')}</button>` : '';
      return `<div class="tile-top">${main}${more}</div>`;
    },
  });
})();
