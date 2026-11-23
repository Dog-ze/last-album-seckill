<script setup>
import { ref } from 'vue'
import { useRouter } from 'vue-router'
import { login } from '../api/admin'
import { useAdminUserStore } from '../stores/admin-user'

const router = useRouter()
const store = useAdminUserStore()
const username = ref('')
const password = ref('')
const errorMessage = ref('')
const loading = ref(false)

async function handleLogin() {
  errorMessage.value = ''
  if (!username.value.trim() || !password.value) { errorMessage.value = '请输入账号和密码'; return }
  loading.value = true
  try {
    const result = await login({ username: username.value.trim(), password: password.value })
    if (result.data.role !== 'ADMIN') { errorMessage.value = '该账号不是平台管理员账号'; return }
    store.setLogin(result.data)
    router.replace('/dashboard')
  } catch (error) { errorMessage.value = error.message } finally { loading.value = false }
}
</script>

<template>
  <main class="login-page"><section class="login-card">
    <div class="admin-mark">LAST LIMITED ALBUM<strong>平台管理端</strong></div>
    <h1>管理员登录</h1><p class="intro">登录后审核商家入驻申请。</p>
    <form @submit.prevent="handleLogin">
      <label class="field"><span>账号</span><input v-model="username" autocomplete="username" placeholder="请输入管理员账号" /></label>
      <label class="field"><span>密码</span><input v-model="password" type="password" autocomplete="current-password" placeholder="请输入密码" /></label>
      <p class="error">{{ errorMessage }}</p>
      <button class="primary" :disabled="loading" type="submit">{{ loading ? '登录中…' : '登录管理端' }}</button>
    </form>
  </section></main>
</template>
