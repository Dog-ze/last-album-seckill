<script setup>
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import { getMyNotifications, markNotificationRead, markAllMessagesRead } from '../../api/notification'
import { getMerchantMessages } from '../../api/support'

const notifications = ref([])
const selectedCategory = ref('all')
const unreadOnly = ref(false)
const page = ref(0)
const size = 20
const total = ref(0)
const loading = ref(false)
const errorMessage = ref('')
const markingIds = ref([])
const markingAll = ref(false)
const markAllError = ref('')
const merchantMessages = ref([])
const merchantPage = ref(0)
const merchantTotalPages = ref(0)
const merchantLoading = ref(false)
const merchantError = ref('')
let latestRequestId = 0
let latestMerchantRequestId = 0
let refreshTimer = null
const totalPages = computed(() => Math.max(1, Math.ceil(total.value / size)))
function formatTime(value) { return value ? String(value).replace('T', ' ').replace(/\.\d+$/, '') : '—' }
async function loadNotifications() {
  const requestId = ++latestRequestId
  loading.value = true
  errorMessage.value = ''
  try {
    const response = await getMyNotifications({ unreadOnly: unreadOnly.value, page: page.value, size })
    if (requestId !== latestRequestId) return
    notifications.value = Array.isArray(response.data?.items) ? response.data.items : []
    total.value = Number(response.data?.total || 0)
  } catch (error) {
    if (requestId !== latestRequestId) return
    notifications.value = []
    total.value = 0
    errorMessage.value = error.message || '消息加载失败'
  } finally { if (requestId === latestRequestId) loading.value = false }
}
async function loadMerchantMessages({ silent = false } = {}) {
  const requestId = ++latestMerchantRequestId
  if (!silent) merchantLoading.value = true
  try {
    const response = await getMerchantMessages(unreadOnly.value, merchantPage.value, size)
    if (requestId !== latestMerchantRequestId) return
    merchantMessages.value = response.data.items
    merchantTotalPages.value = response.data.totalPages
    merchantError.value = ''
  } catch (error) {
    if (requestId === latestMerchantRequestId) merchantError.value = error.message || '商家消息加载失败'
  } finally { if (requestId === latestMerchantRequestId) merchantLoading.value = false }
}
async function changeFilter(value) { if (markingAll.value || unreadOnly.value === value) return; unreadOnly.value = value; page.value = 0; merchantPage.value = 0; await Promise.all([loadNotifications(), loadMerchantMessages()]) }
async function changePage(next) { if (markingAll.value || loading.value || next < 0 || next >= totalPages.value) return; page.value = next; await loadNotifications() }
async function changeMerchantPage(next) { if (markingAll.value || merchantLoading.value || next < 0 || next >= merchantTotalPages.value) return; merchantPage.value = next; await loadMerchantMessages() }
async function markRead(notification) {
  if (markingAll.value || notification.read || markingIds.value.includes(notification.id)) return
  markingIds.value = [...markingIds.value, notification.id]
  errorMessage.value = ''
  try {
    await markNotificationRead(notification.id)
    if (unreadOnly.value) {
      if (notifications.value.length === 1 && page.value > 0) page.value -= 1
      await loadNotifications()
    } else {
      notifications.value = notifications.value.map(item => item.id === notification.id ? { ...item, read: true } : item)
    }
  } catch (error) { errorMessage.value = error.message || '标记已读失败' }
  finally { markingIds.value = markingIds.value.filter(id => id !== notification.id) }
}
async function markAllRead() {
  if (markingAll.value || markingIds.value.length || loading.value || merchantLoading.value) return
  markingAll.value = true
  errorMessage.value = ''
  markAllError.value = ''
  try {
    await markAllMessagesRead()
    latestRequestId += 1
    latestMerchantRequestId += 1
    if (unreadOnly.value) { page.value = 0; merchantPage.value = 0 }
    await Promise.all([loadNotifications(), loadMerchantMessages()])
  } catch (error) { markAllError.value = error.message || '全部已读操作失败' }
  finally { markingAll.value = false }
}
onMounted(() => {
  loadNotifications()
  loadMerchantMessages()
  refreshTimer = window.setInterval(() => { if (!document.hidden && !markingAll.value) loadMerchantMessages({ silent: true }) }, 5000)
})
function refreshFromSocket() { if (!markingAll.value) { page.value = 0; loadNotifications() } }
window.addEventListener('fan-notifications-changed', refreshFromSocket)
onBeforeUnmount(() => { latestRequestId += 1; latestMerchantRequestId += 1; window.clearInterval(refreshTimer); window.removeEventListener('fan-notifications-changed', refreshFromSocket) })
</script>

<template>
  <main class="fan-page"><div class="shell">
    <header class="fan-nav"><RouterLink class="brand" to="/activity"><i class="record-mark" />LAST</RouterLink><RouterLink class="profile-link" to="/profile">返回我的</RouterLink></header>
    <section class="notification-heading"><h1>消息通知</h1><p>查看商家回复和候补等消息。</p></section>
    <nav class="category-tabs" aria-label="消息类型">
      <button v-for="category in [{ value: 'all', label: '全部消息' }, { value: 'merchant', label: '商家消息' }, { value: 'system', label: '系统消息' }]" :key="category.value" type="button" :class="{ active: selectedCategory === category.value }" :aria-pressed="selectedCategory === category.value" @click="selectedCategory = category.value">{{ category.label }}</button>
    </nav>
    <nav class="notification-filters" aria-label="消息状态筛选"><button type="button" :class="{ active: !unreadOnly }" :aria-pressed="!unreadOnly" :disabled="markingAll" @click="changeFilter(false)">全部状态</button><button type="button" :class="{ active: unreadOnly }" :aria-pressed="unreadOnly" :disabled="markingAll" @click="changeFilter(true)">未读消息</button><button type="button" class="read-all" :disabled="markingAll || markingIds.length > 0 || loading || merchantLoading" @click="markAllRead">{{ markingAll ? '处理中…' : '全部已读' }}</button></nav>
    <p v-if="markAllError" class="form-error" role="alert">{{ markAllError }}</p>
    <section v-show="selectedCategory !== 'system'" class="merchant-section" aria-label="商家消息"><h2 class="section-title">商家消息</h2>
      <p v-if="merchantError" class="form-error">{{ merchantError }} <button class="retry-button" type="button" @click="loadMerchantMessages()">重试</button></p>
      <div v-if="merchantLoading && !merchantMessages.length" class="activity-loading">正在加载商家消息…</div>
      <div v-else-if="!merchantMessages.length && !merchantError" class="activity-loading">{{ unreadOnly ? '暂无未读商家消息。' : '暂无商家消息。' }}</div>
      <div v-else class="notification-list"><RouterLink v-for="message in merchantMessages" :key="message.id" class="notification-card merchant-message" :class="{ unread: !message.read }" :to="`/orders/${message.orderId}/support`"><div class="title-row"><div class="title"><span v-if="!message.read" class="unread-dot" aria-label="未读" /><h2>商家回复 · 订单 #{{ message.orderId }}</h2></div><span class="read-status">{{ message.read ? '已读' : '未读' }}</span></div><p class="notification-content">{{ message.content }}</p><p class="notification-time">{{ formatTime(message.createdAt) }}　查看聊天 ›</p></RouterLink></div>
      <div v-if="merchantTotalPages > 1" class="pagination"><span>第 {{ merchantPage + 1 }} / {{ merchantTotalPages }} 页</span><div><button type="button" :disabled="merchantPage === 0 || merchantLoading" @click="changeMerchantPage(merchantPage - 1)">上一页</button><button type="button" :disabled="merchantPage + 1 >= merchantTotalPages || merchantLoading" @click="changeMerchantPage(merchantPage + 1)">下一页</button></div></div>
    </section>
    <section v-show="selectedCategory !== 'merchant'" aria-label="系统消息">
    <h2 class="section-title">系统消息</h2>
    <p v-if="errorMessage" class="form-error">{{ errorMessage }} <button class="retry-button" type="button" @click="loadNotifications">重试</button></p>
    <section v-if="loading" class="activity-loading">正在加载消息…</section><section v-else-if="!notifications.length && !errorMessage" class="activity-loading">{{ unreadOnly ? '暂无未读消息。' : '暂无消息通知。' }}</section>
    <div v-else-if="notifications.length" class="notification-list"><article v-for="notification in notifications" :key="notification.id" class="notification-card" :class="{ unread: !notification.read }"><div class="title-row"><div class="title"><span v-if="!notification.read" class="unread-dot" aria-label="未读" /><h2>{{ notification.title }}</h2></div><span class="read-status">{{ notification.read ? '已读' : '未读' }}</span></div><p class="notification-content">{{ notification.content }}</p><p class="notification-time">{{ formatTime(notification.createdAt) }}</p><div class="notification-actions"><button v-if="!notification.read" class="read-button" type="button" :disabled="markingIds.includes(notification.id)" @click="markRead(notification)">{{ markingIds.includes(notification.id) ? '处理中…' : '标记已读' }}</button><RouterLink v-if="['WAITLIST_OFFERED', 'PAYMENT_REMINDER'].includes(notification.type)" class="order-link" to="/orders?status=PENDING_PAYMENT">查看待付款订单</RouterLink><RouterLink v-else-if="['PAYMENT_SUCCESS', 'REFUND_REVIEW_RESULT'].includes(notification.type)" class="order-link" to="/orders?status=PAID">查看已购订单</RouterLink></div></article></div>
    <div v-if="total > size" class="pagination"><span>第 {{ page + 1 }} / {{ totalPages }} 页</span><div><button type="button" :disabled="page === 0 || loading" @click="changePage(page - 1)">上一页</button><button type="button" :disabled="page + 1 >= totalPages || loading" @click="changePage(page + 1)">下一页</button></div></div>
    </section>
  </div></main>
</template>

<style scoped>
.category-tabs { display:grid; grid-template-columns:repeat(3,minmax(0,1fr)); gap:4px; padding:4px; margin-bottom:14px; border:1px solid #dfe5ed; border-radius:12px; background:#e8ebf0; }
.category-tabs button { min-height:38px; padding:7px 4px; border:0; border-radius:9px; background:transparent; color:#71809a; font:inherit; font-size:13px; font-weight:700; cursor:pointer; }
.category-tabs button.active { color:#fff; background:#40516e; box-shadow:0 2px 6px rgba(44,53,69,.16); }
.category-tabs button:focus-visible { outline:3px solid #ed7269; outline-offset:2px; }
.section-title { margin: 22px 2px 12px; color: var(--fan-ink); font-size: 16px; }.merchant-message { display: block; color: inherit; text-decoration: none; }.merchant-message:focus-visible { outline: 3px solid rgba(229,102,92,.24); outline-offset: 2px; }.notification-filters { flex-wrap: wrap; }
.notification-filters .read-all { margin-left:auto; color:var(--fan-button); }.notification-filters .read-all:disabled { opacity:.5; cursor:not-allowed; }
.notification-heading { margin:0 2px 18px; }.notification-heading h1 { margin:0 0 8px; color:var(--fan-ink); font-size:29px; letter-spacing:-.045em; }.notification-heading p { margin:0; color:var(--fan-muted); font-size:14px; line-height:1.6; }.notification-filters { display:flex; gap:8px; margin-bottom:16px; }.notification-filters button { padding:8px 13px; border:1px solid var(--fan-line); border-radius:999px; background:#fff; color:var(--fan-muted); font:inherit; font-size:12px; font-weight:700; cursor:pointer; }.notification-filters button.active { border-color:var(--fan-button); background:var(--fan-button); color:#fff; }.notification-list { display:grid; gap:12px; }.notification-card { padding:16px; border:1px solid var(--fan-line); border-radius:14px; background:#fff; }.notification-card.unread { border-color:#d9b7b2; background:#fffdfc; }.title-row,.title { display:flex; align-items:center; }.title-row { justify-content:space-between; gap:12px; }.title { min-width:0; gap:8px; }.title h2 { margin:0; color:var(--fan-ink); font-size:16px; }.unread-dot { flex:0 0 auto; width:8px; height:8px; border-radius:50%; background:var(--fan-accent); }.read-status,.notification-time { color:var(--fan-muted); font-size:12px; }.notification-content { margin:12px 0; color:#53657a; font-size:14px; line-height:1.7; overflow-wrap:anywhere; }.notification-time { margin:0; }.notification-actions { display:flex; flex-wrap:wrap; gap:10px; align-items:center; margin-top:14px; }.notification-actions:empty { display:none; }.read-button,.order-link,.pagination button { display:inline-flex; align-items:center; justify-content:center; min-height:36px; padding:0 12px; border:1px solid var(--fan-line); border-radius:8px; background:#fff; color:var(--fan-button); font:inherit; font-size:12px; font-weight:700; text-decoration:none; cursor:pointer; }.order-link { border-color:var(--fan-button); background:var(--fan-button); color:#fff; }.read-button:disabled,.pagination button:disabled { opacity:.5; cursor:not-allowed; }.pagination { display:flex; justify-content:space-between; gap:12px; align-items:center; margin-top:16px; color:var(--fan-muted); font-size:12px; }.pagination div { display:flex; gap:8px; }.retry-button { padding:0; border:0; background:transparent; color:inherit; font:inherit; font-weight:700; text-decoration:underline; cursor:pointer; }
</style>
