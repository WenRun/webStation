import vue from '@vitejs/plugin-vue'
import { defineConfig } from 'vite'

export default defineConfig({
  plugins: [vue()],
  server: {
    // 只在本地开发时代理 API，正式部署由 Spring Boot 同源提供页面和接口。
    proxy: {
      '/api': process.env.WEBSTATION_DEV_API_ORIGIN ?? 'http://127.0.0.1:8080',
    },
  },
})
