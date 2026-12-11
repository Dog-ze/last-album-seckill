<script setup>
import { computed, nextTick, onBeforeUnmount, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import request from '../api/request'
import { logout } from '../api/merchant'
import { useMerchantUserStore } from '../stores/merchant-user'
import { createSupportSender } from '../../../shared/support-send.mjs'

const router = useRouter()
const store = useMerchantUserStore()
const supportSender = createSupportSender()
const conversation = ref(null)
const messages = ref([])
const messageList = ref(null)
const content = ref('')
const page = ref(0)
const total = ref(0)
const size = 20
const loading = ref(false)
const sending = ref(false)
const errorMessage = ref('')
const readError = ref('')
const totalPages = computed(() => Math.ceil(total.value / size))
let timer = null
let disposed = false
let activeRequest = null
let lastNewestId = null

function formatTime(value) { return value ? String(value).replace('T', ' ').replace(/\.\d+$/, '') : '—' }
async function handleLogout() { try { await logout() } finally { store.clearLogin(); router.replace('/login') } }
async function scrollToBottom() { await nextTick(); if (!disposed && messageList.value) messageList.value.scrollTop = messageList.value.scrollHeight }

async function loadMessages(targetPage = page.value, { silent = false, scroll = false } = {}) {
  if (!conversation.value || disposed || activeRequest) return
  if (!silent) loading.value = true
  const task = (async () => {
    try {
      const response = await request.get(`/platform-support/conversations/${conversation.value.id}/messages`, { params: { page: targetPage, size } })
      if (disposed) return
      const items = response.data?.items || []
      const newestId = items[0]?.id || null
      const hasNew = targetPage === 0 && lastNewestId !== null && newestId !== null && newestId !== lastNewestId
      messages.value = [...items].reverse()
      total.value = response.data?.total || 0
      page.value = response.data?.page ?? targetPage
      errorMessage.value = ''
      if (targetPage === 0) lastNewestId = newestId
      if (scroll || hasNew) await scrollToBottom()
      if (targetPage === 0 && !document.hidden && items.some(item => item.senderRole === 'ADMIN' && !item.read)) {
        try {
          await request.post(`/platform-support/conversations/${conversation.value.id}/read`, { lastMessageId: newestId })
          if (!disposed) { readError.value = ''; for (const item of messages.value) if (item.senderRole === 'ADMIN' && item.id <= newestId) item.read = true }
        } catch (error) { if (!disposed) readError.value = error.message || '标记消息已读失败' }
      }
    } catch (error) { if (!disposed) errorMessage.value = error.message || '加载消息失败' }
    finally { if (!disposed) loading.value = false }
  })()
  activeRequest = task
  try { await task } finally { if (activeRequest === task) activeRequest = null }
}
async function initialize() {
  if (disposed || loading.value) return
  loading.value = true; errorMessage.value = ''
  try { const response = await request.post('/platform-support/conversation'); if (!disposed) { conversation.value = response.data; await loadMessages(0, { scroll: true }) } }
  catch (error) { if (!disposed) errorMessage.value = error.message || '获取平台会话失败' }
  finally { if (!disposed) loading.value = false }
}
async function refreshLatest() { if (!conversation.value) return initialize(); if (activeRequest) await activeRequest; if (!disposed) await loadMessages(0, { scroll: true }) }
async function changePage(target) { if (loading.value || sending.value || activeRequest || target < 0 || target >= totalPages.value) return; await loadMessages(target, { scroll: true }) }
async function sendMessage() {
  const text = content.value.trim()
  if (!conversation.value || sending.value || loading.value || !text) return
  if (text.length > 1000) { errorMessage.value = '消息内容不能超过 1000 个字符'; return }
  sending.value = true; errorMessage.value = ''
  try {
    const attempt = supportSender.prepare(conversation.value.id, text)
    await request.post(`/platform-support/conversations/${attempt.conversationId}/messages`, {
      content: attempt.content,
      clientMessageId: attempt.clientMessageId,
    })
    supportSender.confirm(attempt)
    if (disposed) return
    if (content.value.trim() === text) content.value = ''
    if (activeRequest) await activeRequest
    if (!disposed) await loadMessages(0, { scroll: true })
  } catch (error) { if (!disposed) errorMessage.value = error.message || '发送消息失败' }
  finally { if (!disposed) sending.value = false }
}
function handleVisibilityChange() { if (!document.hidden && conversation.value && page.value === 0) loadMessages(0, { silent: true }) }
onMounted(() => { initialize(); timer = window.setInterval(() => { if (!document.hidden && conversation.value && page.value === 0 && !sending.value && !activeRequest) loadMessages(0, { silent: true }) }, 1000); document.addEventListener('visibilitychange', handleVisibilityChange) })
onBeforeUnmount(() => { disposed = true; window.clearInterval(timer); document.removeEventListener('visibilitychange', handleVisibilityChange) })
</script>

<template>
  <header class="nav"><div class="nav-left"><i class="brand-square">L</i> LAST 商家中心</div><div class="nav-right"><RouterLink class="nav-link" to="/dashboard">返回首页</RouterLink><span>{{ store.user?.username }}</span><button class="text-button" type="button" @click="handleLogout">退出登录</button></div></header>
  <main class="workspace"><div class="workspace-banner support-banner"><div class="workspace-title"><span class="workspace-kicker">PLATFORM SUPPORT</span><h1>联系平台</h1><p>活动、审核或订单问题可以在这里与平台沟通。</p></div></div>
    <section class="chat-card"><div class="chat-heading"><div><h2>平台客服</h2><p>新消息会自动显示。</p></div><button class="secondary small-button" type="button" :disabled="loading || sending" @click="refreshLatest">刷新消息</button></div>
      <p v-if="errorMessage" class="chat-error" role="alert">{{ errorMessage }} <button v-if="!conversation" class="text-button" type="button" @click="initialize">重试</button></p>
      <p v-if="readError" class="chat-error" role="status">消息已显示，但未读状态暂时无法更新，稍后会重试。</p>
      <div ref="messageList" class="message-list" aria-live="polite"><div v-if="loading && !messages.length" class="empty-state">正在加载消息…</div><div v-else-if="!messages.length && !errorMessage" class="empty-state">暂无消息，可以先向平台说明你的问题。</div><template v-else><article v-for="message in messages" :key="message.id" class="message-row" :class="{ 'message-row-mine': message.senderRole === 'MERCHANT' }"><div class="message-content"><div class="message-meta"><span>{{ message.senderRole === 'MERCHANT' ? '我' : '平台' }}</span><time>{{ formatTime(message.createdAt) }}</time></div><p class="message-bubble">{{ message.content }}</p></div></article></template></div>
      <div v-if="totalPages > 1" class="pagination"><button class="secondary small-button" type="button" :disabled="page >= totalPages - 1 || loading || sending" @click="changePage(page + 1)">更早消息</button><span>{{ page + 1 }} / {{ totalPages }}</span><button class="secondary small-button" type="button" :disabled="page <= 0 || loading || sending" @click="changePage(page - 1)">较新消息</button></div>
      <form class="message-form" @submit.prevent="sendMessage"><label for="platform-message">发送给平台</label><textarea id="platform-message" v-model="content" maxlength="1000" placeholder="请输入想咨询的问题" :disabled="sending || !conversation" /><div class="message-form-footer"><span>{{ content.length }} / 1000</span><button class="primary" type="submit" :disabled="sending || loading || !conversation || !content.trim()">{{ sending ? '发送中…' : '发送消息' }}</button></div></form>
    </section>
  </main>
</template>

<style scoped>
.support-banner { min-height: 128px; }
.chat-card { display: flex; flex-direction: column; height: min(720px, max(540px, calc(100vh - 230px))); min-height: 0; overflow: hidden; border: 1px solid #d9dde4; border-radius: 14px; background: #fff; box-shadow: 0 9px 24px rgba(35,43,58,.035); }
.chat-heading { display: flex; flex-shrink: 0; align-items: center; justify-content: space-between; gap: 14px; min-height: 92px; padding: 18px 20px; border-bottom: 1px solid #e6e9ee; }
.chat-heading h2 { margin: 0; color: #1e2430; font-size: 18px; }.chat-heading p { margin: 7px 0 0; color: #788491; font-size: 13px; }
.small-button { min-height: 36px; padding: 0 12px; font-size: 13px; }
.chat-error { flex-shrink: 0; margin: 10px 16px; padding: 10px 12px; border-radius: 8px; color: #a53d37; background: #fff0ef; font-size: 13px; }
.message-list { flex: 1; min-height: 0; overflow-y: auto; padding: 20px; background: #f7f9fc; }.empty-state { padding: 32px 16px; color: #788491; text-align: center; font-size: 14px; }
.message-row { display: flex; justify-content: flex-start; margin-bottom: 18px; }.message-row-mine { justify-content: flex-end; }.message-content { max-width: min(80%, 520px); }.message-meta { display: flex; flex-wrap: wrap; gap: 8px; margin-bottom: 6px; color: #84909e; font-size: 12px; }.message-row-mine .message-meta { justify-content: flex-end; }
.message-bubble { margin: 0; padding: 11px 14px; border: 1px solid #e1e6ed; border-radius: 12px; color: #273443; background: #fff; line-height: 1.6; overflow-wrap: anywhere; white-space: pre-wrap; }.message-row-mine .message-bubble { border-color: #40516e; color: #fff; background: #40516e; }
.pagination { display: flex; flex-shrink: 0; align-items: center; justify-content: center; gap: 10px; padding: 10px; border-top: 1px solid #e6e9ee; color: #788491; font-size: 12px; }.pagination button:disabled { cursor: not-allowed; opacity: .5; }
.message-form { flex-shrink: 0; padding: 16px 20px; border-top: 1px solid #e6e9ee; background: #fff; }.message-form label { display: block; margin-bottom: 8px; color: #394252; font-size: 13px; font-weight: 700; }.message-form textarea { box-sizing: border-box; width: 100%; height: 80px; padding: 10px 12px; border: 1px solid #dce1e8; border-radius: 9px; outline: none; color: #1e2430; background: #fbfcfe; resize: none; }.message-form textarea:focus { border-color: #e5665c; box-shadow: 0 0 0 3px rgba(229,102,92,.12); }.message-form-footer { display: flex; align-items: center; justify-content: space-between; gap: 12px; margin-top: 10px; }.message-form-footer span { color: #84909e; font-size: 12px; }.message-form-footer .primary { min-height: 40px; }
@media (max-width: 760px) { .chat-card { height: 620px; } .chat-heading, .message-list, .message-form { padding: 16px; } }
</style>
