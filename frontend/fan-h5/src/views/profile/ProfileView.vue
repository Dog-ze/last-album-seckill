<script setup>
import { onMounted, onBeforeUnmount, ref } from 'vue'
import { useRouter } from 'vue-router'
import { getCurrentUser, logout } from '../../api/auth'
import { getUnreadNotificationCount } from '../../api/notification'
import { getSupportUnreadCount } from '../../api/support'
import { getPlatformUnreadCount } from '../../api/platform-support'
import { useUserStore } from '../../stores/user'

const router = useRouter()
const userStore = useUserStore()
const errorMessage = ref('')
const unreadCount = ref(null)
const platformUnreadCount = ref(0)
let platformUnreadRequest = 0
let unreadRequest = 0
let unreadTimer = null
let disposed = false
async function refreshUnread() {
  const current = ++unreadRequest
  try { const [notices, support] = await Promise.all([getUnreadNotificationCount(), getSupportUnreadCount()]); if (current === unreadRequest) unreadCount.value = Number(notices.data?.count ?? 0) + Number(support.data?.unreadCount ?? 0) }
  catch { if (current === unreadRequest) unreadCount.value = null }
}

async function refreshPlatformUnread() {
  if (disposed) return
  const version = ++platformUnreadRequest
  try {
    const { data } = await getPlatformUnreadCount()
    if (!disposed && version === platformUnreadRequest) {
      platformUnreadCount.value = data.unreadCount
    }
  } catch {
    // Keep the previous count until the next refresh.
  }
}

function refreshAllUnread() {
  return Promise.all([refreshUnread(), refreshPlatformUnread()])
}

onMounted(async () => {
  try {
    const result = await getCurrentUser()
    if (disposed || !userStore.setUser(result.data)) return
  } catch (error) {
    if (disposed || !userStore.ensureCurrentSession()) return
    errorMessage.value = error.message || '账号信息加载失败，请刷新重试。'
    return
  }
  await refreshAllUnread()
  if (!disposed) unreadTimer = window.setInterval(() => { if (!document.hidden) refreshAllUnread() }, 5000)
})
window.addEventListener('fan-notifications-changed', refreshAllUnread)
window.addEventListener('fan-platform-unread-changed', refreshPlatformUnread)
onBeforeUnmount(() => {
  disposed = true
  unreadRequest += 1
  platformUnreadRequest += 1
  window.clearInterval(unreadTimer)
  window.removeEventListener('fan-notifications-changed', refreshAllUnread)
  window.removeEventListener('fan-platform-unread-changed', refreshPlatformUnread)
})

async function handleLogout() {
  try {
    await logout()
  } catch (error) {
    if (!disposed && userStore.ensureCurrentSession()) {
      errorMessage.value = error.message || '退出失败，请重试。'
    }
    return
  }
  if (!disposed && userStore.clearLogin()) await router.replace('/login')
}
</script>

<template>
  <main class="fan-page">
    <div class="shell">
      <div class="brand"><i class="record-mark" /> LAST</div>
      <section class="profile-card">
        <h1>我的账号</h1>
        <p class="profile-id"><span class="status-dot" />当前已登录</p>
        <p v-if="errorMessage" class="form-error">{{ errorMessage }}</p>
        <div v-if="userStore.user" class="user-info">
          <div><span>账号</span><strong>{{ userStore.user.username }}</strong></div>
          <div><span>角色</span><strong>粉丝</strong></div>
          <div><span>用户编号</span><strong>#{{ userStore.user.id }}</strong></div>
        </div>

        <section class="shortcut-section" aria-label="常用功能">
          <div class="shortcut-heading">
            <h2>常用功能</h2>
            <span>订单与候补</span>
          </div>
          <div class="shortcut-grid">
            <RouterLink class="shortcut-card pending-shortcut" to="/orders?status=PENDING_PAYMENT">
              <span class="shortcut-symbol">付</span>
              <strong>待付款</strong>
              <small>查看付款倒计时</small>
            </RouterLink>
            <RouterLink class="shortcut-card purchased-shortcut" to="/orders?status=PAID">
              <span class="shortcut-symbol">藏</span>
              <strong>已购专辑</strong>
              <small>查看已付款专辑</small>
            </RouterLink>
            <RouterLink class="shortcut-card waitlist-shortcut" to="/waitlist">
              <span class="shortcut-symbol">候</span>
              <strong>候补中心</strong>
              <small>查看候补进度</small>
            </RouterLink>
          </div>
          <RouterLink class="notification-entry" to="/notifications"><span class="notification-icon">信</span><span class="notification-text"><strong>消息通知</strong><small>{{ unreadCount === null ? '查看消息' : unreadCount > 0 ? `${unreadCount} 条未读消息` : '暂无未读消息' }}</small></span><span v-if="unreadCount > 0" class="notification-count">{{ unreadCount > 99 ? '99+' : unreadCount }}</span><span class="notification-arrow">›</span></RouterLink>
          <RouterLink class="notification-entry" to="/platform-support">
            <span class="notification-icon">询</span>
            <span class="notification-text">
              <strong>联系平台</strong>
              <small>发起咨询或查看历史会话</small>
            </span>
            <span v-if="platformUnreadCount > 0" class="notification-count"
                  :aria-label="`${platformUnreadCount} 条未读平台回复`">
              {{ platformUnreadCount > 99 ? '99+' : platformUnreadCount }}
            </span>
            <span v-else class="notification-arrow" aria-hidden="true">›</span>
          </RouterLink>
        </section>

        <RouterLink class="primary-button activity-entry-button" to="/activity">查看活动</RouterLink>
        <button class="secondary-button" type="button" @click="handleLogout">退出登录</button>
      </section>
    </div>
  </main>
</template>

<style scoped>
.notification-entry { display:flex; align-items:center; gap:10px; margin-top:8px; padding:12px; border:1px solid var(--fan-line); border-radius:11px; color:var(--fan-ink); text-decoration:none; }.notification-entry:hover { border-color:#b7bfcb; background:#fafbfc; }.notification-entry:focus-visible { outline:3px solid rgba(229,102,92,.24); outline-offset:3px; }.notification-icon { display:grid; width:34px; height:34px; place-items:center; border-radius:9px; background:#edf1f6; color:var(--fan-button); font-weight:800; }.notification-text { display:grid; flex:1; gap:4px; }.notification-text strong { font-size:13px; }.notification-text small { color:var(--fan-muted); font-size:11px; }.notification-count { display:grid; min-width:22px; height:22px; place-items:center; padding:0 4px; border-radius:999px; background:var(--fan-accent); color:#fff; font-size:11px; }.notification-arrow { color:#9ba6b4; font-size:24px; }
.profile-card { margin-top: 42px; }

.shortcut-section { margin: 25px 0 20px; }

.shortcut-heading { display: flex; align-items: baseline; justify-content: space-between; margin-bottom: 10px; }

.shortcut-heading h2 { margin: 0; color: var(--fan-ink); font-size: 16px; letter-spacing: -.02em; }

.shortcut-heading span { color: var(--fan-muted); font-size: 12px; }

.shortcut-grid { display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); gap: 8px; }

.shortcut-card { min-width: 0; padding: 12px 9px 11px; border: 1px solid var(--fan-line); border-radius: 11px; color: var(--fan-ink); text-decoration: none; transition: border-color .16s ease, transform .16s ease, background .16s ease; }

.shortcut-card:hover { border-color: #b7bfcb; background: #fafbfc; transform: translateY(-1px); }

.shortcut-card:focus-visible { outline: 3px solid rgba(229, 102, 92, .24); outline-offset: 3px; }

.shortcut-symbol { display: grid; width: 28px; height: 28px; place-items: center; margin-bottom: 10px; border-radius: 8px; color: #fff; background: var(--fan-button); font-size: 13px; font-weight: 800; }

.purchased-shortcut .shortcut-symbol { background: #5b697e; }

.waitlist-shortcut .shortcut-symbol { background: var(--fan-accent); }

.shortcut-card strong, .shortcut-card small { display: block; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }

.shortcut-card strong { font-size: 13px; }

.shortcut-card small { margin-top: 5px; color: var(--fan-muted); font-size: 11px; line-height: 1.35; }

@media (max-width: 430px) {
  .profile-card { margin-top: 28px; }
  .shortcut-card { padding: 10px 7px; }
  .shortcut-symbol { margin-bottom: 8px; }
  .shortcut-card strong { font-size: 12px; }
  .shortcut-card small { font-size: 10px; }
}
</style>
