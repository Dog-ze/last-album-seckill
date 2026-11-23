<script setup>
import { onMounted, ref } from 'vue'
import AdminLayout from '../components/AdminLayout.vue'
import RegistrationTrend from '../components/RegistrationTrend.vue'
import { getPendingMerchantCount, getDashboardRegistrations } from '../api/admin'

const pendingCount = ref('—')
const errorMessage = ref('')
const trendError = ref('')
const trend = ref([])
const loading = ref(true)
async function loadTrend() {
  loading.value = true
  trendError.value = ''
  try { trend.value = (await getDashboardRegistrations()).data }
  catch (error) { trendError.value = error.message }
  finally { loading.value = false }
}
onMounted(() => {
  getPendingMerchantCount().then((result) => { pendingCount.value = result.data }).catch((error) => { errorMessage.value = error.message })
  loadTrend()
})
</script>

<template>
  <AdminLayout><main class="content"><div class="page-title"><div><h1>管理首页</h1><p>查看平台当前需要处理的审核事项。</p></div></div>
    <p v-if="errorMessage" class="error">{{ errorMessage }}</p>
    <div class="stats"><section class="stat"><span>待审核商家</span><strong>{{ pendingCount }}</strong></section><section class="stat"><span>待审核专辑</span><strong>—</strong></section><section class="stat"><span>进行中活动</span><strong>—</strong></section></div>
    <section class="card" style="margin-top: 22px">
      <h2>用户与商家增长趋势</h2>
      <p class="intro">最近 7 天每日新增粉丝用户及商家申请数量（包含各审核状态）。</p>
      <p v-if="loading" class="intro">正在加载统计数据…</p>
      <div v-else-if="trendError"><p class="error">统计数据加载失败：{{ trendError }}</p><button type="button" @click="loadTrend">重试</button></div>
      <RegistrationTrend v-else :data="trend" />
    </section>
  </main></AdminLayout>
</template>
