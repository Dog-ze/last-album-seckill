<script setup>
import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import {
  cancelOrder,
  getMyOrders,
  ORDER_PAGE_SIZE,
  payOrder,
  refundOrder,
} from '../../api/order'
import {
  getOrderStatusText,
  getPaymentCountdownText,
  isAwaitingRefund,
  isRefundRejected,
} from '../../utils/order'
import { canCancelOrder, canRefundOrder } from '../../utils/order-action'
import { getOrderUnreadCounts } from '../../api/support'

const orders = ref([])
const listPage = ref(0)
const nextPageIsEmpty = ref(false)
let lastOrderStatus = null
const route = useRoute()
const loading = ref(true)
const errorMessage = ref('')
const loadError = ref('')
const hasLoadedOrders = ref(false)
const payingOrderId = ref(null)
const cancellingOrderId = ref(null)
const refundingOrderId = ref(null)
const selectedRefundOrder = ref(null)
const refundReason = ref('')
const refundError = ref('')
const refundSuccessMessage = ref('')
const now = ref(Date.now())
const unreadByOrder = ref({})
const unreadError = ref('')

const orderFilters = [
  { status: '', label: '全部' },
  { status: 'PENDING_PAYMENT', label: '待付款' },
  { status: 'PAID', label: '已购专辑' },
]

const refundStatusLabels = {
  PENDING_MERCHANT: '待商家审核',
  PLATFORM_REVIEW: '平台处理中',
  REFUNDED: '已退款',
  PLATFORM_REJECTED: '平台已驳回',
  APPEAL_EXPIRED: '申诉已过期',
}

let clockTimer = null
let unreadTimer = null
let pendingUnreadRequest = null
let disposed = false
let orderLoadVersion = 0
let fetchingOrders = false

async function loadUnreadCounts() {
  if (disposed) return
  const orderIds = visibleOrderIds.value
  const scope = unreadScope.value
  if (!orderIds.length) {
    pendingUnreadRequest = null
    unreadByOrder.value = {}
    unreadError.value = ''
    return
  }
  if (pendingUnreadRequest?.scope === scope) return

  const current = { scope }
  pendingUnreadRequest = current
  const isCurrent = () =>
    !disposed && pendingUnreadRequest === current && unreadScope.value === scope

  try {
    const response = await getOrderUnreadCounts(orderIds)
    if (!isCurrent()) return
    unreadByOrder.value = response.data ?? {}
    unreadError.value = ''
  } catch (error) {
    if (isCurrent()) unreadError.value = error.message || '客服未读消息加载失败'
  } finally {
    if (pendingUnreadRequest === current) pendingUnreadRequest = null
  }
}

function handleVisibilityChange() {
  if (!document.hidden) {
    void loadOrders({ background: true })
  }
}

const selectedStatus = computed(() => {
  const status = route.query.status
  return ['PENDING_PAYMENT', 'PAID'].includes(status) ? status : ''
})

const displayedOrders = computed(() => (
  selectedStatus.value
    ? orders.value.filter((order) => (
      selectedStatus.value === 'PAID'
        ? ['PAID', 'REFUNDED'].includes(order.status)
        : order.status === selectedStatus.value
    ))
    : orders.value
))

const visibleOrderIds = computed(() => displayedOrders.value.map((order) => order.id))
const unreadScope = computed(() => JSON.stringify([
  selectedStatus.value,
  listPage.value,
  visibleOrderIds.value,
]))

const hasOrders = computed(() => displayedOrders.value.length > 0)
const hasNextPage = computed(() => orders.value.length === ORDER_PAGE_SIZE && !nextPageIsEmpty.value)

const pageTitle = computed(() => ({
  PENDING_PAYMENT: '待付款订单',
  PAID: '已购专辑',
}[selectedStatus.value] || '我的订单'))

const pageDescription = computed(() => ({
  PENDING_PAYMENT: '请在付款倒计时结束前完成付款。',
  PAID: '这里展示已完成付款或已退款的专辑订单。',
}[selectedStatus.value] || '仅展示你参与限量专辑活动产生的订单。'))

const emptyText = computed(() => ({
  PENDING_PAYMENT: '当前没有待付款订单。',
  PAID: '当前还没有已购专辑。',
}[selectedStatus.value] || '暂无订单，去看看正在进行的活动吧。'))

function formatMoney(amount) {
  return Number(amount).toFixed(2)
}

function formatDateTime(value) {
  return value ? value.replace('T', ' ') : '--'
}

function coverStyle(order) {
  return order.coverUrl
    ? { backgroundImage: `url(${order.coverUrl})` }
    : {}
}

function orderActionInProgress() {
  return payingOrderId.value !== null
    || cancellingOrderId.value !== null
    || refundingOrderId.value !== null
}

async function loadOrders({ background = false, page } = {}) {
  if (disposed || (background && (fetchingOrders || orderActionInProgress()))) return
  if (lastOrderStatus !== selectedStatus.value) {
    listPage.value = 0
    nextPageIsEmpty.value = false
    lastOrderStatus = selectedStatus.value
  }
  const requestedPage = page ?? listPage.value
  const version = ++orderLoadVersion
  fetchingOrders = true
  if (!background) loading.value = true
  loadError.value = ''

  try {
    const response = await getMyOrders(requestedPage, selectedStatus.value)
    if (disposed || version !== orderLoadVersion || (background && orderActionInProgress())) return
    if (requestedPage > listPage.value && response.data.length === 0) {
      nextPageIsEmpty.value = true
      return
    }
    if (requestedPage !== listPage.value || response.data.at(-1)?.id !== orders.value.at(-1)?.id) {
      nextPageIsEmpty.value = false
    }
    listPage.value = requestedPage
    orders.value = response.data
    hasLoadedOrders.value = true
    void loadUnreadCounts()
  } catch (error) {
    if (!disposed && version === orderLoadVersion) {
      loadError.value = error.message || '订单加载失败，请重试'
      if (background) void loadUnreadCounts()
    }
  } finally {
    if (!disposed && version === orderLoadVersion) {
      fetchingOrders = false
      loading.value = false
    }
  }
}

function replaceOrder(updatedOrder) {
  orders.value = orders.value.map((order) => (
    order.id === updatedOrder.id ? updatedOrder : order
  ))
}

async function submitPay(order) {
  if (!order.canPay || payingOrderId.value !== null || cancellingOrderId.value !== null || refundingOrderId.value !== null) return

  orderLoadVersion += 1
  fetchingOrders = false
  loading.value = false
  payingOrderId.value = order.id
  errorMessage.value = ''

  try {
    const response = await payOrder(order.id)
    replaceOrder(response.data)
  } catch (error) {
    const message = error.message
    await loadOrders()
    errorMessage.value = message
  } finally {
    payingOrderId.value = null
  }
}

async function submitCancel(order) {
  if (!canCancelOrder(order) || cancellingOrderId.value !== null || payingOrderId.value !== null || refundingOrderId.value !== null) return

  const confirmed = window.confirm('确认取消该订单吗？取消后将无法恢复。')
  if (!confirmed) return

  orderLoadVersion += 1
  fetchingOrders = false
  loading.value = false
  cancellingOrderId.value = order.id
  errorMessage.value = ''

  try {
    await cancelOrder(order.id)
    await loadOrders()
  } catch (error) {
    const message = error.message
    await loadOrders()
    errorMessage.value = message
  } finally {
    cancellingOrderId.value = null
  }
}

function openRefundDialog(order) {
  if (!canRefundOrder(order, now.value) || orderActionInProgress()) return

  selectedRefundOrder.value = order
  refundReason.value = ''
  refundError.value = ''
  refundSuccessMessage.value = ''
}

function closeRefundDialog() {
  if (refundingOrderId.value !== null) return
  selectedRefundOrder.value = null
  refundReason.value = ''
  refundError.value = ''
}

async function submitRefund() {
  if (!selectedRefundOrder.value || orderActionInProgress()) return

  const order = orders.value.find(({ id }) => id === selectedRefundOrder.value.id)
  const reason = refundReason.value.trim()

  if (!order || !canRefundOrder(order, Date.now())) {
    refundError.value = '当前订单暂不能提交退款申请，请查看订单状态或申请截止时间'
    return
  }

  if (!reason || reason.length > 200) {
    refundError.value = '请填写 1 至 200 个字符的退款理由'
    return
  }

  orderLoadVersion += 1
  fetchingOrders = false
  loading.value = false
  refundingOrderId.value = order.id
  errorMessage.value = ''
  refundError.value = ''

  try {
    const response = await refundOrder(order.id, reason)
    if (disposed) return

    replaceOrder({ ...order, canRefund: false, refundRequest: response.data })
    selectedRefundOrder.value = null
    refundReason.value = ''
    refundSuccessMessage.value = '退款申请已提交'
    await loadOrders()
  } catch (error) {
    if (disposed) return
    refundError.value = error.message || '退款申请提交失败，请重试'
    await loadOrders()
  } finally {
    refundingOrderId.value = null
  }
}

onMounted(() => {
  loadOrders()
  clockTimer = window.setInterval(() => {
    now.value = Date.now()
  }, 1000)
  unreadTimer = window.setInterval(handleVisibilityChange, 5000)
  document.addEventListener('visibilitychange', handleVisibilityChange)
})

onBeforeUnmount(() => {
  disposed = true
  window.clearInterval(clockTimer)
  window.clearInterval(unreadTimer)
  document.removeEventListener('visibilitychange', handleVisibilityChange)
})

watch(selectedStatus, () => loadOrders())

async function changeOrderPage(delta) {
  if (fetchingOrders || orderActionInProgress() || (delta > 0 && !hasNextPage.value)) return
  const previousPage = listPage.value
  const requestedPage = previousPage + delta
  if (requestedPage < 0) return

  await loadOrders({ page: requestedPage })
  if (listPage.value === requestedPage && !disposed) {
    await nextTick()
    window.scrollTo({ top: 0 })
  }
}
</script>

<template>
  <main class="fan-page">
    <div class="shell">
      <header class="fan-nav">
        <RouterLink class="brand" to="/activity">
          <i class="record-mark" />
          LAST
        </RouterLink>

        <RouterLink class="profile-link" to="/profile">
          返回我的
        </RouterLink>
      </header>

      <section class="order-page-heading">
        <h1>{{ pageTitle }}</h1>
        <p>{{ pageDescription }}</p>
        <nav class="order-filter" aria-label="订单筛选">
          <RouterLink
            v-for="filter in orderFilters"
            :key="filter.status"
            :to="{ path: '/orders', query: filter.status ? { status: filter.status } : {} }"
            custom
            v-slot="{ href, navigate }"
          >
            <a
              :href="href"
              :aria-current="selectedStatus === filter.status ? 'page' : undefined"
              @click="navigate"
            >{{ filter.label }}</a>
          </RouterLink>
        </nav>
      </section>

      <p v-if="errorMessage" class="form-error">
        {{ errorMessage }}
      </p>
      <p v-if="refundSuccessMessage" class="order-time" role="status">
        {{ refundSuccessMessage }}
      </p>
      <p v-if="unreadError" class="form-error" role="status">客服未读消息暂时无法更新。<button type="button" class="unread-retry" @click="loadUnreadCounts">重试</button></p>

      <p v-if="loadError" class="form-error" role="alert">
        {{ loadError }}
        <button type="button" class="unread-retry" @click="loadOrders()">重试</button>
      </p>

      <section v-if="loading" class="activity-loading">
        正在加载订单…
      </section>

      <section v-else-if="!hasOrders && hasLoadedOrders && !loadError" class="activity-loading">
        {{ emptyText }}
      </section>

      <div v-else-if="hasOrders" class="order-list">
        <article
          v-for="order in displayedOrders"
          :key="order.id"
          class="order-card"
        >
          <div
            class="order-cover"
            :class="{ 'order-cover-empty': !order.coverUrl }"
            :style="coverStyle(order)"
          >
            <span v-if="!order.coverUrl">LAST<br>RELEASE</span>
          </div>

          <div class="order-main">
            <div class="order-title-row">
              <div>
                <h2>{{ order.albumName }}</h2>
                <p>{{ order.artistName }}</p>
              </div>

              <span
                class="order-status"
                :class="{
                  'order-status-refund': isAwaitingRefund(order),
                  'order-status-refund-rejected':
                    isRefundRejected(order) && order.refundRequest?.status === 'MERCHANT_REJECTED',
                }"
              >
                {{ getOrderStatusText(order) }}
              </span>
            </div>

            <p class="order-no">订单号：{{ order.orderNo }}</p>

            <div class="order-info-grid">
              <div>
                <span>订单金额</span>
                <strong>¥{{ formatMoney(order.totalAmount) }}</strong>
              </div>

              <div :class="{
                'order-info-refund': isAwaitingRefund(order),
                'order-info-refund-rejected': isRefundRejected(order),
              }">
                <span v-if="isAwaitingRefund(order) || isRefundRejected(order) || order.status === 'REFUNDED'">退款状态</span>
                <span v-else-if="order.status === 'PENDING_PAYMENT'">付款倒计时</span>
                <span v-else>付款状态</span>
                <strong>{{ getPaymentCountdownText(order, now) }}</strong>
              </div>
            </div>

            <p class="order-time">
              创建时间：{{ formatDateTime(order.createdAt) }}
            </p>

            <p v-if="order.status === 'PENDING_PAYMENT'" class="order-time">
              付款截止：{{ formatDateTime(order.paymentDeadline) }}
            </p>

            <p v-if="order.status === 'PAID'" class="order-time">
              付款时间：{{ formatDateTime(order.paidAt) }}
            </p>

            <p v-if="order.status === 'REFUNDED'" class="order-time">
              退款时间：{{ formatDateTime(order.refundedAt) }}
            </p>

            <p v-if="order.refundRequest && !isRefundRejected(order)" class="order-time">
              退款申请：{{ refundStatusLabels[order.refundRequest.status] || '处理中' }}
            </p>
            <p
              v-if="isRefundRejected(order) && order.refundRequest.decisionReason"
              class="order-time refund-decision-reason"
            >
              <strong>拒绝理由：</strong>{{ order.refundRequest.decisionReason }}
            </p>

            <div v-if="order.canPay" class="order-action-row">
              <button
                v-if="canCancelOrder(order)"
                class="secondary-button order-cancel-button"
                :disabled="payingOrderId === order.id || cancellingOrderId === order.id || refundingOrderId === order.id"
                @click="submitCancel(order)"
              >
                {{ cancellingOrderId === order.id ? '正在取消…' : '取消订单' }}
              </button>

              <button
                class="primary-button order-pay-button"
                :disabled="payingOrderId === order.id || cancellingOrderId === order.id || refundingOrderId === order.id"
                @click="submitPay(order)"
              >
                {{ payingOrderId === order.id ? '正在确认付款…' : '确认付款' }}
              </button>
            </div>

            <div v-if="canRefundOrder(order, now)" class="order-action-row">
              <button
                class="secondary-button order-refund-button"
                :disabled="orderActionInProgress()"
                @click="openRefundDialog(order)"
              >
                申请退款
              </button>
            </div>

            <div class="order-support-row">
              <RouterLink
                class="order-support-link"
                :to="{ path: '/platform-support', query: { orderId: order.id } }"
              >
                咨询平台
              </RouterLink>
              <RouterLink class="order-support-link" :to="`/orders/${order.id}/support`">联系商家 <span v-if="unreadByOrder[order.id] > 0" class="support-unread" :aria-label="`${unreadByOrder[order.id]} 条未读消息`">{{ unreadByOrder[order.id] > 99 ? '99+' : unreadByOrder[order.id] }}</span></RouterLink>
            </div>
          </div>
        </article>
      </div>

      <nav v-if="listPage > 0 || hasNextPage" class="order-pagination" aria-label="订单分页">
        <button type="button" :disabled="listPage === 0 || loading || orderActionInProgress()" @click="changeOrderPage(-1)">
          上一页
        </button>
        <span aria-live="polite">第 {{ listPage + 1 }} 页</span>
        <button type="button" :disabled="!hasNextPage || loading || orderActionInProgress()" @click="changeOrderPage(1)">
          下一页
        </button>
      </nav>

      <div v-if="selectedRefundOrder" class="refund-dialog-backdrop" @click.self="closeRefundDialog">
        <form class="refund-dialog" role="dialog" aria-modal="true" aria-labelledby="refund-dialog-title" @submit.prevent="submitRefund">
          <h2 id="refund-dialog-title">申请退款</h2>
          <p>请填写退款理由。提交后由商家审核，你可以在订单页查看进度。</p>
          <label for="refund-reason">退款理由</label>
          <textarea
            id="refund-reason"
            v-model="refundReason"
            maxlength="200"
            required
            :disabled="refundingOrderId !== null"
            placeholder="请填写退款理由"
          />
          <p v-if="refundError" class="form-error" role="alert">{{ refundError }}</p>
          <div class="refund-dialog-actions">
            <button type="button" class="secondary-button" :disabled="refundingOrderId !== null" @click="closeRefundDialog">
              取消
            </button>
            <button type="submit" class="primary-button" :disabled="refundingOrderId !== null">
              {{ refundingOrderId !== null ? '正在提交…' : '提交申请' }}
            </button>
          </div>
        </form>
      </div>
    </div>
  </main>
</template>

<style scoped>
.order-filter { display: flex; gap: 8px; margin-top: 14px; overflow-x: auto; padding-bottom: 2px; }
.order-filter a { flex: 0 0 auto; padding: 7px 11px; border: 1px solid var(--fan-line); border-radius: 999px; background: #fff; color: var(--fan-muted); font-size: 12px; font-weight: 700; text-decoration: none; }
.order-filter a[aria-current="page"] { border-color: var(--fan-button); color: #fff; background: var(--fan-button); }
.order-filter a:focus-visible, .order-pagination button:focus-visible { outline: 3px solid rgba(229, 102, 92, .3); outline-offset: 2px; }
.order-title-row > div { min-width: 0; }
.refund-decision-reason { margin: 8px 0 0; padding: 8px 10px; border-radius: 8px; background: #fff4f2; color: #8a3934; overflow-wrap: anywhere; white-space: pre-wrap; }
.order-status-refund { color: #8a4b10; background: #fff1dd; }
.order-info-grid .order-info-refund { background: #fff8ed; }
.order-info-refund strong { color: #8a4b10; }
.order-status-refund-rejected { color: #8a3934; background: #ffe9e5; }
.order-info-grid .order-info-refund-rejected { background: #fff4f2; }
.order-info-refund-rejected strong { color: #8a3934; }
.order-pagination { display: flex; flex-wrap: wrap; justify-content: center; align-items: center; gap: 12px; margin-top: 16px; color: var(--fan-muted); font-size: 13px; }
.order-pagination button { min-height: 44px; padding: 0 14px; border: 1px solid var(--fan-line); border-radius: 10px; background: #fff; color: var(--fan-button); font: inherit; font-weight: 700; cursor: pointer; }
.order-pagination button:hover:not(:disabled) { border-color: var(--fan-button); }
.order-pagination button:disabled { opacity: .55; cursor: not-allowed; }
.order-action-row { display: flex; gap: 10px; margin-top: 12px; }
.order-action-row button { flex: 1; min-height: 42px; height: 42px; margin-top: 12px; }
.secondary-button { border: 1px solid var(--fan-line); border-radius: 10px; background: #fff; color: var(--fan-muted); font: inherit; font-weight: 700; }
.secondary-button:disabled { opacity: .6; cursor: not-allowed; }
.order-refund-button { color: #c84c47; border-color: #e7b8b5; }
.order-support-row { display: grid; gap: 8px; margin-top: 12px; }
.order-support-link { box-sizing: border-box; display: flex; align-items: center; justify-content: center; min-height: 42px; border: 1px solid var(--fan-line); border-radius: 10px; background: #fff; color: var(--fan-button); font-size: 14px; font-weight: 700; text-decoration: none; }
.order-support-link:focus-visible { outline: 3px solid rgba(229, 102, 92, .24); outline-offset: 2px; }
.support-unread { display: inline-flex; align-items: center; justify-content: center; min-width: 21px; height: 21px; margin-left: 8px; padding: 0 6px; border-radius: 999px; background: #e5665c; color: #fff; font-size: 11px; font-weight: 800; }
.unread-retry { padding: 0 4px; border: 0; background: transparent; color: inherit; font: inherit; text-decoration: underline; cursor: pointer; }
.refund-dialog-backdrop { position: fixed; z-index: 20; inset: 0; display: grid; place-items: center; padding: 20px; background: rgba(16, 29, 50, .45); }
.refund-dialog { width: min(100%, 360px); padding: 22px; border-radius: 16px; background: #fff; box-shadow: 0 18px 48px rgba(16, 29, 50, .24); }
.refund-dialog h2 { margin: 0; font-size: 19px; }
.refund-dialog p { margin: 9px 0 16px; color: var(--fan-muted); font-size: 13px; line-height: 1.6; }
.refund-dialog .form-error { color: #c84c47; }
.refund-dialog label { display: block; margin-bottom: 7px; color: var(--fan-ink); font-size: 13px; font-weight: 700; }
.refund-dialog textarea { box-sizing: border-box; width: 100%; min-height: 96px; padding: 10px; border: 1px solid var(--fan-line); border-radius: 10px; color: var(--fan-ink); font: inherit; resize: vertical; }
.refund-dialog textarea:focus { border-color: var(--fan-button); outline: 3px solid rgba(229, 102, 92, .16); }
.refund-dialog-actions { display: flex; gap: 10px; margin-top: 16px; }
.refund-dialog-actions button { flex: 1; min-height: 42px; border-radius: 10px; font: inherit; font-weight: 700; }
.primary-button { border: 0; background: var(--fan-button); color: #fff; }
.primary-button:disabled { opacity: .6; cursor: not-allowed; }
</style>
