<script setup>
import RefundTransferNotices from '../../../shared/RefundTransferNotices.vue'
import request from '../api/request'
import { onBeforeUnmount, onMounted, ref } from 'vue'
import { getRefundRequests, decideRefundRequest } from '../api/refund'

const statuses = {
  PENDING_MERCHANT: '待商家审核',
  MERCHANT_REJECTED: '商家已拒绝',
  PLATFORM_REVIEW: '平台处理中',
  REFUNDED: '已退款',
  PLATFORM_REJECTED: '平台已驳回',
  APPEAL_EXPIRED: '申诉已过期',
}
const size = 20
const status = ref('PENDING_MERCHANT')
const items = ref([])
const page = ref(0)
const total = ref(0)
const totalPages = ref(0)
const loading = ref(false)
const loadError = ref('')
const notice = ref('')
const dialog = ref(null)
const selected = ref(null)
const decision = ref('')
const reason = ref('')
const decisionError = ref('')
const saving = ref(false)
let disposed = false

function isPendingReminder(item) {
  return item.status === 'PENDING_MERCHANT' && Boolean(item.remindedAt)
}

async function loadPage(targetPage = page.value) {
  loading.value = true
  loadError.value = ''
  try {
    const query = { size, status: status.value }
    let result = (await getRefundRequests({ ...query, page: targetPage })).data
    // 审核完本页最后一条待办后，回到仍有数据的页。
    const maxPage = Math.max(0, result.totalPages - 1)
    if (targetPage > maxPage) {
      targetPage = maxPage
      result = (await getRefundRequests({ ...query, page: targetPage })).data
    }
    if (disposed) return
    page.value = targetPage
    items.value = result.items
    total.value = result.total
    totalPages.value = result.totalPages
  } catch (error) {
    if (!disposed) loadError.value = error.message || '退款申请加载失败'
  } finally {
    if (!disposed) loading.value = false
  }
}

function changeFilter() {
  items.value = []
  page.value = 0
  total.value = 0
  totalPages.value = 0
  loadPage(0)
}

function openDecision(item, action) {
  selected.value = item
  decision.value = action
  reason.value = ''
  decisionError.value = ''
  notice.value = ''
  dialog.value.showModal()
}

function cancelDecision(event) {
  if (saving.value) {
    event?.preventDefault()
    return
  }
  dialog.value.close()
}

async function submitDecision() {
  if (!selected.value || saving.value) return
  const normalizedReason = reason.value.trim()
  if (decision.value === 'REJECT' && !normalizedReason) {
    decisionError.value = '请填写拒绝理由'
    return
  }

  saving.value = true
  decisionError.value = ''
  try {
    const { data } = await decideRefundRequest(selected.value.id, decision.value, normalizedReason)
    if (disposed) return
    items.value = items.value.map((item) => item.id === data.id ? data : item)
    notice.value = data.status === 'REFUNDED' ? '已完成模拟退款' : '已拒绝退款申请'
    dialog.value.close()
    await loadPage()
  } catch (error) {
    if (!disposed) decisionError.value = error.message || '保存失败，请重试'
  } finally {
    if (!disposed) saving.value = false
  }
}

function time(value) {
  return value ? value.replace('T', ' ').replace(/\.\d+$/, '') : '—'
}

const fetchNotices = (page) => request.get('/merchant/refund-transfer-notices', { params: { page } })
onMounted(() => loadPage(0))
onBeforeUnmount(() => { disposed = true })
</script>

<template>
  <header class="nav">
    <div class="nav-left"><i class="brand-square">L</i> LAST 商家中心</div>
    <div class="nav-right"><RouterLink class="nav-link" to="/dashboard">返回首页</RouterLink></div>
  </header>

  <main class="workspace refund-workspace">
    <div class="workspace-banner">
      <div class="workspace-title"><h1>退款审核</h1></div>
      <RefundTransferNotices :fetch-page="fetchNotices" />
    </div>

    <section class="management-card panel" aria-labelledby="refund-list-title">
      <div class="section-head refund-controls">
        <h2 id="refund-list-title">退款申请</h2>
        <div class="refund-filters">
          <label class="field">
            <span>退款状态</span>
            <select v-model="status" :disabled="loading || saving" @change="changeFilter">
              <option value="">全部状态</option>
              <option v-for="(label, key) in statuses" :key="key" :value="key">{{ label }}</option>
            </select>
          </label>
          <button class="secondary" type="button" :disabled="loading || saving" @click="loadPage()">刷新</button>
        </div>
      </div>

      <p v-if="notice" role="status">{{ notice }}</p>
      <p v-if="loadError" class="error" role="alert">{{ loadError }}</p>
      <p v-if="loading" class="empty" role="status">正在加载退款申请…</p>
      <p v-else-if="!items.length && !loadError" class="empty">当前没有符合条件的退款申请。</p>

      <div v-if="items.length" class="refund-table">
        <table>
          <thead>
            <tr><th>订单</th><th>申请理由</th><th>退款状态</th><th>操作</th></tr>
          </thead>
          <tbody>
            <tr v-for="item in items" :key="item.id" :class="{ 'refund-reminded-row': isPendingReminder(item) }">
              <td>
                <div class="refund-order-heading">
                  <strong>{{ item.orderNo }}</strong>
                  <span v-if="isPendingReminder(item)" class="refund-reminder-label">已催办</span>
                </div>
                <small>¥{{ Number(item.totalAmount).toFixed(2) }} · {{ time(item.appliedAt) }}</small>
              </td>
              <td class="refund-reason">{{ item.reason }}</td>
              <td>
                <strong>{{ statuses[item.status] || item.status }}</strong>
                <small v-if="item.remindedAt">用户已催办 · {{ time(item.remindedAt) }}</small>
                <small v-if="item.decidedAt">{{ time(item.decidedAt) }}</small>
                <small v-if="item.decisionReason" class="refund-reason">{{ item.decisionReason }}</small>
              </td>
              <td>
                <div v-if="item.status === 'PENDING_MERCHANT'" class="refund-actions">
                  <button class="secondary" type="button" :disabled="loading || saving"
                          @click="openDecision(item, 'APPROVE')">同意退款</button>
                  <button class="secondary" type="button" :disabled="loading || saving"
                          @click="openDecision(item, 'REJECT')">拒绝退款</button>
                </div>
                <span v-else>—</span>
              </td>
            </tr>
          </tbody>
        </table>
      </div>

      <nav v-if="totalPages > 1" class="refund-pagination" aria-label="退款申请分页">
        <button class="secondary" type="button" :disabled="page === 0 || loading || saving"
                @click="loadPage(page - 1)">上一页</button>
        <span>第 {{ page + 1 }} / {{ totalPages }} 页 · 共 {{ total }} 条</span>
        <button class="secondary" type="button" :disabled="page + 1 >= totalPages || loading || saving"
                @click="loadPage(page + 1)">下一页</button>
      </nav>
    </section>
  </main>

  <dialog ref="dialog" class="refund-dialog" aria-labelledby="refund-decision-title" @cancel="cancelDecision">
    <form v-if="selected" @submit.prevent="submitDecision">
      <h2 id="refund-decision-title">{{ decision === 'APPROVE' ? '同意退款' : '拒绝退款' }}</h2>
      <p>订单 {{ selected.orderNo }} · ¥{{ Number(selected.totalAmount).toFixed(2) }}</p>
      <p v-if="decision === 'APPROVE'">确认后将执行模拟退款。</p>
      <label v-else class="field">
        <span>拒绝理由</span>
        <textarea v-model="reason" maxlength="500" rows="4" required :disabled="saving"></textarea>
      </label>
      <p v-if="decisionError" class="error" role="alert">{{ decisionError }}</p>
      <div class="refund-actions">
        <button class="secondary" type="button" :disabled="saving" @click="cancelDecision()">取消</button>
        <button class="primary" type="submit" :disabled="saving">{{ saving ? '处理中…' : '确认' }}</button>
      </div>
    </form>
  </dialog>
</template>

<style scoped>
.panel { margin-top: 22px; }
.refund-controls, .refund-filters, .refund-actions, .refund-pagination { display: flex; flex-wrap: wrap; align-items: center; gap: 10px; }
.refund-controls { justify-content: space-between; }
.refund-filters { align-items: end; }
.refund-filters .field { margin: 0; }
.refund-table { overflow-x: auto; }
.refund-table table { width: 100%; min-width: 590px; border-collapse: collapse; }
.refund-table th, .refund-table td { padding: 14px 12px; text-align: left; border-bottom: 1px solid #e6eaf0; vertical-align: top; }
.refund-table small { display: block; margin-top: 5px; color: #53657a; }
.refund-order-heading { display: flex; flex-wrap: wrap; align-items: center; gap: 8px; }
.refund-order-heading strong { overflow-wrap: anywhere; }
.refund-reminder-label {
  flex-shrink: 0;
  padding: 2px 7px;
  border-radius: 4px;
  background: #b52f32;
  color: white;
  font-size: 12px;
  font-weight: 700;
}
.refund-reminded-row > td { background: #fff7f6; }
.refund-reminded-row > td:first-child { box-shadow: inset 3px 0 0 #c83f40; }
.refund-reason { max-width: 260px; overflow-wrap: anywhere; white-space: pre-wrap; }
.refund-pagination { justify-content: center; margin-top: 18px; }
.refund-dialog { width: min(420px, calc(100vw - 32px)); box-sizing: border-box; padding: 22px; border: 1px solid #e1e6ed; border-radius: 14px; }
.refund-dialog::backdrop { background: rgba(16, 29, 50, .45); }
.refund-dialog h2 { margin-top: 0; }
.refund-dialog textarea { width: 100%; box-sizing: border-box; resize: vertical; }
.refund-dialog .refund-actions { justify-content: end; }
</style>
