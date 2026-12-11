<script setup>
import { ref } from 'vue'
import { useRouter } from 'vue-router'
import { login } from '../../api/auth'
import { useUserStore } from '../../stores/user'

const router = useRouter()
const userStore = useUserStore()
const username = ref('')
const password = ref('')
const errorMessage = ref('')
const loading = ref(false)

async function handleLogin() {
  errorMessage.value = ''
  if (!username.value.trim() || !password.value) {
    errorMessage.value = '请输入账号和密码'
    return
  }
  loading.value = true
  try {
    const result = await login({ username: username.value.trim(), password: password.value })
    if (result.data.role !== 'FAN') {
      errorMessage.value = '该账号不是粉丝账号，请前往对应的商家端或管理端登录'
      return
    }
    if (userStore.setLogin(result.data)) await router.replace('/profile')
  } catch (error) {
    errorMessage.value = error.message
  } finally {
    loading.value = false
  }
}
</script>

<template>
  <main class="fan-page">
    <div class="shell">
      <div class="brand"><i class="record-mark" /> LAST</div>
      <div class="album-hero" aria-hidden="true" />
      <header class="auth-intro">
        <h1>登录后开始关注</h1>
        <p class="subtitle">查看限量实体专辑与后续抢购活动。</p>
      </header>
      <section class="auth-card">
        <form @submit.prevent="handleLogin">
          <label class="field"><span>账号</span><input v-model="username" autocomplete="username" placeholder="请输入账号" /></label>
          <label class="field"><span>密码</span><input v-model="password" type="password" autocomplete="current-password" placeholder="请输入密码" /></label>
          <p class="form-error">{{ errorMessage }}</p>
          <button class="primary-button" :disabled="loading" type="submit">{{ loading ? '登录中…' : '登录' }}</button>
        </form>
        <p class="switch-link">还没有账号？<RouterLink to="/register">注册粉丝账号</RouterLink></p>
      </section>
    </div>
  </main>
</template>
