<script setup lang="ts">
import { ref } from 'vue'
import AppDialog from './AppDialog.vue'

withDefaults(defineProps<{ title: string; message: string; confirmLabel?: string; danger?: boolean; busy?: boolean }>(), {
  confirmLabel: '确认', danger: false, busy: false,
})
const emit = defineEmits<{ confirm: []; cancel: [] }>()
const dialog = ref<InstanceType<typeof AppDialog>>()
</script>

<template>
  <!-- 破坏性或不可撤销操作的二次确认；初始焦点落在「取消」上，避免回车直接执行。 -->
  <AppDialog ref="dialog" :title="title" :description="message" @close="emit('cancel')">
    <template #actions>
      <button class="button" type="button" autofocus @click="dialog?.close()">取消</button>
      <button class="button" :class="danger ? 'danger' : 'primary'" type="button" :disabled="busy" @click="emit('confirm')">
        {{ confirmLabel }}
      </button>
    </template>
  </AppDialog>
</template>
