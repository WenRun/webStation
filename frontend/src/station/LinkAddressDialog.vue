<script setup lang="ts">
import { computed, onMounted, ref, useId } from 'vue'
import { missingAddressMessage, type AddressChoice } from '../cards/linkNavigation'
import { networkLabels } from './network'

const props = defineProps<{ choice: AddressChoice }>()
const emit = defineEmits<{ dismiss: [] }>()
const dialog = ref<HTMLDialogElement>()
const titleId = useId()
const introId = useId()
const notice = computed(() => props.choice.missing ? missingAddressMessage(props.choice.missing, props.choice.options) : '')
onMounted(() => dialog.value?.showModal())
</script>

<template>
  <dialog ref="dialog" class="link-dialog" :aria-labelledby="titleId" :aria-describedby="introId" @close="emit('dismiss')">
    <h2 :id="titleId">{{ choice.title }}</h2>
    <div :id="introId">
      <p v-if="notice">{{ notice }}</p>
      <p v-if="choice.options.length">仅本次打开所选地址，不改变当前网络模式。</p>
    </div>
    <div class="link-dialog-actions">
      <button class="outline-link" type="button" autofocus @click="dialog?.close()">取消</button>
      <a v-for="option in choice.options" :key="option.mode" class="outline-link" :href="option.url" target="_blank" rel="noopener noreferrer"
        @click="dialog?.close()">打开{{ networkLabels[option.mode] }}地址</a>
    </div>
  </dialog>
</template>

<style scoped>
.link-dialog { width: min(430px, calc(100% - 32px)); border: 1px solid var(--border); border-radius: 14px; padding: 20px;
  color: inherit; background: #fff; overflow-wrap: anywhere; }
.link-dialog::backdrop { background: #14213666; }
.link-dialog h2 { margin-top: 0; font-size: 1.15rem; }
.link-dialog-actions { display: flex; flex-wrap: wrap; gap: 8px; }
</style>
