<script setup>
import { onBeforeUnmount, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import request from '../api/request'
import { logout } from '../api/admin'
import { getFanSupportUnread } from '../api/fan-support'
import { useAdminUserStore } from '../stores/admin-user'

const router = useRouter()
const store = useAdminUserStore()
const refundCount = ref(0)
const refundCountError = ref(false)
let refundFetchVersion = 0
const platformUnreadCount = ref(null)
const platformUnreadError = ref('')
const fanUnreadCount = ref(0)
const fanUnreadError = ref(false)
let loadingFanUnread = false
let fanUnreadRefreshPending = false
let unreadTimer = null
let loadingUnread = false
let disposed = false
async function loadPlatformUnreadCount() {
  if (loadingUnread || disposed) return
  loadingUnread = true
  try { const response = await request.get('/platform-support/unread-count'); if (!disposed) { platformUnreadCount.value = response.data.unreadCount; platformUnreadError.value = '' } }
  catch (error) { if (!disposed) platformUnreadError.value = error.message || '平台消息未读数量加载失败' }
  finally { loadingUnread = false }
}
async function loadFanUnreadCount() {
  if (disposed || loadingFanUnread) return
  loadingFanUnread = true
  try {
    const { data } = await getFanSupportUnread()
    if (!disposed) {
      fanUnreadCount.value = data.unreadCount
      fanUnreadError.value = false
    }
  } catch {
    if (!disposed) fanUnreadError.value = true
  } finally {
    loadingFanUnread = false
    if (!disposed && fanUnreadRefreshPending) {
      fanUnreadRefreshPending = false
      loadFanUnreadCount()
    }
  }
}

function handleFanSupportRead() {
  if (loadingFanUnread) {
    fanUnreadRefreshPending = true
    return
  }
  loadFanUnreadCount()
}

async function loadRefundCount() {
  const version = ++refundFetchVersion
  try {
    const { data } = await request.get('/admin/refund-reviews', { params: { page: 0, size: 1 } })
    if (!disposed && version === refundFetchVersion) {
      refundCount.value = data.total
      refundCountError.value = false
    }
  } catch {
    if (!disposed && version === refundFetchVersion) refundCountError.value = true
  }
}

function refreshUnreadCounts() {
  loadRefundCount()
  loadPlatformUnreadCount()
  loadFanUnreadCount()
}

function handleVisibilityChange() {
  if (!document.hidden) refreshUnreadCounts()
}
onMounted(() => {
  refreshUnreadCounts()
  unreadTimer = window.setInterval(handleVisibilityChange, 5000)
  document.addEventListener('visibilitychange', handleVisibilityChange)
  window.addEventListener('platform-support-read', loadPlatformUnreadCount)
  window.addEventListener('fan-support-read', handleFanSupportRead)
  window.addEventListener('refund-reviewed', loadRefundCount)
})
onBeforeUnmount(() => {
  disposed = true
  window.clearInterval(unreadTimer)
  document.removeEventListener('visibilitychange', handleVisibilityChange)
  window.removeEventListener('platform-support-read', loadPlatformUnreadCount)
  window.removeEventListener('fan-support-read', handleFanSupportRead)
  window.removeEventListener('refund-reviewed', loadRefundCount)
})
async function handleLogout() { try { await logout() } finally { store.clearLogin(); router.replace('/login') } }
</script>

<template>
  <div class="app-shell">
    <aside class="sidebar">
      <div class="sidebar-brand"><i class="sidebar-icon">L</i> LAST 管理端</div>
      <nav class="menu"><RouterLink to="/dashboard">管理首页</RouterLink><RouterLink to="/merchant-reviews">商家审核</RouterLink><RouterLink to="/album-reviews">专辑审核</RouterLink><RouterLink to="/activity-reviews">活动审核</RouterLink><RouterLink to="/waitlist">候补管理</RouterLink><RouterLink to="/orders">订单管理</RouterLink>
        <RouterLink class="platform-support-link" to="/refund-reviews">
          <span>退款待办</span>
          <span v-if="refundCount > 0" class="unread-badge" :aria-label="refundCount + ' 笔待平台审核退款'">
            {{ refundCount > 99 ? '99+' : refundCount }}
          </span>
        </RouterLink>
        <RouterLink class="platform-support-link" to="/platform-support"><span>商家咨询</span><span v-if="platformUnreadCount > 0" class="unread-badge" :aria-label="`${platformUnreadCount} 条未读商家消息`">{{ platformUnreadCount > 99 ? '99+' : platformUnreadCount }}</span></RouterLink>
        <RouterLink class="platform-support-link" to="/fan-support">
          <span>用户咨询</span>
          <span v-if="fanUnreadCount > 0" class="unread-badge"
                :aria-label="fanUnreadCount + ' 条未读用户消息'">
            {{ fanUnreadCount > 99 ? '99+' : fanUnreadCount }}
          </span>
        </RouterLink>
        <RouterLink to="/recovery">异常请求核对</RouterLink></nav>
      <p v-if="platformUnreadError || fanUnreadError || refundCountError" class="unread-error" role="status">侧栏数量暂时无法更新。 <button class="retry-button" type="button" @click="refreshUnreadCounts">重试</button></p>
    </aside>
    <section class="main-area"><header class="topbar"><span>{{ store.user?.username }}</span><button class="text-button" @click="handleLogout">退出登录</button></header><slot /></section>
  </div>
</template>

<style scoped>
.platform-support-link { display: flex; align-items: center; justify-content: space-between; gap: 8px; }
.unread-badge { display: inline-flex; min-width: 22px; height: 22px; align-items: center; justify-content: center; padding: 0 6px; border-radius: 999px; color: #fff; background: #e5665c; font-size: 11px; font-weight: 700; }
.unread-error { margin: 12px; color: #d96b61; font-size: 12px; line-height: 1.5; }
.retry-button { padding: 0; border: 0; color: inherit; background: transparent; font: inherit; text-decoration: underline; cursor: pointer; }
</style>
