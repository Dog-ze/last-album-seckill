<script setup>
import { computed, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { login } from '../api/merchant'
import { useMerchantUserStore } from '../stores/merchant-user'

const router = useRouter()
const route = useRoute()
const store = useMerchantUserStore()
const username = ref('')
const password = ref('')
const errorMessage = ref('')
const loading = ref(false)
const successMessage = computed(() => {
  if (route.query.activated) return '商家账号已启用，请使用账号和密码重新登录。'
  if (route.query.applied) return '申请已提交，请登录查看审核状态。'
  return ''
})

async function handleLogin() {
  errorMessage.value = ''
  if (!username.value.trim() || !password.value) { errorMessage.value = '请输入账号和密码'; return }
  loading.value = true
  try {
    const result = await login({ username: username.value.trim(), password: password.value })
    if (!['MERCHANT_APPLICANT', 'MERCHANT'].includes(result.data.role)) {
      errorMessage.value = '该账号不是商家账号，请前往粉丝端或管理端登录'
      return
    }
    store.setLogin(result.data)
    router.replace(result.data.role === 'MERCHANT' ? '/dashboard' : '/application-status')
  } catch (error) { errorMessage.value = error.message } finally { loading.value = false }
}
</script>

<template>
  <main class="portal"><div class="auth-shell">
    <div class="top-brand"><i class="brand-square">L</i> LAST 商家中心</div>
    <section class="panel">
      <h1>商家登录</h1><p class="panel-intro">登录后查看入驻审核进度，或进入商家后台。</p>
      <p v-if="successMessage" class="alert">{{ successMessage }}</p>
      <form @submit.prevent="handleLogin">
        <label class="field"><span>账号</span><input v-model="username" autocomplete="username" placeholder="请输入商家账号" /></label>
        <label class="field"><span>密码</span><input v-model="password" type="password" autocomplete="current-password" placeholder="请输入密码" /></label>
        <p class="error">{{ errorMessage }}</p>
        <button class="primary" :disabled="loading" type="submit">{{ loading ? '登录中…' : '登录商家中心' }}</button>
      </form>
      <p class="tip">还没有商家账号？<RouterLink to="/apply">申请入驻</RouterLink></p>
    </section>
  </div></main>
</template>
