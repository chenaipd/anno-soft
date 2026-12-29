<script setup lang="ts">
import { reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import type { FormInstance, FormRules } from 'element-plus'
import { ElMessage } from 'element-plus'
import { User, Lock } from '@element-plus/icons-vue'
import { loginApi } from '@/api/auth'
import { useUserStore } from '@/stores/user'
import { IS_DEMO } from '@/demo/isDemo'

const router = useRouter()
const route = useRoute()
const userStore = useUserStore()

const formRef = ref<FormInstance>()
const loading = ref(false)
const form = reactive({
  username: IS_DEMO ? 'Demo 访客' : 'admin',
  password: IS_DEMO ? 'demo123' : '',
})

const rules: FormRules = {
  username: [{ required: true, message: '请输入用户名', trigger: 'blur' }],
  password: [{ required: true, message: '请输入密码', trigger: 'blur' }],
}

async function onLogin() {
  await formRef.value?.validate()
  loading.value = true
  try {
    const result = await loginApi(form)
    userStore.setLogin(result.token, {
      userId: 1,
      username: result.username,
    })
    ElMessage.success('登录成功')
    const redirect = (route.query.redirect as string) || '/dashboard/index'
    router.push(redirect)
  } finally {
    loading.value = false
  }
}
</script>

<template>
  <div class="login-page">
    <!-- 全页背景：主页同款 KV 夜景 + 压暗渐变 -->
    <div class="login-bg" aria-hidden="true"></div>

    <!-- 顶部导航：与全站一致 -->
    <header class="nav">
      <RouterLink to="/" class="nav-brand">Anno<span>Soft</span></RouterLink>
      <nav class="nav-links">
        <RouterLink to="/ai-chat">AI 聊天</RouterLink>
        <RouterLink to="/dashboard">进入系统</RouterLink>
      </nav>
    </header>

    <!-- 玻璃拟态登录卡 -->
    <main class="login-main">
      <div class="login-card">
        <p class="kicker">Welcome back</p>
        <h1 class="login-title">
          <span class="t-anon">Anno</span><span class="t-soyo">Soft</span>
        </h1>
        <el-form ref="formRef" :model="form" :rules="rules" size="large" @keyup.enter="onLogin">
          <el-form-item prop="username">
            <el-input v-model="form.username" placeholder="用户名">
              <template #prefix><el-icon><User /></el-icon></template>
            </el-input>
          </el-form-item>
          <el-form-item prop="password">
            <!-- autocomplete=new-password：阻止 Chrome 密码管理器自动填充
                （登录框 autofill 会用 !important 强制白底，禁用比样式覆盖干净） -->
            <el-input v-model="form.password" type="password" placeholder="密码" show-password
              autocomplete="new-password">
              <template #prefix><el-icon><Lock /></el-icon></template>
            </el-input>
          </el-form-item>
          <el-form-item>
            <button class="login-btn" type="button" :disabled="loading" @click="onLogin">
              {{ loading ? '登录中…' : '登 录' }}
            </button>
          </el-form-item>
        </el-form>
        <div class="login-tip">
          <template v-if="IS_DEMO">
            在线演示模式已预填访客账号，直接点击登录即可进入控制台
          </template>
          <template v-else>
            演示账号 <code>admin</code> / <code>admin123</code>
          </template>
        </div>
      </div>
    </main>
  </div>
</template>

<style scoped>
.login-page {
  min-height: 100vh;
  display: flex;
  flex-direction: column;
  color: #f5f5f7;
}

/* 全页背景：主页同款暗色渐变（登录页居中构图，压暗稍重聚焦卡片） */
.login-bg {
  position: fixed;
  inset: 0;
  background: linear-gradient(160deg, #101018 0%, #16162a 45%, #101a2c 100%);
  z-index: -1;
}

.login-bg::after {
  content: '';
  position: absolute;
  inset: 0;
  background: linear-gradient(
    180deg,
    rgba(11, 11, 20, 0.85) 0%,
    rgba(11, 11, 20, 0.68) 40%,
    rgba(11, 11, 20, 0.9) 100%
  );
}

/* ---------- 顶部导航：主页同款 ---------- */
.nav {
  display: flex;
  align-items: center;
  justify-content: space-between;
  max-width: 1080px;
  width: 100%;
  margin: 0 auto;
  padding: 24px 32px;
  animation: fade-up 0.6s ease both;
}

.nav-brand {
  font-size: 20px;
  font-weight: 700;
  letter-spacing: 1px;
  color: #f5f5f7;
  text-decoration: none;
}

.nav-brand span {
  background: linear-gradient(135deg, #ff4d6d, #6ec6e8);
  -webkit-background-clip: text;
  background-clip: text;
  color: transparent;
}

.nav-links {
  display: flex;
  gap: 28px;
}

.nav-links a {
  color: #9a9ab0;
  text-decoration: none;
  font-size: 14px;
  transition: color 0.2s ease;
}

.nav-links a:hover {
  color: #f5f5f7;
}

/* ---------- 登录卡 ---------- */
.login-main {
  flex: 1;
  display: flex;
  align-items: center;
  justify-content: center;
  padding: 0 32px 48px;
}

.login-card {
  width: 400px;
  padding: 40px 36px;
  border-radius: 24px;
  background: rgba(255, 255, 255, 0.04);
  border: 1px solid rgba(255, 255, 255, 0.08);
  backdrop-filter: blur(14px);
  animation: fade-up 0.7s 0.1s ease both;
}

.kicker {
  font-size: 12px;
  letter-spacing: 3px;
  text-transform: uppercase;
  color: #6b6b85;
  margin-bottom: 10px;
  text-align: center;
}

/* 标题：双色渐变（anon × soyo，与主页欢迎区同款） */
.login-title {
  font-size: 34px;
  font-weight: 800;
  letter-spacing: 1px;
  text-align: center;
  margin-bottom: 30px;
}

.t-anon {
  background: linear-gradient(135deg, #ff8fab, #ff2e63);
  -webkit-background-clip: text;
  background-clip: text;
  color: transparent;
}

.t-soyo {
  background: linear-gradient(135deg, #a5e8f5, #4d9de0);
  -webkit-background-clip: text;
  background-clip: text;
  color: transparent;
}

/* 输入框暗色化：用 EP 官方 CSS 变量整体覆盖（对密码框的后缀眼睛图标/光标等一并生效） */
.login-card :deep(.el-input) {
  --el-input-bg-color: transparent;
  --el-input-border-color: rgba(255, 255, 255, 0.1);
  --el-input-hover-border-color: rgba(255, 255, 255, 0.2);
  --el-input-focus-border-color: rgba(255, 143, 171, 0.55);
  --el-input-text-color: #f5f5f7;
  --el-input-placeholder-color: #6b6b85;
  --el-input-icon-color: #9a9ab0;
  --el-input-icon-hover-color: #f5f5f7;
}

.login-card :deep(.el-input__wrapper) {
  background: rgba(255, 255, 255, 0.04);
  border-radius: 12px;
  transition: box-shadow 0.2s ease;
}

/* EP 的边框/焦点环都画在 wrapper 的 box-shadow 上，改 box-shadow 而不是加 border（避免高度不一致） */
.login-card :deep(.el-input__wrapper:not(.is-focus)) {
  box-shadow: 0 0 0 1px rgba(255, 255, 255, 0.1) inset;
}

.login-card :deep(.el-input__wrapper:hover:not(.is-focus)) {
  box-shadow: 0 0 0 1px rgba(255, 255, 255, 0.2) inset;
}

.login-card :deep(.el-input__wrapper.is-focus) {
  box-shadow:
    0 0 0 1px rgba(255, 143, 171, 0.55) inset,
    0 0 0 3px rgba(255, 77, 109, 0.12);
}

.login-card :deep(.el-input__inner) {
  caret-color: #ff8fab;
}

.login-card :deep(.el-input__prefix),
.login-card :deep(.el-input__suffix) {
  color: #9a9ab0;
}

/* 登录按钮：anon 粉渐变，hover 上浮（全站按钮统一配方） */
.login-btn {
  width: 100%;
  padding: 12px 0;
  border: none;
  border-radius: 12px;
  font-size: 15px;
  font-weight: 600;
  letter-spacing: 4px;
  color: #fff;
  background: linear-gradient(135deg, #ff8fab, #ff2e63);
  cursor: pointer;
  transition: transform 0.2s ease, box-shadow 0.35s ease, opacity 0.2s ease;
}

.login-btn:hover:not(:disabled) {
  transform: translateY(-2px);
  box-shadow: 0 14px 34px -12px rgba(255, 77, 109, 0.55);
}

.login-btn:disabled {
  opacity: 0.6;
  cursor: wait;
}

/* 演示账号提示：tag 配方 */
.login-tip {
  text-align: center;
  color: #6b6b85;
  font-size: 12px;
}

.login-tip code {
  padding: 2px 6px;
  background: rgba(255, 255, 255, 0.08);
  border-radius: 5px;
  color: #9a9ab0;
}

@keyframes fade-up {
  from {
    opacity: 0;
    transform: translateY(16px);
  }

  to {
    opacity: 1;
    transform: translateY(0);
  }
}

@media (prefers-reduced-motion: reduce) {
  .nav,
  .login-card {
    animation: none;
  }
}
</style>
