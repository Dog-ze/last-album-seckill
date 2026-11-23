<script setup>
import { onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { getApplication, logout, resubmitApplication } from '../api/merchant'
import { useMerchantUserStore } from '../stores/merchant-user'

const router = useRouter()
const store = useMerchantUserStore()
const form = reactive({ merchantName: '', contactName: '', contactPhone: '', description: '' })
const errorMessage = ref('')
const loading = ref(false)
const loadingData = ref(true)

onMounted(async () => {
  try {
    const application = (await getApplication()).data
    if (application.status !== 'REJECTED') {
      router.replace('/application-status')
      return
    }
    form.merchantName = application.merchantName
    form.contactName = application.contactName
    form.contactPhone = application.contactPhone
    form.description = application.description
  } catch (error) {
    errorMessage.value = error.message
  } finally {
    loadingData.value = false
  }
})

async function handleResubmit() {
  errorMessage.value = ''
  if (Object.values(form).some((value) => !value.trim())) {
    errorMessage.value = '请完整填写所有信息'
    return
  }
  loading.value = true
  try {
    await resubmitApplication({ ...form })
    router.replace('/application-status')
  } catch (error) {
    errorMessage.value = error.message
  } finally {
    loading.value = false
  }
}

async function handleLogout() {
  try { await logout() } finally { store.clearLogin(); router.replace('/login') }
}
</script>

<template>
  <header class="nav"><div class="nav-left"><i class="brand-square">L</i> LAST 商家中心</div><div class="nav-right"><span>{{ store.user?.username }}</span><button class="text-button" @click="handleLogout">退出登录</button></div></header>
  <main class="workspace">
    <div class="workspace-title"><h1>修改入驻资料</h1><p>请根据驳回原因修改资料，重新提交后将再次进入平台审核。</p></div>
    <section class="status-card">
      <p v-if="loadingData" class="panel-intro">正在加载原申请资料…</p>
      <form v-else @submit.prevent="handleResubmit">
        <label class="field"><span>商家名称</span><input v-model="form.merchantName" placeholder="商家名称" /></label>
        <div class="form-grid"><label class="field"><span>联系人</span><input v-model="form.contactName" placeholder="联系人姓名" /></label><label class="field"><span>联系电话</span><input v-model="form.contactPhone" placeholder="联系电话" /></label></div>
        <label class="field"><span>商家简介</span><textarea v-model="form.description" placeholder="说明经营范围和计划上架的专辑类型" /></label>
        <p class="error">{{ errorMessage }}</p>
        <div class="status-actions"><button class="secondary" type="button" @click="router.back()">取消</button><button class="primary" :disabled="loading" type="submit">{{ loading ? '提交中…' : '重新提交审核' }}</button></div>
      </form>
    </section>
  </main>
</template>
