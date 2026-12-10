'use strict';

StationComponents.register({
  id: 'weather', version: '1.0.0', name: '天气', detail: '为卡片选择城市', icon: 'weather', w: 8, h: 2, minW: 6, minH: 2, style: 'soft',
  publicDescription: '卡片在已保存布局中时，配置的城市和天气对访客可见。',
  fields(card, { e }) {
    return `<div class="card-form-pair"><label class="field">城市<input name="city" value="${e(card?.city)}" maxlength="64" placeholder="例如：上海" required></label><label class="field">温度单位<select name="unit"><option value="C">摄氏度（°C）</option><option value="F"${card?.unit === 'F' ? ' selected' : ''}>华氏度（°F）</option></select></label></div>`;
  },
  normalize(record, { fieldText }) {
    const message = '请为天气卡片填写城市，最多 64 字。';
    const city = fieldText(record.city, 64, message, true);
    if (!city) throw new Error(message);
    if (record.unit !== 'C' && record.unit !== 'F') throw new Error('请选择有效的温度单位。');
    return { city, unit: record.unit };
  },
  publicFields: card => ({ city: card.city, unit: card.unit }),
  summary: (card, { e }) => `<span>${e(card.city)} · °${e(card.unit)}</span>`,
  render(card, { title, api: { e } }) {
    return `<div class="tile-top">${title}<span class="weather-unit">°${e(card.unit)}</span></div><div class="weather-city">${e(card.city)}</div><div class="weather-empty">暂无天气数据</div>`;
  },
});
