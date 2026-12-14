import { createApp } from 'vue'
import { createPinia } from 'pinia'
import App from './App.vue'
import router from './router'
// Element Plus 官方暗色变量：让 ElMessage/下拉/气泡确认等 teleport 到 body 的组件跟随暗色主题
// （html.dark 挂在 index.html 上，避免首帧闪白；页面内已手动 :deep() 覆盖的组件不受影响）
import 'element-plus/theme-chalk/dark/css-vars.css'
import 'element-plus/es/components/message/style/css'
import 'element-plus/es/components/message-box/style/css'
import '@/styles/index.css'

const app = createApp(App)

app.use(createPinia())
app.use(router)

app.mount('#app')
