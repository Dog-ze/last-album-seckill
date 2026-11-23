<script setup>
import { onMounted, ref } from 'vue'
import AdminLayout from '../components/AdminLayout.vue'
import { approveActivity, getPendingActivities, rejectActivity } from '../api/admin'

const activities = ref([])
const errorMessage = ref('')
const successMessage = ref('')
const rejectId = ref(null)
const rejectReason = ref('')
const processingId = ref(null)

async function loadActivities() {
  errorMessage.value = ''
  try {
    activities.value = (await getPendingActivities(listPage.value)).data
  } catch (error) {
    errorMessage.value = error.message
  }
}

async function approve(activity) {
  if (!window.confirm(`确认通过“${activity.name}”的活动审核吗？`)) return
  processingId.value = activity.id
  errorMessage.value = ''
  successMessage.value = ''

  try {
    await approveActivity(activity.id)
    successMessage.value = `“${activity.name}”已审核通过，等待商家设置时间并发布`
    await loadActivities()
  } catch (error) {
    errorMessage.value = error.message
  } finally {
    processingId.value = null
  }
}

function startReject(activity) {
  rejectId.value = activity.id
  rejectReason.value = ''
  successMessage.value = ''
}

function cancelReject() {
  rejectId.value = null
  rejectReason.value = ''
}

async function confirmReject() {
  if (!rejectReason.value.trim()) {
    errorMessage.value = '请填写驳回原因'
    return
  }

  processingId.value = rejectId.value
  errorMessage.value = ''
  try {
    await rejectActivity(rejectId.value, rejectReason.value.trim())
    successMessage.value = '活动审核已驳回'
    cancelReject()
    await loadActivities()
  } catch (error) {
    errorMessage.value = error.message
  } finally {
    processingId.value = null
  }
}

onMounted(loadActivities)
const listPage = ref(0)
const pageChanging = ref(false)
async function changeListPage(delta) {
  if (pageChanging.value) return
  pageChanging.value = true
  listPage.value = Math.max(0, listPage.value + delta)
  try { await loadActivities() } finally { pageChanging.value = false }
}
</script>

<template>
  <nav aria-label="列表分页" style="display:flex;gap:12px;align-items:center;padding:12px 24px;background:white">
    <button :disabled="listPage === 0 || pageChanging" @click="changeListPage(-1)">上一页</button>
    <span>第 {{ listPage + 1 }} 页 · 每页最多 50 条</span>
    <button :disabled="activities.length < 50 || pageChanging" @click="changeListPage(1)">下一页</button>
  </nav>
  <AdminLayout>
    <main class="content">
      <div class="page-title">
        <div>
          <h1>活动审核</h1>
          <p>核对专辑、价格、库存及抢购规则；审核通过后由商家设置开售与结束时间并发布。</p>
        </div>
        <button class="outline" @click="loadActivities">刷新列表</button>
      </div>

      <p v-if="successMessage" class="notice">{{ successMessage }}</p>
      <p v-if="errorMessage" class="error">{{ errorMessage }}</p>

      <section class="card">
        <table v-if="activities.length" class="review-table">
          <thead>
            <tr><th>活动</th><th>价格与库存</th><th>限购与付款</th><th>时间安排</th><th>操作</th></tr>
          </thead>
          <tbody>
            <tr v-for="activity in activities" :key="activity.id">
              <td><strong>{{ activity.name }}</strong><small>活动编号 #{{ activity.id }}<br>关联专辑 #{{ activity.albumId }}</small></td>
              <td><strong>¥{{ activity.price }}</strong><small>总库存：{{ activity.totalStock }}</small></td>
              <td>每人限购 {{ activity.purchaseLimit }} 件<small>付款时限：{{ activity.paymentTimeoutMinutes }} 分钟</small></td>
              <td>发布时设置<small>由商家在审核通过后填写</small></td>
              <td>
                <div class="actions"><button class="primary" :disabled="processingId === activity.id" @click="approve(activity)">通过</button><button class="outline" :disabled="processingId === activity.id" @click="startReject(activity)">驳回</button></div>
                <div v-if="rejectId === activity.id" class="reject-box" style="margin-top: 12px">
                  <strong>填写驳回原因</strong>
                  <textarea v-model="rejectReason" maxlength="500" placeholder="例如：请核实专辑价格与库存信息"></textarea>
                  <div class="reject-actions"><button class="outline" @click="cancelReject">取消</button><button class="primary warning" :disabled="processingId === activity.id" @click="confirmReject">确认驳回</button></div>
                </div>
              </td>
            </tr>
          </tbody>
        </table>
        <div v-else class="empty">当前没有待审核活动。</div>
      </section>
    </main>
  </AdminLayout>
</template>
