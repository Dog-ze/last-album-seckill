<script setup>
import { ref } from 'vue'
import { useRouter } from 'vue-router'
import { register } from '../../api/auth'

const router = useRouter()
const username = ref('')
const password = ref('')
const confirmPassword = ref('')
const errorMessage = ref('')
const loading = ref(false)

async function handleRegister() {
  errorMessage.value = ''
  if (username.value.trim().length < 3) { errorMessage.value = '账号至少需要 3 个字符'; return }
  if (password.value.length < 6) { errorMessage.value = '密码至少需要 6 个字符'; return }
  if (password.value !== confirmPassword.value) { errorMessage.value = '两次输入的密码不一致'; return }
  loading.value = true
  try {
    await register({ username: username.value.trim(), password: password.value })
    router.replace('/login')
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
        <h1>注册粉丝账号</h1>
        <p class="subtitle">创建账号后即可关注喜欢的限定专辑。</p>
      </header>
      <section class="auth-card">
        <form @submit.prevent="handleRegister">
          <label class="field"><span>账号</span><input v-model="username" autocomplete="username" placeholder="3 至 50 个字符" /></label>
          <label class="field"><span>密码</span><input v-model="password" type="password" autocomplete="new-password" placeholder="至少 6 个字符" /></label>
          <label class="field"><span>确认密码</span><input v-model="confirmPassword" type="password" autocomplete="new-password" placeholder="再次输入密码" /></label>
          <p class="form-error">{{ errorMessage }}</p>
          <button class="primary-button" :disabled="loading" type="submit">{{ loading ? '注册中…' : '注册并前往登录' }}</button>
        </form>
        <p class="switch-link">已经有账号？<RouterLink to="/login">直接登录</RouterLink></p>
      </section>
    </div>
  </main>
</template>
