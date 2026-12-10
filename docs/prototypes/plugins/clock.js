'use strict';

(() => {
  function clock(format, now = new Date()) {
    const options = { hour: '2-digit', minute: '2-digit', hourCycle: format === '12' ? 'h12' : 'h23' };
    return {
      time: new Intl.DateTimeFormat('zh-CN', options).format(now),
      date: `${new Intl.DateTimeFormat('zh-CN', { month: 'long', day: 'numeric' }).format(now)} · ${new Intl.DateTimeFormat('zh-CN', { weekday: 'long' }).format(now)}`,
    };
  }
  StationComponents.register({
    id: 'clock', version: '1.0.0', name: '时钟', detail: '当地时间和日期', icon: 'clock', w: 8, h: 2, minW: 6, minH: 1, style: 'dark',
    publicDescription: '卡片在已保存布局中时，访客也能看到。',
    fields: card => `<label class="field">时间格式<select name="format"><option value="24">24 小时制</option><option value="12"${card?.format === '12' ? ' selected' : ''}>12 小时制</option></select></label>`,
    normalize(record) {
      if (record.format !== '24' && record.format !== '12') throw new Error('请选择有效的时间格式。');
      return { format: record.format };
    },
    publicFields: card => ({ format: card.format }),
    summary: (card, { e }) => `<span>${e(card.format)} 小时制 · 当地时间</span>`,
    tileClass: small => small ? 'tile--short' : '',
    render(card, { title, api: { e } }) {
      const value = clock(card.format);
      return `${title}<div class="clock-time" data-clock-time="${e(card.id)}">${e(value.time)}</div><p class="tile-desc" data-clock-date>${e(value.date)}</p>`;
    },
    refresh(tile, card, now) {
      const value = clock(card.format, now);
      const time = tile.querySelector('[data-clock-time]');
      const date = tile.querySelector('[data-clock-date]');
      if (time && time.textContent !== value.time) time.textContent = value.time;
      if (date && date.textContent !== value.date) date.textContent = value.date;
    },
  });
})();
