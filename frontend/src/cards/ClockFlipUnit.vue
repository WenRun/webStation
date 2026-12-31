<script setup lang="ts">
import { ref, watch, onBeforeUnmount } from 'vue'
const props = defineProps<{ value: string; minute: number }>()
const front = ref<HTMLElement>()
const back = ref<HTMLElement>()
const previous = ref(props.value)
let animations: Animation[] = []
watch(() => props.value, (value, old) => {
  animations.forEach(a => a.cancel())
  previous.value = old
  if (!front.value?.animate || !back.value?.animate || window.matchMedia('(prefers-reduced-motion: reduce)').matches) {
    previous.value = value
    return
  }
  animations = [
    front.value.animate([{ transform: 'rotateX(0deg)' }, { transform: 'rotateX(-90deg)' }], { duration: 210, easing: 'ease-in' }),
    back.value.animate([{ transform: 'rotateX(90deg)' }, { transform: 'rotateX(0deg)' }], { delay: 210, duration: 260, easing: 'ease-out' }),
  ]
  const current = animations[1]
  current.onfinish = () => { previous.value = value }
})
onBeforeUnmount(() => animations.forEach(a => a.cancel()))
</script>
<template>
  <div class="flip-unit" aria-hidden="true">
    <i class="upper">{{ value }}</i><i class="lower">{{ previous }}</i>
    <i ref="front" class="upper leaf">{{ previous }}</i><i ref="back" class="lower leaf">{{ value }}</i>
  </div>
</template>
