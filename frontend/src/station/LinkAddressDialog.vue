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
  <dialog ref="dialog" class="dialog" :aria-labelledby="titleId" :aria-describedby="introId" @close="emit('dismiss')">
    <h2 :id="titleId">{{ choice.title }}</h2>
    <div :id="introId" class="dialog-body">
      <p v-if="notice">{{ notice }}</p>
      <p v-if="choice.options.length">仅本次打开所选地址，不改变当前网络模式。</p>
    </div>
    <div class="dialog-actions">
      <button class="button" type="button" autofocus @click="dialog?.close()">取消</button>
      <a v-for="option in choice.options" :key="option.mode" class="button" :href="option.url" target="_blank" rel="noopener noreferrer"
        @click="dialog?.close()">打开{{ networkLabels[option.mode] }}地址</a>
    </div>
  </dialog>
</template>
