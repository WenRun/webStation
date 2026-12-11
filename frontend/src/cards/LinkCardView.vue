<script setup lang="ts">
// 只负责呈现，不根据内外网地址发起请求或生成可点击的预览链接。
defineProps<{ title: string; variant: string; config?: Record<string, unknown> }>()
</script>

<template>
  <div class="link-card" :data-style="variant">
    <svg viewBox="0 0 24 24" width="22" height="22" aria-hidden="true" fill="none" stroke="currentColor" stroke-width="1.75" stroke-linecap="round">
      <path d="M10 13.5a4 4 0 0 0 5.7 0l3-3a4 4 0 0 0-5.7-5.7l-1.3 1.3M14 10.5a4 4 0 0 0-5.7 0l-3 3a4 4 0 0 0 5.7 5.7l1.3-1.3" />
    </svg>
    <strong>{{ title }}</strong>
  </div>
</template>

<style scoped>
.link-card { display: flex; align-items: center; gap: 10px; min-width: 0; min-height: 48px; height: 100%; padding: 10px 14px;
  border: 1px solid #c6d0df; border-radius: 12px; background: #f7faff; color: #17263c; }
.link-card[data-style="soft"] { background: #e1edf9; color: #172f57; }
.link-card[data-style="dark"] { background: #27374f; border-color: #27374f; color: #fff; }
.link-card svg { flex-shrink: 0; }
.link-card strong { min-width: 0; overflow-wrap: anywhere; line-height: 1.2;
  display: -webkit-box; -webkit-box-orient: vertical; -webkit-line-clamp: 2; overflow: hidden; }
</style>
