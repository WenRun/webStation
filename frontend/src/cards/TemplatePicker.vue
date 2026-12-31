<script setup lang="ts">
import { computed, ref } from 'vue'
import type { CardTemplate } from '../app/api'
import StationIcon from '../app/StationIcon.vue'
import { matchesTemplate } from './catalog'
import TemplatePreview from './TemplatePreview.vue'

const props = defineProps<{ templates: CardTemplate[]; draggableCards?: boolean; disabled?: boolean }>()
const emit = defineEmits<{ choose: [template: CardTemplate]; drag: [event: PointerEvent, template: CardTemplate] }>()
const query = ref('')
const expanded = ref<string | undefined>(props.templates[0]?.type)
const groups = computed(() => {
  const result = new Map<string, CardTemplate[]>()
  for (const t of props.templates.filter(t => matchesTemplate(t, query.value))) {
    if (!result.has(t.type)) result.set(t.type, [])
    result.get(t.type)!.push(t)
  }
  return [...result].map(([type, items]) => ({ type, name: items[0]!.category ?? items[0]!.name, items }))
})
function toggle(type: string) {
  expanded.value = expanded.value === type ? undefined : type
}
</script>
<template>
  <div class="template-picker">
    <label class="search">
      <StationIcon name="search" />
      <input v-model="query" type="search" aria-label="搜索组件" placeholder="搜索组件" maxlength="80" />
    </label>
    <p v-if="!groups.length" class="small-note">{{ query ? '没有匹配的组件。' : '暂无可添加的组件。' }}</p>
    <div v-if="!query" class="category-list" aria-label="组件分类">
      <button v-for="group in groups" :key="group.type" type="button" class="group-toggle"
        :aria-expanded="expanded === group.type" @click="toggle(group.type)">
        {{ group.name }}<small>{{ group.items.length }}</small>
      </button>
    </div>
    <section v-for="group in groups" :key="group.type">
      <p v-if="query" class="lib-heading">{{ group.name }} · {{ group.items.length }}</p>
      <div v-if="query || expanded === group.type" class="template-choices">
        <button v-for="item in group.items" :key="item.templateId ?? item.type" type="button" class="template-choice"
          :class="{ movable: draggableCards }" :disabled="disabled" :title="item.description"
          :aria-label="'新建' + item.name + '卡'" :aria-description="item.description"
          @pointerdown="draggableCards && emit('drag', $event, item)" @click="emit('choose', item)">
          <TemplatePreview :template="item" />
          <strong>{{ item.name }}</strong>
          <span class="choice-meta"><span v-if="item.recommended">推荐</span>{{ item.defaultSize.w }}×{{ item.defaultSize.h }}<StationIcon name="add" /></span>
          <small v-if="!draggableCards">{{ item.description }}</small>
        </button>
      </div>
    </section>
  </div>
</template>
<style scoped>
.template-picker { grid-column:1/-1; min-width:0; }
.category-list { display:flex; gap:4px; flex-wrap:wrap; margin:8px 0; }
.group-toggle { flex:auto; display:flex; align-items:center; justify-content:center; padding:7px 4px; gap:3px; color:var(--muted); font-weight:650; font-size:12px; background:var(--soft); border:0; border-radius:7px; }
.group-toggle small { font-size:10px; font-variant-numeric:tabular-nums; }
.group-toggle[aria-expanded=true] { color:white; background:var(--accent); }
.lib-heading { margin:9px 0 5px; }
.template-choices { display:grid; grid-template-columns:repeat(auto-fill,minmax(min(100%,88px),1fr)); gap:6px; padding-bottom:7px; }
.dialog .template-choices { grid-template-columns:repeat(auto-fill,minmax(min(100%,135px),1fr)); }
.template-choice { display:flex; flex-direction:column; gap:4px; padding:5px; min-width:0; text-align:left; border:1px solid var(--line); background:white; color:inherit; border-radius:10px; font-size:12px; }
.movable { touch-action:pan-y; user-select:none; cursor:grab; }
.template-choice:is(:hover,:focus-visible) { border-color:#639d80; background:#f4faf5; }
.template-choice strong,.template-choice small { overflow-wrap:anywhere; line-height:1.35; }
.choice-meta { display:flex; gap:4px; align-items:center; width:100%; font-size:11px; color:var(--muted); }
.choice-meta span { color:#237454; }
.choice-meta .ico { margin-left:auto; height:16px; width:16px; color:#236149; }
</style>
