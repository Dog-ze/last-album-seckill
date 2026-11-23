<script setup>
import { reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { applyMerchant } from '../api/merchant'

const router = useRouter()
const form = reactive({ username: '', password: '', merchantName: '', contactName: '', contactPhone: '', description: '' })
const errorMessage = ref('')
const loading = ref(false)

async function submitApplication() {
  errorMessage.value = ''
  if (Object.values(form).some((value) => !value.trim())) { errorMessage.value = '请完整填写所有信息'; return }
  if (form.username.trim().length < 3) { errorMessage.value = '登录账号至少需要 3 个字符'; return }
  if (form.password.length < 6) { errorMessage.value = '登录密码至少需要 6 个字符'; return }
  loading.value = true
  try {
    await applyMerchant({ ...form, username: form.username.trim() })
    router.replace('/login?applied=1')
  } catch (error) {
    errorMessage.value = error.message
  } finally { loading.value = false }
}
</script>

<template>
  <main class="portal"><div class="auth-shell">
    <div class="top-brand"><i class="brand-square">L</i> LAST 商家中心</div>
    <section class="panel">
      <h1>申请商家入驻</h1>
      <p class="panel-intro">提交后由平台管理员审核。请记住本页设置的登录账号和密码。</p>
      <form @submit.prevent="submitApplication"><div class="form-grid">
        <label class="field"><span>登录账号</span><input v-model="form.username" placeholder="3 至 50 个字符" /></label>
        <label class="field"><span>登录密码</span><input v-model="form.password" type="password" placeholder="至少 6 个字符" /></label>
        <label class="field wide"><span>商家名称</span><input v-model="form.merchantName" placeholder="例如：星光唱片店" /></label>
        <label class="field"><span>联系人</span><input v-model="form.contactName" placeholder="联系人姓名" /></label>
        <label class="field"><span>联系电话</span><input v-model="form.contactPhone" placeholder="联系电话" /></label>
        <label class="field wide"><span>商家简介</span><textarea v-model="form.description" placeholder="说明你计划经营的实体专辑类型。" /></label>
      </div>
      <p class="error">{{ errorMessage }}</p>
      <button class="primary" :disabled="loading" type="submit">{{ loading ? '提交中…' : '提交入驻申请' }}</button></form>
      <p class="tip">已经提交申请？<RouterLink to="/login">登录查看审核状态</RouterLink></p>
    </section>
  </div></main>
</template>
