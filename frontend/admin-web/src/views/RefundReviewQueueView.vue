<script setup>
import RefundTransferNotices from '../../../shared/RefundTransferNotices.vue'
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import AdminLayout from '../components/AdminLayout.vue'
import request from '../api/request'

const size = 20
const activeView = ref('pending')
const isHistory = computed(() => activeView.value === 'history')
const orderNoInput = ref('')
const searchedOrderNo = ref('')

const reviewResults = {
  REFUNDED: '平台已同意退款',
  PLATFORM_REJECTED: '平台已拒绝退款',
}
const items = ref([])
const page = ref(0)
const total = ref(0)
const totalPages = ref(0)
const loading = ref(false)
const error = ref('')
const reviewingId = ref(null)
const approvalError = ref('')
const approvalNotice = ref('')
const rejectDialog = ref(null)
const selectedRejection = ref(null)
const rejectReason = ref('')
const rejectError = ref('')
let disposed = false

const orderStatuses = {
  PENDING_PAYMENT: '待付款',
  PAID: '已付款',
  REFUNDED: '已退款',
  CLOSED: '已关闭',
}

async function loadPage(targetPage = page.value) {
  if (loading.value || disposed) return
  loading.value = true
  error.value = ''
  const history = isHistory.value
  const url = history ? '/admin/refund-reviews/history' : '/admin/refund-reviews'
  const orderNo = searchedOrderNo.value
  const fetchPage = (pageNumber) => request.get(url, {
    params: history ? { page: pageNumber, size, orderNo } : { page: pageNumber, size },
  })

  try {
    let { data } = await fetchPage(targetPage)
    const lastPage = Math.max(0, data.totalPages - 1)
    if (targetPage > lastPage && !disposed) {
      targetPage = lastPage
      const result = await fetchPage(targetPage)
      data = result.data
    }
    if (disposed) return
    items.value = data.items
    page.value = targetPage
    total.value = data.total
    totalPages.value = data.totalPages
  } catch (failure) {
    if (!disposed) {
      error.value = failure.message || (history ? '审核记录加载失败' : '退款待办加载失败')
    }
  } finally {
    if (!disposed) loading.value = false
  }
}

function reloadFromFirstPage() {
  items.value = []
  page.value = 0
  total.value = 0
  totalPages.value = 0
  return loadPage(0)
}

function switchView(view) {
  if (disposed || loading.value || reviewingId.value !== null || activeView.value === view) return

  activeView.value = view
  approvalError.value = ''
  approvalNotice.value = ''
  return reloadFromFirstPage()
}

function searchHistory() {
  if (disposed || !isHistory.value || loading.value) return

  searchedOrderNo.value = orderNoInput.value.trim()
  return reloadFromFirstPage()
}

function clearHistorySearch() {
  if (loading.value) return
  orderNoInput.value = ''
  return searchHistory()
}

function canReview(item) {
  return !disposed
    && !isHistory.value
    && !loading.value
    && reviewingId.value === null
    && item?.orderStatus === 'PAID'
}

function approveRefund(item) {
  if (!canReview(item)) return
  if (!window.confirm(`确认同意订单 ${item.orderNo} 的退款（${formatAmount(item.totalAmount)}）？`)) return
  return submitReview(item)
}

function openRejection(item) {
  if (!canReview(item)) return
  selectedRejection.value = item
  rejectReason.value = ''
  rejectError.value = ''
  rejectDialog.value.showModal()
}

function closeRejection() {
  rejectDialog.value.close()
  selectedRejection.value = null
  rejectReason.value = ''
  rejectError.value = ''
}

function cancelRejection() {
  if (reviewingId.value === null) closeRejection()
}

function submitRejection() {
  const item = selectedRejection.value
  if (!canReview(item)) return

  const reason = rejectReason.value.trim()
  if (!reason || reason.length > 500) {
    rejectError.value = '请填写拒绝理由，最多 500 个字符'
    return
  }

  return submitReview(item, reason)
}

async function submitReview(item, rejectionReason = null) {
  if (!canReview(item)) return
  const rejecting = rejectionReason !== null
  reviewingId.value = item.requestId
  approvalError.value = ''
  approvalNotice.value = ''
  rejectError.value = ''

  try {
    const url = `/admin/refund-reviews/${item.requestId}`
    if (rejecting) {
      await request.post(`${url}/reject`, { reason: rejectionReason })
    } else {
      await request.post(`${url}/approve`)
    }
    if (disposed) return

    if (rejecting) closeRejection()
    window.dispatchEvent(new Event('refund-reviewed'))
    items.value = items.value.filter(({ requestId }) => requestId !== item.requestId)
    total.value = Math.max(0, total.value - 1)
    approvalNotice.value = rejecting
      ? `已拒绝订单 ${item.orderNo} 的退款申请。`
      : `订单 ${item.orderNo} 已完成模拟退款。`

    await loadPage()
  } catch (failure) {
    if (disposed) return
    const message = failure.message || '退款审批失败，请重试'
    if (rejecting) rejectError.value = message
    else approvalError.value = message
  } finally {
    if (!disposed) reviewingId.value = null
  }
}

function formatAmount(value) {
  return `¥${Number(value).toFixed(2)}`
}

function formatTime(value) {
  return value?.replace('T', ' ').replace(/\.\d+$/, '') || '—'
}

const fetchNotices = (page) => request.get('/admin/refund-transfer-notices', { params: { page } })
onMounted(() => loadPage(0))
onBeforeUnmount(() => { disposed = true })
</script>

<template>
  <AdminLayout>
    <main class="content refund-queue">
      <div class="page-title"><h1>退款待办</h1></div>
      <RefundTransferNotices :fetch-page="fetchNotices" />
      <nav class="review-view-switch" aria-label="退款审核视图">
        <button class="queue-button" :class="{ 'approve-button': !isHistory }" type="button"
                :aria-pressed="!isHistory" :disabled="loading || reviewingId !== null"
                @click="switchView('pending')">
          待平台审核
        </button>
        <button class="queue-button" :class="{ 'approve-button': isHistory }" type="button"
                :aria-pressed="isHistory" :disabled="loading || reviewingId !== null"
                @click="switchView('history')">
          平台审核记录
        </button>
      </nav>
      <section class="card queue-panel" aria-labelledby="refund-queue-title" :aria-busy="loading">
        <div class="queue-toolbar">
          <div class="queue-heading">
            <h2 id="refund-queue-title">{{ isHistory ? '平台审核记录' : '待平台审核' }}</h2>
            <span v-if="!loading && !error" class="queue-count">{{ total }} 条</span>
          </div>
          <button class="queue-button" type="button" :disabled="loading || reviewingId !== null" @click="loadPage(0)">
            <span class="refresh-icon" aria-hidden="true">↻</span>
            {{ loading ? '刷新中…' : '刷新列表' }}
          </button>
        </div>

        <form v-if="isHistory" class="review-search" @submit.prevent="searchHistory">
          <label for="refund-review-order-no">订单号</label>
          <input id="refund-review-order-no" v-model="orderNoInput" type="search" maxlength="40"
                 placeholder="输入完整订单号" :disabled="loading" />
          <button class="queue-button" type="submit" :disabled="loading">查询</button>
          <button v-if="orderNoInput || searchedOrderNo" class="queue-button" type="button"
                  :disabled="loading" @click="clearHistorySearch">清空</button>
        </form>

        <div v-if="error" class="queue-error" role="alert">{{ error }}</div>
        <div v-if="approvalError" class="queue-error" role="alert">{{ approvalError }}</div>
        <p v-if="approvalNotice" class="queue-success" role="status">{{ approvalNotice }}</p>

        <div v-if="items.length" class="queue-table" tabindex="0" role="region" :aria-label="isHistory ? '平台审核记录列表' : '退款待办列表'">
          <table class="review-table">
            <thead>
              <tr>
                <th scope="col">订单</th>
                <th scope="col">退款申请</th>
                <th scope="col">用户 / 商家</th>
                <th scope="col">申请理由</th>
                <template v-if="isHistory">
                  <th scope="col">审核结果</th>
                  <th scope="col">审核人 / 时间</th>
                  <th scope="col">平台拒绝理由</th>
                </template>
                <template v-else>
                  <th scope="col">申请类型</th>
                  <th scope="col">操作</th>
                </template>
              </tr>
            </thead>
            <tbody>
              <tr v-for="item in items" :key="item.requestId">
                <td>
                  <strong class="order-no">{{ item.orderNo }}</strong>
                  <div class="order-summary">
                    <span class="order-amount">{{ formatAmount(item.totalAmount) }}</span>
                    <span class="order-status" :class="{ paid: item.orderStatus === 'PAID' }">
                      {{ orderStatuses[item.orderStatus] || item.orderStatus }}
                    </span>
                  </div>
                </td>
                <td class="queue-time">#{{ item.requestId }}<small>{{ formatTime(item.appliedAt) }}</small></td>
                <td class="queue-id">#{{ item.fanId }} / #{{ item.merchantId }}</td>
                <td class="reason">
                  {{ item.reason }}
                  <p v-if="item.merchantRejectedAt" class="merchant-rejection">
                    <strong>商家拒绝理由</strong> {{ item.merchantRejectionReason || '未填写' }}
                  </p>
                </td>
                <template v-if="isHistory">
                  <td>
                    <strong class="review-result"
                            :class="{ 'review-result-rejected': item.status === 'PLATFORM_REJECTED' }">
                      {{ reviewResults[item.status] || item.status }}
                    </strong>
                  </td>
                  <td class="queue-time">
                    <div v-if="item.reviewerUsername" class="reviewer-name">
                      {{ item.reviewerUsername }}<template v-if="item.reviewerId != null"> #{{ item.reviewerId }}</template>
                    </div>
                    <template v-else-if="item.reviewerId != null">管理员 #{{ item.reviewerId }}</template>
                    <template v-else>—</template>
                    <small>{{ formatTime(item.decidedAt) }}</small>
                  </td>
                  <td class="reason">{{ item.decisionReason || '—' }}</td>
                </template>
                <template v-else>
                  <td>{{ item.merchantRejectedAt ? '商家拒绝后复核' : '商家超时未审核' }}</td>
                  <td>
                    <div v-if="item.orderStatus === 'PAID'" class="review-actions">
                      <button class="queue-button approve-button" type="button"
                              :disabled="loading || reviewingId !== null" @click="approveRefund(item)">
                        {{ reviewingId === item.requestId && !selectedRejection ? '处理中…' : '同意退款' }}
                      </button>
                      <button class="queue-button reject-button" type="button"
                              :disabled="loading || reviewingId !== null" @click="openRejection(item)">
                        拒绝退款
                      </button>
                    </div>
                    <span v-else>—</span>
                  </td>
                </template>
              </tr>
            </tbody>
          </table>
        </div>
        <div v-else-if="!error" class="queue-empty" role="status">
          <p v-if="loading">{{ isHistory ? '正在加载审核记录…' : '正在加载退款待办…' }}</p>
          <template v-else>
            <span class="queue-empty-icon" aria-hidden="true"></span>
            <p v-if="!isHistory">当前没有待平台审核的退款</p>
            <p v-else-if="searchedOrderNo">没有找到该订单的平台审核记录</p>
            <p v-else>暂无平台退款审核记录</p>
          </template>
        </div>

        <nav v-if="totalPages > 1" class="queue-pagination" :aria-label="isHistory ? '平台审核记录分页' : '退款待办分页'">
          <span>第 {{ page + 1 }} / {{ totalPages }} 页</span>
          <div class="queue-page-actions">
            <button class="queue-button" type="button" :disabled="loading || reviewingId !== null || page === 0"
                    @click="loadPage(page - 1)">上一页</button>
            <button class="queue-button" type="button" :disabled="loading || reviewingId !== null || page + 1 >= totalPages"
                    @click="loadPage(page + 1)">下一页</button>
          </div>
        </nav>
      </section>
      <dialog ref="rejectDialog" class="reject-dialog" aria-labelledby="reject-dialog-title"
              @cancel.prevent="cancelRejection">
        <form class="reject-form" @submit.prevent="submitRejection">
          <h2 id="reject-dialog-title">拒绝退款</h2>
          <p v-if="selectedRejection" class="reject-order">
            订单 {{ selectedRejection.orderNo }} · {{ formatAmount(selectedRejection.totalAmount) }}
          </p>

          <label for="refund-reject-reason">拒绝理由</label>
          <textarea id="refund-reject-reason" v-model="rejectReason" rows="5" maxlength="500"
                    placeholder="填写用户可以看到的拒绝理由" :disabled="reviewingId !== null" required />
          <p v-if="rejectError" class="reject-form-error" role="alert">{{ rejectError }}</p>

          <div class="reject-form-actions">
            <button class="queue-button" type="button" :disabled="reviewingId !== null"
                    @click="cancelRejection">取消</button>
            <button class="queue-button reject-button" type="submit"
                    :disabled="reviewingId !== null || !rejectReason.trim()">
              {{ reviewingId !== null ? '提交中…' : '确认拒绝' }}
            </button>
          </div>
        </form>
      </dialog>
    </main>
  </AdminLayout>
</template>

<style scoped>
.refund-queue { min-width: 0; }
.refund-queue .page-title h1 { margin: 0; }
.queue-panel {
  padding: 0;
  border-color: #dce2ec;
  border-radius: 14px;
  box-shadow: 0 6px 20px rgb(30 42 62 / 5%);
}
.queue-toolbar,
.queue-heading,
.queue-pagination,
.queue-page-actions {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 10px;
}
.queue-toolbar {
  justify-content: space-between;
  padding: 18px 22px;
}
.queue-heading h2 { margin: 0; font-size: 18px; }
.queue-count {
  padding: 3px 9px;
  border-radius: 999px;
  background: #edf1f7;
  color: #40516e;
  font-size: 12px;
  font-weight: 700;
  font-variant-numeric: tabular-nums;
}
.queue-button {
  display: inline-flex;
  min-height: 38px;
  align-items: center;
  justify-content: center;
  gap: 6px;
  padding: 0 13px;
  border: 1px solid #d5deea;
  border-radius: 8px;
  background: #f8fafc;
  color: #40516e;
  font-size: 13px;
  font-weight: 700;
}
.queue-button:hover:not(:disabled) {
  border-color: #b8c7da;
  background: #edf2f8;
}
.approve-button {
  border-color: #40516e;
  background: #40516e;
  color: white;
  white-space: nowrap;
}
.approve-button:hover:not(:disabled) {
  border-color: #31415c;
  background: #31415c;
}
.queue-button:disabled { cursor: default; opacity: .55; }
.queue-button:focus-visible,
.queue-table:focus-visible {
  outline: 2px solid #40516e;
  outline-offset: -2px;
}
.refresh-icon { font-size: 17px; line-height: 1; }
.queue-empty {
  display: grid;
  min-height: 178px;
  place-content: center;
  justify-items: center;
  gap: 14px;
  margin: 0 22px 22px;
  padding: 24px;
  border: 1px solid #e6ebf2;
  border-radius: 10px;
  background: #f8fafd;
  color: #56667d;
  text-align: center;
}
.queue-empty p { margin: 0; font-size: 14px; }
.queue-empty-icon {
  display: grid;
  width: 40px;
  height: 40px;
  place-items: center;
  border-radius: 10px;
  background: #eaf0f8;
  color: #40516e;
}
.queue-empty-icon::before {
  content: '';
  width: 15px;
  height: 9px;
  border: solid currentColor;
  border-width: 0 0 2px 2px;
  transform: translateY(-2px) rotate(-45deg);
}
.queue-error {
  margin: 0 22px 18px;
  padding: 11px 14px;
  border: 1px solid #f2d6d4;
  border-radius: 8px;
  background: #fff6f5;
  color: #a33a35;
  font-size: 14px;
}
.queue-success {
  margin: 0 22px 18px;
  padding: 11px 14px;
  border: 1px solid #cde4d8;
  border-radius: 8px;
  background: #f3faf6;
  color: #286147;
  font-size: 14px;
}
.queue-table { overflow-x: auto; }
.queue-table table { min-width: 740px; }
.queue-table th,
.queue-table td { padding-inline: 14px; }
.queue-table tr > :first-child { padding-left: 22px; }
.queue-table tr > :last-child { padding-right: 22px; }
.queue-table th { white-space: nowrap; background: #f5f7fa; }
.queue-table tbody tr:hover { background: #f9fbfd; }
.queue-table tbody tr:last-child td { border-bottom: 0; }
.order-no { overflow-wrap: anywhere; }
.order-summary { display: flex; flex-wrap: wrap; align-items: center; gap: 7px; margin-top: 6px; }
.order-amount,
.queue-id,
.queue-time { font-variant-numeric: tabular-nums; }
.order-amount { color: #40516e; font-weight: 700; }
.order-status {
  padding: 3px 7px;
  border-radius: 999px;
  background: #edf1f6;
  color: #40516e;
  font-size: 12px;
  white-space: nowrap;
}
.order-status.paid { background: #e8f3ed; color: #286147; }
.queue-id,
.queue-time { white-space: nowrap; }
.reason { max-width: 240px; overflow-wrap: anywhere; white-space: pre-wrap; }
.merchant-rejection { margin: 8px 0 0; }
.queue-pagination {
  justify-content: space-between;
  padding: 13px 22px;
  border-top: 1px solid #e6ebf2;
  color: #56667d;
  font-size: 13px;
}
.review-actions,
.reject-form-actions {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}
.reject-button {
  border-color: #ecd1ce;
  background: #fff6f5;
  color: #a33a35;
  white-space: nowrap;
}
.reject-button:hover:not(:disabled) {
  border-color: #dca6a1;
  background: #ffeae8;
}
.reject-dialog {
  width: min(480px, calc(100vw - 32px));
  box-sizing: border-box;
  padding: 24px;
  border: 1px solid #dce2ec;
  border-radius: 14px;
  background: #fff;
  color: #25364e;
}
.reject-dialog::backdrop { background: rgb(20 33 50 / 42%); }
.reject-form { display: grid; gap: 12px; }
.reject-form h2,
.reject-form p { margin: 0; }
.reject-order { color: #56667d; overflow-wrap: anywhere; }
.reject-form label { font-weight: 700; }
.reject-form textarea {
  box-sizing: border-box;
  width: 100%;
  padding: 10px;
  border: 1px solid #d5deea;
  border-radius: 8px;
  font: inherit;
  resize: vertical;
}
.reject-form-error { color: #a33a35; }
.reject-form-actions { justify-content: flex-end; }
.review-view-switch,
.review-search {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px;
}
.review-view-switch { margin-bottom: 14px; }
.review-search { padding: 0 22px 16px; }
.review-search label {
  color: #40516e;
  font-size: 13px;
  font-weight: 700;
}
.review-search input {
  box-sizing: border-box;
  min-height: 38px;
  min-width: 0;
  width: min(300px, 100%);
  padding: 0 10px;
  border: 1px solid #d5deea;
  border-radius: 8px;
  background: #fff;
  color: #25364e;
  font: inherit;
}
.review-search input:focus-visible {
  outline: 2px solid #40516e;
  outline-offset: 2px;
}
.review-result { color: #286147; }
.review-result-rejected { color: #a33a35; }
.reviewer-name { white-space: normal; overflow-wrap: anywhere; }
</style>
