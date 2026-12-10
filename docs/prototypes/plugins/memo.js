'use strict';

StationComponents.register({
  id: 'memo', version: '1.0.0', name: '便签', detail: '自己的多行笔记', icon: 'note', w: 8, h: 2, minW: 6, minH: 2, style: 'soft',
  publicDescription: '卡片在已保存布局中时，访客可阅读便签全文。',
  fields: (card, { e }) => `<label class="field">便签内容<textarea name="note" maxlength="1000">${e(card?.note)}</textarea></label>`,
  normalize: (record, { fieldText }) => ({ note: fieldText(record.note, 1000, '便签内容最多 1000 字。') }),
  publicFields: card => ({ note: card.note }),
  summary: card => `<span>${card.note ? `${card.note.length} 字 · 多行文本` : '空便签'}</span>`,
  render(card, { title, api: { e } }) {
    return `<div class="tile-top">${title}<button class="text-button compact-memo" type="button" data-read-memo="${e(card.id)}">查看全文</button></div><p class="memo-text">${e(card.note || '暂无内容')}</p>`;
  },
});
