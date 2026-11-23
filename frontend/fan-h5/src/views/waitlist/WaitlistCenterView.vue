<script setup>
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import { getMyOrders } from '../../api/order'
import { getMyWaitlist, leaveWaitlist } from '../../api/waitlist'
import { getPaymentCountdownText } from '../../utils/order'

const entries = ref([])
const orders = ref([])
const loading = ref(true)
const errorMessage = ref('')
const leavingActivityId = ref(null)
const now = ref(Date.now())
let clockTimer = null

const orderMap = computed(() => new Map(orders.value.map((order) => [order.id, order])))

function statusText(status) {
  return {
    WAITING: '候补中',
    OFFERED: '已获得付款资格',
    FULFILLED: '已兑现',
    EXPIRED: '已失效',
    CANCELLED: '已退出候补',
  }[status] || '未知状态'
}

function formatDateTime(value) {
  return value ? value.replace('T', ' ') : '--'
}

function offerText(entry) {
  const order = entry.orderId ? orderMap.value.get(entry.orderId) : null
  return order ? getPaymentCountdownText(order, now.value) : '正在生成付款信息…'
}

async function loadData() {
  loading.value = true
  errorMessage.value = ''
  try {
    const [waitlistResponse, orderResponse] = await Promise.all([getMyWaitlist(), getMyOrders()])
    entries.value = waitlistResponse.data
    orders.value = orderResponse.data
  } catch (error) {
    errorMessage.value = error.message
  } finally {
    loading.value = false
  }
}

async function submitLeave(entry) {
  if (leavingActivityId.value !== null) return
  leavingActivityId.value = entry.activityId
  errorMessage.value = ''
  try {
    await leaveWaitlist(entry.activityId)
    await loadData()
  } catch (error) {
    errorMessage.value = error.message
  } finally {
    leavingActivityId.value = null
  }
}

onMounted(async () => {
  await loadData()
  clockTimer = window.setInterval(() => { now.value = Date.now() }, 1000)
})

onBeforeUnmount(() => window.clearInterval(clockTimer))
</script>

<template>
  <main class="fan-page">
    <div class="shell">
      <header class="fan-nav">
        <RouterLink class="brand" to="/activity"><i class="record-mark" />LAST</RouterLink>
        <RouterLink class="profile-link" to="/profile">返回我的</RouterLink>
      </header>

      <section class="page-heading">
        <h1>我的候补</h1>
        <p>库存售罄后加入候补，获得资格后请在 15 分钟内付款。</p>
      </section>

      <p v-if="errorMessage" class="form-error">{{ errorMessage }}</p>
      <section v-if="loading" class="activity-loading">正在加载候补记录…</section>
      <section v-else-if="entries.length === 0" class="activity-loading">暂无候补记录。</section>

      <div v-else class="waitlist-list">
        <article v-for="entry in entries" :key="entry.id" class="waitlist-card">
          <div class="waitlist-title-row">
            <div>
              <h2>活动 #{{ entry.activityId }}</h2>
              <p>加入时间：{{ formatDateTime(entry.joinedAt) }}</p>
            </div>
            <span class="waitlist-status">{{ statusText(entry.status) }}</span>
          </div>

          <template v-if="entry.status === 'OFFERED'">
            <p class="offer-tip">你已获得付款资格，请尽快完成付款。</p>
            <div class="waitlist-info"><span>付款倒计时</span><strong>{{ offerText(entry) }}</strong></div>
            <RouterLink v-if="entry.orderId" class="primary-button payment-link" to="/orders">前往付款</RouterLink>
          </template>
          <p v-else-if="entry.status === 'FULFILLED'" class="waitlist-tip">已完成付款，候补已兑现。</p>
          <p v-else-if="entry.status === 'EXPIRED'" class="waitlist-tip">付款超时，本次候补资格已失效。</p>
          <p v-else-if="entry.status === 'CANCELLED'" class="waitlist-tip">你已主动退出本场活动候补。</p>
          <button v-if="entry.status === 'WAITING'" class="secondary-button leave-button" :disabled="leavingActivityId === entry.activityId" @click="submitLeave(entry)">
            {{ leavingActivityId === entry.activityId ? '正在退出…' : '退出候补' }}
          </button>
        </article>
      </div>
    </div>
  </main>
</template>

<style scoped>
.page-heading { margin: 0 2px 20px; }.page-heading h1 { margin: 0 0 8px; font-size: 29px; letter-spacing: -.045em; }.page-heading p { margin: 0; color: var(--fan-muted); font-size: 14px; line-height: 1.6; }.waitlist-list { display: grid; gap: 12px; }.waitlist-card { padding: 16px; border: 1px solid var(--fan-line); border-radius: 14px; background: #fff; }.waitlist-title-row { display: flex; justify-content: space-between; gap: 10px; }.waitlist-title-row h2 { margin: 0 0 5px; font-size: 17px; }.waitlist-title-row p, .waitlist-tip, .offer-tip { margin: 0; color: var(--fan-muted); font-size: 13px; line-height: 1.6; }.waitlist-status { height: fit-content; padding: 4px 7px; border-radius: 999px; color: var(--fan-button); background: #eef1f5; font-size: 11px; font-weight: 800; }.offer-tip { margin-top: 14px; color: var(--fan-accent); font-weight: 700; }.waitlist-info { display: flex; justify-content: space-between; margin-top: 12px; padding: 11px; border-radius: 9px; background: #f7f8fa; }.waitlist-info span { color: var(--fan-muted); font-size: 13px; }.waitlist-info strong { color: var(--fan-accent); font-size: 14px; }.waitlist-tip { margin-top: 14px; }.payment-link { display: flex; align-items: center; justify-content: center; height: 42px; margin-top: 14px; color: #fff; text-decoration: none; }.leave-button { height: 42px; margin-top: 14px; }
</style>
