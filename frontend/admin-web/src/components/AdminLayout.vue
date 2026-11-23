<script setup>
import { onBeforeUnmount, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import request from '../api/request'
import { logout } from '../api/admin'
import { useAdminUserStore } from '../stores/admin-user'

const router = useRouter()
const store = useAdminUserStore()
const platformUnreadCount = ref(null)
const platformUnreadError = ref('')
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
function handleVisibilityChange() { if (!document.hidden) loadPlatformUnreadCount() }
onMounted(() => { loadPlatformUnreadCount(); unreadTimer = window.setInterval(() => { if (!document.hidden) loadPlatformUnreadCount() }, 5000); document.addEventListener('visibilitychange', handleVisibilityChange); window.addEventListener('platform-support-read', loadPlatformUnreadCount) })
onBeforeUnmount(() => { disposed = true; window.clearInterval(unreadTimer); document.removeEventListener('visibilitychange', handleVisibilityChange); window.removeEventListener('platform-support-read', loadPlatformUnreadCount) })
async function handleLogout() { try { await logout() } finally { store.clearLogin(); router.replace('/login') } }
</script>

<template>
  <div class="app-shell">
    <aside class="sidebar">
      <div class="sidebar-brand"><i class="sidebar-icon">L</i> LAST 管理端</div>
      <nav class="menu"><RouterLink to="/dashboard">管理首页</RouterLink><RouterLink to="/merchant-reviews">商家审核</RouterLink><RouterLink to="/album-reviews">专辑审核</RouterLink><RouterLink to="/activity-reviews">活动审核</RouterLink><RouterLink to="/waitlist">候补管理</RouterLink><RouterLink to="/orders">订单管理</RouterLink><RouterLink class="platform-support-link" to="/platform-support"><span>商家咨询</span><span v-if="platformUnreadCount > 0" class="unread-badge" :aria-label="`${platformUnreadCount} 条未读商家消息`">{{ platformUnreadCount > 99 ? '99+' : platformUnreadCount }}</span></RouterLink><RouterLink to="/recovery">异常请求核对</RouterLink></nav>
      <p v-if="platformUnreadError" class="unread-error" role="status">未读消息暂时无法更新。 <button class="retry-button" type="button" @click="loadPlatformUnreadCount">重试</button></p>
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
