<script setup>
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { activateMerchant, getActivationNotice, getApplication, logout } from '../api/merchant'
import { createNotificationSocket } from '../utils/notification-socket'
import { useMerchantUserStore } from '../stores/merchant-user'

const router = useRouter()
const store = useMerchantUserStore()
const application = ref(null)
const activationNotice = ref(null)
const errorMessage = ref('')
const activating = ref(false)

const statusText = computed(() => ({ PENDING_REVIEW: '等待审核', REJECTED: '审核未通过', ACTIVE: '审核通过' }[application.value?.status] || '状态未知'))
const statusClass = computed(() => ({ PENDING_REVIEW: 'pending', REJECTED: 'rejected', ACTIVE: 'approved' }[application.value?.status] || 'pending'))

let disposed = false
let loadVersion = 0
const notificationSocket = createNotificationSocket({
  WebSocketImpl: window.WebSocket,
  location: window.location,
  schedule: (fn, delay) => window.setTimeout(fn, delay),
  cancelSchedule: id => window.clearTimeout(id),
  onUpdate: () => loadApplicationStatus(),
  onNotice: () => {},
})

async function loadApplicationStatus() {
  if (disposed) return
  const version = ++loadVersion
  const isCurrent = () => !disposed && version === loadVersion
  try {
    const result = (await getApplication()).data
    if (!isCurrent()) return
    const notice = result.status === 'ACTIVE' ? (await getActivationNotice()).data : null
    if (!isCurrent()) return
    application.value = result
    activationNotice.value = notice
    errorMessage.value = ''
  } catch (error) {
    if (!isCurrent()) return
    errorMessage.value = error.message
    if (error.message === '无权访问此接口') router.replace('/dashboard')
  }
}

function stopNotifications() {
  disposed = true
  loadVersion += 1
  notificationSocket.stop()
}

onMounted(() => {
  notificationSocket.connect(store.token)
  return loadApplicationStatus()
})

onBeforeUnmount(stopNotifications)

async function handleActivate() {
  errorMessage.value = ''
  activating.value = true
  try {
    await activateMerchant()
    stopNotifications()
    store.clearLogin()
    router.replace('/login?activated=1')
  } catch (error) {
    errorMessage.value = error.message
  } finally {
    activating.value = false
  }
}

async function handleLogout() {
  stopNotifications()
  try { await logout() } finally { store.clearLogin(); router.replace('/login') }
}
</script>

<template>
  <header class="nav"><div class="nav-left"><i class="brand-square">L</i> LAST 商家中心</div><div class="nav-right"><span>{{ store.user?.username }}</span><button class="text-button" @click="handleLogout">退出登录</button></div></header>
  <main class="workspace">
    <div class="workspace-title"><h1>入驻审核状态</h1><p>平台管理员审核完成后，你可以使用商家后台功能。</p></div>
    <p v-if="errorMessage" class="error">{{ errorMessage }}</p>
    <section v-if="application" class="status-card">
      <div class="status-head"><div><h2>{{ application.merchantName }}</h2><p>提交时间：{{ application.createdAt?.replace('T', ' ') }}</p></div><span class="badge" :class="statusClass">{{ statusText }}</span></div>
      <section v-if="activationNotice" class="activation-notice">
        <strong>{{ activationNotice.title }}</strong>
        <p>{{ activationNotice.content }}</p>
        <button class="primary" :disabled="activating" @click="handleActivate">{{ activating ? '启用中…' : '确认启用并重新登录' }}</button>
      </section>
      <div class="details"><div><span>联系人</span><strong>{{ application.contactName }}</strong></div><div><span>联系电话</span><strong>{{ application.contactPhone }}</strong></div><div class="wide"><span>商家简介</span><strong>{{ application.description }}</strong></div></div>
      <p v-if="application.status === 'REJECTED'" class="alert">驳回原因：{{ application.rejectReason || '请联系平台管理员了解详情。' }}</p>
      <div v-if="application.status === 'REJECTED'" class="status-actions"><RouterLink class="primary action-link" to="/resubmit-application">修改资料并重新提交</RouterLink></div>
    </section>
  </main>
</template>
