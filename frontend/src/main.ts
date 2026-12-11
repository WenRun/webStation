import { createApp } from 'vue'
import App from './App.vue'
import { router } from './app/router'
import './station/station.css'

createApp(App).use(router).mount('#app')
