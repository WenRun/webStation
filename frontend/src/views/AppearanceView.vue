<script setup lang="ts">
// 站点配置页：内容与逻辑在 workspace/AppearanceEditor.vue（布局配置页的抽屉共用），本页只负责标题、
// 文档标题和未保存离开的确认。
import { onMounted, onUnmounted, ref, watchEffect } from 'vue'
import { onBeforeRouteLeave } from 'vue-router'
import PageHeading from '../workspace/PageHeading.vue'
import AppearanceEditor from '../workspace/AppearanceEditor.vue'

const editor = ref<InstanceType<typeof AppearanceEditor>>()
watchEffect(() => { document.title = '站点配置 · webStation' })

// 有未保存修改时，路由跳转和关闭页面都要先确认；浏览器的离开提示只能用原生对话框。
function confirmLeave() { return !editor.value?.dirty || window.confirm('站点配置尚未保存，确定离开吗？') }
onBeforeRouteLeave(confirmLeave)
function preventUnload(event: BeforeUnloadEvent) { if (editor.value?.dirty) { event.preventDefault(); event.returnValue = '' } }
onMounted(() => window.addEventListener('beforeunload', preventUnload))
onUnmounted(() => window.removeEventListener('beforeunload', preventUnload))
</script>

<template>
  <PageHeading title="站点配置" />
  <AppearanceEditor ref="editor" />
</template>
