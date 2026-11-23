<script setup>
import { computed, nextTick, onBeforeUnmount, onMounted, ref } from 'vue'
import AdminLayout from '../components/AdminLayout.vue'
import request from '../api/request'

const conversations = ref([])
const conversationPage = ref(0)
const conversationTotal = ref(0)
const selectedConversation = ref(null)
const messages = ref([])
const messagePage = ref(0)
const messageTotal = ref(0)
const messageList = ref(null)
const content = ref('')
const loadingConversations = ref(false)
const loadingMessages = ref(false)
const sending = ref(false)
const conversationError = ref('')
const messageError = ref('')
const readError = ref('')
const pageSize = 20
let timer = null
let disposed = false
let selectionVersion = 0
let activeMessageRequest = null
const conversationTotalPages = computed(() => Math.ceil(conversationTotal.value / pageSize))
const messageTotalPages = computed(() => Math.ceil(messageTotal.value / pageSize))
function formatTime(value) { return value ? String(value).replace('T', ' ').replace(/\.\d+$/, '') : '—' }
async function scrollToBottom() { await nextTick(); if (!disposed && messageList.value) messageList.value.scrollTop = messageList.value.scrollHeight }

async function loadConversations(targetPage = conversationPage.value) {
  if (loadingConversations.value || disposed) return
  loadingConversations.value = true
  try {
    const response = await request.get('/platform-support/conversations', { params: { page: targetPage, size: pageSize } })
    if (disposed) return
    conversations.value = response.data?.items || []
    conversationPage.value = response.data?.page ?? targetPage
    conversationTotal.value = response.data?.total || 0
    conversationError.value = ''
  } catch (error) { if (!disposed) conversationError.value = error.message || '加载商家会话失败' }
  finally { if (!disposed) loadingConversations.value = false }
}
async function markMessagesRead(conversationId, items, version) {
  if (disposed || document.hidden || version !== selectionVersion || !items.length) return
  if (!items.some(item => item.senderRole === 'MERCHANT' && !item.read)) { readError.value = ''; return }
  const lastMessageId = items[0].id
  try {
    await request.post(`/platform-support/conversations/${conversationId}/read`, { lastMessageId })
    if (disposed || version !== selectionVersion) return
    for (const message of messages.value) if (message.senderRole === 'MERCHANT' && message.id <= lastMessageId) message.read = true
    readError.value = ''
    await loadConversations()
    window.dispatchEvent(new Event('platform-support-read'))
  } catch (error) { if (!disposed && version === selectionVersion) readError.value = error.message || '标记已读失败' }
}
async function loadMessages(targetPage = messagePage.value, { silent = false, scroll = false } = {}) {
  if (!selectedConversation.value || disposed || activeMessageRequest) return
  const version = selectionVersion
  const conversationId = selectedConversation.value.id
  const previousNewestId = messagePage.value === 0 ? messages.value[messages.value.length - 1]?.id : null
  if (!silent) loadingMessages.value = true
  const task = (async () => {
    try {
      const response = await request.get(`/platform-support/conversations/${conversationId}/messages`, { params: { page: targetPage, size: pageSize } })
      if (disposed || version !== selectionVersion) return
      const items = response.data?.items || []
      const newestId = items[0]?.id
      const hasNew = targetPage === 0 && previousNewestId != null && newestId != null && newestId !== previousNewestId
      messages.value = [...items].reverse()
      messagePage.value = response.data?.page ?? targetPage
      messageTotal.value = response.data?.total || 0
      messageError.value = ''
      if (scroll || hasNew) await scrollToBottom()
      if (targetPage === 0) await markMessagesRead(conversationId, items, version)
    } catch (error) { if (!disposed && version === selectionVersion) messageError.value = error.message || '加载消息失败' }
    finally { if (!disposed && version === selectionVersion) loadingMessages.value = false }
  })()
  activeMessageRequest = task
  try { await task } finally { if (activeMessageRequest === task) activeMessageRequest = null }
}
async function selectConversation(conversation) {
  if (selectedConversation.value?.id === conversation.id) return
  const version = ++selectionVersion
  selectedConversation.value = conversation
  messages.value = []; messagePage.value = 0; messageTotal.value = 0; content.value = ''
  messageError.value = ''; readError.value = ''; loadingMessages.value = true; sending.value = false
  if (activeMessageRequest) await activeMessageRequest
  if (!disposed && version === selectionVersion) await loadMessages(0, { scroll: true })
}
async function changeConversationPage(target) { if (loadingConversations.value || target < 0 || target >= conversationTotalPages.value) return; await loadConversations(target) }
async function changeMessagePage(target) { if (loadingMessages.value || sending.value || activeMessageRequest || target < 0 || target >= messageTotalPages.value) return; await loadMessages(target, { scroll: true }) }
async function refreshMessages() { if (!selectedConversation.value) return; const version = selectionVersion; if (activeMessageRequest) await activeMessageRequest; if (!disposed && version === selectionVersion) await loadMessages(0, { scroll: true }) }
async function sendMessage() {
  const text = content.value.trim()
  const conversation = selectedConversation.value
  if (!conversation || sending.value || loadingMessages.value || !text) return
  if (text.length > 1000) { messageError.value = '消息内容不能超过 1000 个字符'; return }
  const version = selectionVersion
  sending.value = true; messageError.value = ''
  try {
    await request.post(`/platform-support/conversations/${conversation.id}/messages`, { content: text })
    if (disposed || version !== selectionVersion) return
    if (content.value.trim() === text) content.value = ''
    if (activeMessageRequest) await activeMessageRequest
    if (!disposed && version === selectionVersion) await loadMessages(0, { scroll: true })
  } catch (error) { if (!disposed && version === selectionVersion) messageError.value = error.message || '发送消息失败' }
  finally { if (!disposed && version === selectionVersion) sending.value = false }
}
function handleVisibilityChange() { if (document.hidden) return; loadConversations(); if (selectedConversation.value && messagePage.value === 0 && !activeMessageRequest) loadMessages(0, { silent: true }) }
onMounted(() => { loadConversations(); timer = window.setInterval(() => { if (document.hidden) return; loadConversations(); if (selectedConversation.value && messagePage.value === 0 && !sending.value && !activeMessageRequest) loadMessages(0, { silent: true }) }, 1000); document.addEventListener('visibilitychange', handleVisibilityChange) })
onBeforeUnmount(() => { disposed = true; selectionVersion += 1; window.clearInterval(timer); document.removeEventListener('visibilitychange', handleVisibilityChange) })
</script>

<template>
  <AdminLayout><main class="content">
    <div class="page-title"><div><h1>商家咨询</h1><p>查看并回复商家发送给平台的问题。</p></div></div>
    <div class="support-layout"><section class="support-card conversation-card">
      <div class="card-heading"><div><h2>商家会话</h2><p>共 {{ conversationTotal }} 个会话。</p></div><button class="secondary small-button" type="button" :disabled="loadingConversations" @click="loadConversations()">刷新</button></div>
      <p v-if="conversationError" class="support-error" role="alert">{{ conversationError }}</p>
      <div class="conversation-list"><div v-if="loadingConversations && !conversations.length" class="empty-state">正在加载会话…</div><div v-else-if="!conversations.length && !conversationError" class="empty-state">暂无商家会话。</div>
        <button v-for="conversation in conversations" :key="conversation.id" class="conversation-item" :class="{ selected: selectedConversation?.id === conversation.id }" type="button" @click="selectConversation(conversation)"><span class="conversation-avatar">{{ String(conversation.merchantId).slice(-2) }}</span><span class="conversation-details"><strong>{{ conversation.merchantName || '未知商家' }}</strong><span>商家 #{{ conversation.merchantId }}</span><small>创建于 {{ formatTime(conversation.createdAt) }}</small></span><span v-if="conversation.unreadCount > 0" class="unread-badge" :aria-label="`${conversation.unreadCount} 条未读消息`">{{ conversation.unreadCount > 99 ? '99+' : conversation.unreadCount }}</span></button>
      </div>
      <div v-if="conversationTotalPages > 1" class="pagination"><button class="secondary small-button" type="button" :disabled="conversationPage === 0 || loadingConversations" @click="changeConversationPage(conversationPage - 1)">上一页</button><span>{{ conversationPage + 1 }} / {{ conversationTotalPages }}</span><button class="secondary small-button" type="button" :disabled="conversationPage >= conversationTotalPages - 1 || loadingConversations" @click="changeConversationPage(conversationPage + 1)">下一页</button></div>
    </section><section class="support-card chat-card">
      <div v-if="!selectedConversation" class="empty-chat"><h2>选择一个商家会话</h2><p>点击左侧商家后，可以查看消息并回复。</p></div>
      <template v-else><div class="card-heading"><div><h2>{{ selectedConversation.merchantName || '未知商家' }}</h2><p>商家 #{{ selectedConversation.merchantId }} · 新消息会自动显示</p></div><button class="secondary small-button" type="button" :disabled="loadingMessages || sending" @click="refreshMessages">刷新消息</button></div>
        <p v-if="messageError" class="support-error" role="alert">{{ messageError }}</p><p v-if="readError" class="support-error" role="status">消息已显示，但未读状态暂时无法更新，稍后会重试。</p>
        <div ref="messageList" class="message-list" aria-live="polite"><div v-if="loadingMessages && !messages.length" class="empty-state">正在加载消息…</div><div v-else-if="!messages.length && !messageError" class="empty-state">暂无聊天消息。</div><template v-else><article v-for="message in messages" :key="message.id" class="message-row" :class="{ 'message-row-mine': message.senderRole === 'ADMIN' }"><div class="message-content"><div class="message-meta"><span>{{ message.senderRole === 'ADMIN' ? '我' : '商家' }}</span><time>{{ formatTime(message.createdAt) }}</time></div><p class="message-bubble">{{ message.content }}</p></div></article></template></div>
        <div v-if="messageTotalPages > 1" class="pagination"><button class="secondary small-button" type="button" :disabled="messagePage >= messageTotalPages - 1 || loadingMessages || sending" @click="changeMessagePage(messagePage + 1)">更早消息</button><span>{{ messagePage + 1 }} / {{ messageTotalPages }}</span><button class="secondary small-button" type="button" :disabled="messagePage === 0 || loadingMessages || sending" @click="changeMessagePage(messagePage - 1)">较新消息</button></div>
        <form class="message-form" @submit.prevent="sendMessage"><label for="platform-support-message">回复商家</label><textarea id="platform-support-message" v-model="content" maxlength="1000" placeholder="请输入回复内容" :disabled="sending" /><div class="message-form-footer"><span>{{ content.length }} / 1000</span><button class="primary" type="submit" :disabled="sending || loadingMessages || !content.trim()">{{ sending ? '发送中…' : '发送消息' }}</button></div></form>
      </template>
    </section></div>
  </main></AdminLayout>
</template>

<style scoped>
.support-layout { display: grid; grid-template-columns: minmax(240px, 320px) minmax(0, 1fr); align-items: stretch; height: min(720px, max(540px, calc(100vh - 210px))); gap: 18px; }
.support-card { min-width: 0; overflow: hidden; border: 1px solid #d9e0e9; border-radius: 14px; background: #fff; }.conversation-card, .chat-card { display: flex; flex-direction: column; min-height: 0; }
.card-heading { display: flex; flex-shrink: 0; align-items: center; justify-content: space-between; gap: 14px; min-height: 84px; padding: 16px 20px; border-bottom: 1px solid #e6e9ee; }.card-heading h2 { margin: 0; color: #26374d; font-size: 18px; }.card-heading p { margin: 7px 0 0; color: #788491; font-size: 13px; }.small-button { min-height: 36px; padding: 0 12px; font-size: 13px; }
.support-error { flex-shrink: 0; margin: 10px 16px; padding: 10px 12px; border-radius: 8px; color: #a53d37; background: #fff0ef; font-size: 13px; }
.conversation-list { flex: 1; min-height: 0; overflow-y: auto; padding: 10px; }.conversation-item { display: flex; align-items: flex-start; gap: 12px; width: 100%; padding: 14px; border: 1px solid transparent; border-radius: 10px; background: transparent; color: inherit; text-align: left; cursor: pointer; }.conversation-item:hover { background: #f6f8fb; }.conversation-item.selected { border-color: #cbd4e2; background: #edf1f7; }
.conversation-avatar { display: grid; width: 38px; height: 38px; flex: 0 0 38px; place-items: center; border-radius: 11px; color: #40516e; background: #e8edf5; font-size: 13px; font-weight: 800; }.conversation-details { display: grid; min-width: 0; flex: 1; gap: 5px; }.conversation-details strong { color: #26374d; font-size: 14px; }.conversation-details span, .conversation-details small { color: #788491; font-size: 12px; }.unread-badge { display: inline-flex; min-width: 22px; height: 22px; align-items: center; justify-content: center; padding: 0 6px; border-radius: 999px; color: #fff; background: #e5665c; font-size: 11px; font-weight: 700; }
.empty-state, .empty-chat { padding: 32px 16px; color: #788491; text-align: center; font-size: 14px; }.empty-chat { display: flex; flex: 1; flex-direction: column; align-items: center; justify-content: center; }.empty-chat h2 { margin: 0; color: #26374d; font-size: 18px; }.empty-chat p { margin-top: 10px; }
.message-list { flex: 1; min-height: 0; overflow-y: auto; padding: 20px; background: #f7f9fc; }.message-row { display: flex; justify-content: flex-start; margin-bottom: 18px; }.message-row-mine { justify-content: flex-end; }.message-content { max-width: min(80%, 520px); }.message-meta { display: flex; flex-wrap: wrap; gap: 8px; margin-bottom: 6px; color: #84909e; font-size: 12px; }.message-row-mine .message-meta { justify-content: flex-end; }.message-bubble { margin: 0; padding: 11px 14px; border: 1px solid #e1e6ed; border-radius: 12px; color: #273443; background: #fff; line-height: 1.6; overflow-wrap: anywhere; white-space: pre-wrap; }.message-row-mine .message-bubble { border-color: #40516e; color: #fff; background: #40516e; }
.pagination { display: flex; flex-shrink: 0; align-items: center; justify-content: center; gap: 10px; padding: 10px; border-top: 1px solid #e6e9ee; color: #788491; font-size: 12px; }.pagination button:disabled { cursor: not-allowed; opacity: .5; }
.message-form { flex-shrink: 0; padding: 16px 20px; border-top: 1px solid #e6e9ee; background: #fff; }.message-form label { display: block; margin-bottom: 8px; color: #394252; font-size: 13px; font-weight: 700; }.message-form textarea { box-sizing: border-box; width: 100%; height: 80px; padding: 10px 12px; border: 1px solid #dce1e8; border-radius: 9px; color: #1e2430; background: #fbfcfe; font: inherit; resize: none; }.message-form textarea:focus { outline: none; border-color: #e5665c; box-shadow: 0 0 0 3px rgba(229,102,92,.12); }.message-form-footer { display: flex; align-items: center; justify-content: space-between; gap: 12px; margin-top: 10px; }.message-form-footer span { color: #84909e; font-size: 12px; }.message-form-footer .primary { min-height: 40px; }
@media (max-width: 760px) { .support-layout { grid-template-columns: 1fr; height: auto; }.conversation-card { min-height: 260px; max-height: 360px; }.chat-card { height: 620px; } }
</style>
