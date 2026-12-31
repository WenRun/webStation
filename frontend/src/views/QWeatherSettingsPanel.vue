<script setup lang="ts">
import type { QWeatherDraft } from '../app/api'
defineProps<{ busy: boolean; keySet: boolean }>()
const weather = defineModel<QWeatherDraft>({ required: true })
defineEmits<{ save: [] }>()
</script>
<template>
  <section class="panel setting-card media-storage" aria-labelledby="weather-title">
    <h2 id="weather-title">天气服务 · 和风天气</h2>
    <p>启用后，天气组件使用和风天气。密钥仅保存在服务端，留空沿用已保存密钥。</p>
    <label class="inline storage-check"><input v-model="weather.enabled" type="checkbox" :disabled="busy" /> 启用和风天气</label>
    <div class="storage-fields">
      <div class="field">
        <label for="weather-host">API Host</label>
        <input id="weather-host" v-model="weather.host" maxlength="253" placeholder="例如 abc123.qweatherapi.com"
          autocomplete="off" :disabled="busy" />
        <p class="small-note">填写和风控制台「设置」中的专属 API Host，不含 https:// 或路径。</p>
      </div>
      <div class="field">
        <label for="weather-key">API Key</label>
        <input id="weather-key" v-model="weather.key" type="password" maxlength="256" autocomplete="new-password"
          :placeholder="keySet ? '已配置 · 留空保持不变' : '输入 API Key'" :disabled="busy" />
      </div>
      <div class="field">
        <label for="weather-limit">每分钟请求上限</label>
        <input id="weather-limit" v-model.number="weather.perMinute" type="number" min="1" max="6000" step="1" :disabled="busy" />
        <p class="small-note">按本站发出的和风请求计数，包含城市搜索和失败请求。请按控制台额度设置。缓存命中不计数。</p>
      </div>
    </div>
    <button class="button primary" type="button" :disabled="busy" @click="$emit('save')">保存天气配置</button>
  </section>
</template>
