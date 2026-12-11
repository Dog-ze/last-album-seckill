<script setup>
import { onBeforeUnmount, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { getMerchantProfile, logout } from '../api/merchant'
import { getSupportUnreadCount } from '../api/support'
import request from '../api/request'
import RefundReviewEntry from '../components/RefundReviewEntry.vue'
import { useMerchantUserStore } from '../stores/merchant-user'

const router = useRouter()
const store = useMerchantUserStore()
const merchant = ref(null)
const errorMessage = ref('')
const supportUnreadCount = ref(null)
const unreadError = ref('')
const platformUnreadCount = ref(null)
const platformUnreadError = ref('')
let loadingPlatformUnread = false
let unreadTimer = null
let loadingUnread = false
let disposed = false

async function loadSupportUnreadCount() {
  if (loadingUnread || disposed) return
  loadingUnread = true
  try {
    const response = await getSupportUnreadCount()
    if (!disposed) { supportUnreadCount.value = response.data.unreadCount; unreadError.value = '' }
  } catch (error) {
    if (!disposed) unreadError.value = error.message || '未读消息加载失败'
  } finally { loadingUnread = false }
}
async function loadPlatformUnreadCount() {
  if (loadingPlatformUnread || disposed) return
  loadingPlatformUnread = true
  try { const response = await request.get('/platform-support/unread-count'); if (!disposed) { platformUnreadCount.value = response.data.unreadCount; platformUnreadError.value = '' } }
  catch (error) { if (!disposed) platformUnreadError.value = error.message || '平台消息加载失败' }
  finally { loadingPlatformUnread = false }
}
function handleVisibilityChange() { if (!document.hidden) { loadSupportUnreadCount(); loadPlatformUnreadCount() } }
onMounted(() => {
  getMerchantProfile().then((response) => { if (!disposed) merchant.value = response.data }).catch((error) => { if (!disposed) errorMessage.value = error.message })
  loadSupportUnreadCount()
  loadPlatformUnreadCount()
  unreadTimer = window.setInterval(() => { if (!document.hidden) { loadSupportUnreadCount(); loadPlatformUnreadCount() } }, 5000)
  document.addEventListener('visibilitychange', handleVisibilityChange)
})
onBeforeUnmount(() => { disposed = true; window.clearInterval(unreadTimer); document.removeEventListener('visibilitychange', handleVisibilityChange) })
async function handleLogout() { try { await logout() } finally { store.clearLogin(); router.replace('/login') } }
</script>

<template>
  <header class="nav"><div class="nav-left"><i class="brand-square">L</i> LAST 商家中心</div><div class="nav-right"><span>{{ store.user?.username }}</span><button class="text-button" @click="handleLogout">退出登录</button></div></header>
  <main class="workspace">
    <div class="workspace-banner dashboard-banner"><div class="workspace-title"><span class="workspace-kicker">MERCHANT DESK</span><h1>商家后台</h1><p>专辑与限量活动的日常工作台。</p></div><div class="workspace-banner-side dashboard-date"><span>LAST / 商家中心</span><strong>在线</strong></div></div>
    <p v-if="errorMessage" class="error">{{ errorMessage }}</p>
    <div class="stats"><section class="stat"><span>商家状态</span><strong>正常经营</strong></section><section class="stat"><span>已上架专辑</span><strong>—</strong></section><section class="stat"><span>进行中活动</span><strong>—</strong></section></div>
    <section v-if="merchant" class="merchant-card"><h2>{{ merchant.merchantName }}</h2><p class="panel-intro">{{ merchant.description }}</p><div class="details"><div><span>联系人</span><strong>{{ merchant.contactName }}</strong></div><div><span>联系电话</span><strong>{{ merchant.contactPhone }}</strong></div></div></section>
    <section class="placeholder-card dashboard-feature-card" style="margin-top: 22px"><h2>商品与活动管理</h2><p>创建专辑、管理活动，并查看候补队列和递补记录。</p><div class="dashboard-actions"><RouterLink class="primary action-link" to="/albums">管理专辑</RouterLink><RouterLink class="secondary action-link" to="/activities">管理活动</RouterLink><RouterLink class="secondary action-link" to="/waitlist">候补管理</RouterLink><RefundReviewEntry /></div></section>
    <section class="placeholder-card dashboard-feature-card" style="margin-top: 22px"><div class="support-card-heading"><h2>订单咨询</h2><span v-if="supportUnreadCount > 0" class="unread-badge" :aria-label="`${supportUnreadCount} 条未读客服消息`">{{ supportUnreadCount > 99 ? '99+' : supportUnreadCount }}</span></div><p>查看粉丝针对订单提出的问题，并与粉丝沟通。</p><p v-if="unreadError" class="unread-error" role="status">未读消息暂时无法更新。 <button type="button" class="text-button" @click="loadSupportUnreadCount">重试</button></p><div class="dashboard-actions"><RouterLink class="primary action-link support-entry" to="/support">查看订单咨询 <span v-if="supportUnreadCount > 0" class="entry-unread">{{ supportUnreadCount > 99 ? '99+' : supportUnreadCount }}</span></RouterLink></div></section>
    <section class="placeholder-card dashboard-feature-card" style="margin-top: 22px"><div class="support-card-heading"><h2>联系平台</h2><span v-if="platformUnreadCount > 0" class="unread-badge" :aria-label="`${platformUnreadCount} 条未读平台消息`">{{ platformUnreadCount > 99 ? '99+' : platformUnreadCount }}</span></div><p>咨询活动审核、发布或订单相关问题。</p><p v-if="platformUnreadError" class="unread-error" role="status">平台消息暂时无法更新。 <button type="button" class="text-button" @click="loadPlatformUnreadCount">重试</button></p><div class="dashboard-actions"><RouterLink class="primary action-link support-entry" to="/platform-support">联系平台 <span v-if="platformUnreadCount > 0" class="entry-unread">{{ platformUnreadCount > 99 ? '99+' : platformUnreadCount }}</span></RouterLink></div></section>
  </main>
</template>

<style scoped>
.support-card-heading { display: flex; align-items: flex-start; gap: 10px; }
.support-card-heading h2 { margin-bottom: 10px; }
.unread-badge, .entry-unread { display: inline-flex; min-width: 22px; height: 22px; align-items: center; justify-content: center; padding: 0 6px; border-radius: 999px; font-size: 12px; font-weight: 700; }
.unread-badge { color: #fff; background: #e5665c; }
.support-entry { gap: 9px; }
.entry-unread { color: #a83d35; background: #fff; }
.unread-error { margin-top: 10px !important; color: #a53d37 !important; font-size: 13px; }
</style>
