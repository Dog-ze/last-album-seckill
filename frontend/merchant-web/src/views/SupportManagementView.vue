<script setup>
import { computed, nextTick, onBeforeUnmount, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { logout } from '../api/merchant'
import SupportOrderInfo from '../components/SupportOrderInfo.vue'
import { getConversationMessages, getMerchantConversations, markSupportMessagesRead, sendConversationMessage } from '../api/support'
import { useMerchantUserStore } from '../stores/merchant-user'

const router = useRouter()
const store = useMerchantUserStore()
const conversations = ref([])
const conversationPage = ref(0)
const conversationTotalPages = ref(0)
const conversationTotalElements = ref(0)
const selectedConversation = ref(null)
const messages = ref([])
const messageList = ref(null)
const messagePage = ref(0)
const messageTotalPages = ref(0)
const messageTotalElements = ref(0)
const messageContent = ref('')
const loadingConversations = ref(false)
const loadingMessages = ref(false)
const sending = ref(false)
const conversationError = ref('')
const messageError = ref('')
const readError = ref('')
const pageSize = 20
let refreshTimer = null
let conversationTimer = null
let disposed = false
let selectionVersion = 0
let activeMessageRequest = null
const lastReadMessageIds = new Map()

const conversationPageText = computed(() => conversationTotalPages.value ? `${conversationPage.value + 1} / ${conversationTotalPages.value}` : '0 / 0')
const messagePageText = computed(() => messageTotalPages.value ? `${messagePage.value + 1} / ${messageTotalPages.value}` : '0 / 0')
function formatTime(value) { return value ? value.replace('T', ' ').slice(0, 19) : '—' }
async function handleLogout() { try { await logout() } finally { store.clearLogin(); router.replace('/login') } }

async function loadConversations(page = conversationPage.value, { silent = false } = {}) {
  if (loadingConversations.value) return
  loadingConversations.value = true
  if (!silent) conversationError.value = ''
  try {
    const response = await getMerchantConversations(page, pageSize)
    if (disposed) return
    conversations.value = response.data.items
    conversationPage.value = response.data.page
    conversationTotalPages.value = response.data.totalPages
    conversationTotalElements.value = response.data.totalElements
    conversationError.value = ''
  } catch (error) {
    if (!disposed) conversationError.value = error.message || '加载客服会话失败'
  } finally {
    if (!disposed) loadingConversations.value = false
  }
}

async function markDisplayedMessagesRead(conversationId, displayedMessages, version) {
  if (disposed || document.hidden || version !== selectionVersion || !displayedMessages.length) return
  const lastMessageId = displayedMessages[displayedMessages.length - 1].id
  if (!lastMessageId || lastMessageId <= (lastReadMessageIds.get(conversationId) || 0)) return
  try {
    await markSupportMessagesRead(conversationId, lastMessageId)
    lastReadMessageIds.set(conversationId, lastMessageId)
    if (disposed || version !== selectionVersion) return
    readError.value = ''
    await loadConversations(conversationPage.value, { silent: true })
  } catch (error) {
    if (!disposed && version === selectionVersion) readError.value = error.message || '标记已读失败'
  }
}

function changeConversationPage(target) {
  if (loadingConversations.value || target < 0 || target >= conversationTotalPages.value) return
  loadConversations(target)
}

async function loadMessages(targetPage = messagePage.value, { latest = false, silent = false } = {}) {
  if (!selectedConversation.value || activeMessageRequest) return
  const version = selectionVersion
  const conversationId = selectedConversation.value.id
  if (!silent) loadingMessages.value = true
  const task = (async () => {
    let loaded = false
    try {
      let response = await getConversationMessages(conversationId, targetPage, pageSize)
      if (disposed || version !== selectionVersion) return
      const hasNewMessages = silent && response.data.totalElements > messageTotalElements.value
      const lastPage = Math.max(response.data.totalPages - 1, 0)
      if ((latest || hasNewMessages) && lastPage !== targetPage) {
        response = await getConversationMessages(conversationId, lastPage, pageSize)
        if (disposed || version !== selectionVersion) return
      }
      messages.value = response.data.items
      messagePage.value = response.data.page
      messageTotalPages.value = response.data.totalPages
      messageTotalElements.value = response.data.totalElements
      messageError.value = ''
      loaded = true
      if (hasNewMessages && !disposed && version === selectionVersion) {
        await nextTick()
        if (!disposed && version === selectionVersion && messageList.value) messageList.value.scrollTop = messageList.value.scrollHeight
      }
    } catch (error) {
      if (!disposed && version === selectionVersion) messageError.value = error.message || '加载聊天记录失败'
    } finally {
      if (!disposed && version === selectionVersion) loadingMessages.value = false
    }
    if (latest && !disposed && version === selectionVersion) {
      await nextTick()
      if (!disposed && version === selectionVersion && messageList.value) {
        messageList.value.scrollTop = messageList.value.scrollHeight
      }
    }
    if (loaded && !disposed && version === selectionVersion && (messageTotalPages.value === 0 || messagePage.value >= messageTotalPages.value - 1)) {
      await nextTick()
      await markDisplayedMessagesRead(conversationId, messages.value, version)
    }
  })()
  activeMessageRequest = task
  try { await task } finally { if (activeMessageRequest === task) activeMessageRequest = null }
}

async function selectConversation(conversation) {
  if (selectedConversation.value?.id === conversation.id) return
  const version = ++selectionVersion
  selectedConversation.value = conversation
  messages.value = []
  messageContent.value = ''
  messagePage.value = 0
  messageTotalPages.value = 0
  messageTotalElements.value = 0
  messageError.value = ''
  readError.value = ''
  loadingMessages.value = true
  sending.value = false
  if (activeMessageRequest) await activeMessageRequest
  if (!disposed && version === selectionVersion) await loadMessages(0, { latest: true })
}

function changeMessagePage(target) {
  if (target < 0 || target >= messageTotalPages.value || loadingMessages.value || sending.value || activeMessageRequest) return
  loadMessages(target)
}

async function submitMessage() {
  const content = messageContent.value.trim()
  const conversation = selectedConversation.value
  if (!conversation || sending.value || loadingMessages.value) return
  if (!content) { messageError.value = '请输入消息内容'; return }
  if (content.length > 1000) { messageError.value = '消息内容不能超过 1000 个字符'; return }
  const version = selectionVersion
  sending.value = true
  messageError.value = ''
  try {
    await sendConversationMessage(conversation.id, content)
    if (disposed || version !== selectionVersion) return
    if (messageContent.value.trim() === content) messageContent.value = ''
    if (activeMessageRequest) await activeMessageRequest
    if (!disposed && version === selectionVersion) await loadMessages(messagePage.value, { latest: true })
  } catch (error) {
    if (!disposed && version === selectionVersion) messageError.value = error.message || '发送消息失败'
  } finally {
    if (!disposed && version === selectionVersion) sending.value = false
  }
}

function handleVisibilityChange() {
  if (document.hidden) return
  loadConversations(conversationPage.value, { silent: true })
  if (selectedConversation.value && !activeMessageRequest && !sending.value) loadMessages(messagePage.value, { silent: true })
}
onMounted(() => {
  loadConversations()
  refreshTimer = window.setInterval(() => {
    if (!document.hidden && selectedConversation.value && !loadingMessages.value && !sending.value && !activeMessageRequest) {
      loadMessages(messagePage.value, { silent: true })
    }
  }, 500)
  conversationTimer = window.setInterval(() => {
    if (!document.hidden) loadConversations(conversationPage.value, { silent: true })
  }, 5000)
  document.addEventListener('visibilitychange', handleVisibilityChange)
})
onBeforeUnmount(() => { disposed = true; selectionVersion += 1; window.clearInterval(refreshTimer); window.clearInterval(conversationTimer); document.removeEventListener('visibilitychange', handleVisibilityChange) })
</script>

<template>
  <header class="nav"><div class="nav-left"><i class="brand-square">L</i> LAST 商家中心</div><div class="nav-right"><RouterLink class="nav-link" to="/dashboard">返回首页</RouterLink><span>{{ store.user?.username }}</span><button class="text-button" type="button" @click="handleLogout">退出登录</button></div></header>
  <main class="workspace">
    <div class="workspace-banner support-banner"><div class="workspace-title"><span class="workspace-kicker">ORDER SUPPORT</span><h1>订单咨询</h1><p>查看粉丝针对订单提出的问题，并及时回复。</p></div><div class="workspace-banner-side"><span>咨询会话</span><strong>{{ conversationTotalElements }}</strong></div></div>
    <div class="support-layout">
      <section class="support-card conversation-card">
        <div class="card-heading"><div><h2>客服会话</h2><p>选择一条会话查看聊天记录。</p></div><button class="secondary small-button" type="button" :disabled="loadingConversations" @click="loadConversations()">刷新</button></div>
        <p v-if="conversationError" class="support-error" role="alert">{{ conversationError }} <button type="button" class="text-button" @click="loadConversations()">重试</button></p>
        <div v-if="loadingConversations && !conversations.length" class="empty-state">正在加载会话…</div>
        <div v-else-if="!conversations.length && !conversationError" class="empty-state">暂无订单咨询。</div>
        <div v-else class="conversation-list">
          <button v-for="conversation in conversations" :key="conversation.id" type="button" class="conversation-item" :class="{ selected: selectedConversation?.id === conversation.id }" :aria-pressed="selectedConversation?.id === conversation.id" @click="selectConversation(conversation)">
            <span class="conversation-avatar">{{ String(conversation.fanId).slice(-2) }}</span><span class="conversation-details"><strong>订单 #{{ conversation.orderId }}</strong><span>粉丝 #{{ conversation.fanId }}</span><small>创建于 {{ formatTime(conversation.createdAt) }}</small></span><span v-if="conversation.unreadCount > 0" class="conversation-unread" :aria-label="`${conversation.unreadCount} 条未读消息`">{{ conversation.unreadCount > 99 ? '99+' : conversation.unreadCount }}</span>
          </button>
        </div>
        <div v-if="conversationTotalPages > 1" class="pagination"><button class="secondary small-button" type="button" :disabled="conversationPage <= 0 || loadingConversations" @click="changeConversationPage(conversationPage - 1)">上一页</button><span>{{ conversationPageText }}</span><button class="secondary small-button" type="button" :disabled="conversationPage >= conversationTotalPages - 1 || loadingConversations" @click="changeConversationPage(conversationPage + 1)">下一页</button></div>
      </section>
      <section class="support-card chat-card">
        <div v-if="!selectedConversation" class="empty-chat"><div class="empty-chat-icon">✉</div><h2>选择一个会话</h2><p>选择左侧会话后，可以查看并回复粉丝消息。</p></div>
        <template v-else>
          <div class="chat-heading"><div><h2>订单 #{{ selectedConversation.orderId }}</h2><p>粉丝 #{{ selectedConversation.fanId }} · 有新消息时自动显示</p></div><button class="secondary small-button" type="button" :disabled="loadingMessages || sending" @click="loadMessages(messagePage, { latest: true })">刷新消息</button></div>
          <SupportOrderInfo :conversation-id="selectedConversation.id" />
          <p v-if="messageError" class="support-error message-error" role="alert">{{ messageError }}</p>
          <p v-if="readError" class="support-error message-error" role="status">消息已显示，但未读状态暂时无法更新，稍后会重试。</p>
          <div ref="messageList" class="message-list" aria-live="polite">
            <div v-if="loadingMessages" class="empty-state">正在加载消息…</div><div v-else-if="!messages.length" class="empty-state">暂无聊天消息。</div>
            <template v-else><article v-for="message in messages" :key="message.id" class="message-row" :class="{ 'message-row-mine': message.senderRole === 'MERCHANT' }"><div class="message-content"><div class="message-meta"><span>{{ message.senderRole === 'MERCHANT' ? '我' : message.senderRole === 'FAN' ? '粉丝' : '其他' }}</span><time>{{ formatTime(message.createdAt) }}</time></div><p class="message-bubble">{{ message.content }}</p></div></article></template>
          </div>
          <div v-if="messageTotalPages > 1" class="pagination message-pagination"><button class="secondary small-button" type="button" :disabled="messagePage <= 0 || loadingMessages || sending" @click="changeMessagePage(messagePage - 1)">上一页</button><span>{{ messagePageText }}</span><button class="secondary small-button" type="button" :disabled="messagePage >= messageTotalPages - 1 || loadingMessages || sending" @click="changeMessagePage(messagePage + 1)">下一页</button></div>
          <form class="message-form" @submit.prevent="submitMessage"><label for="merchant-support-message">回复粉丝</label><textarea id="merchant-support-message" v-model="messageContent" maxlength="1000" placeholder="请输入回复内容" :disabled="sending" /><div class="message-form-footer"><span>{{ messageContent.length }} / 1000</span><button class="primary" type="submit" :disabled="sending || loadingMessages || !messageContent.trim()">{{ sending ? '发送中…' : '发送消息' }}</button></div></form>
        </template>
      </section>
    </div>
  </main>
</template>

<style scoped>
.support-banner { min-height: 128px; }
.support-layout { display: grid; grid-template-columns: minmax(260px, 340px) minmax(0, 1fr); align-items: stretch; height: min(720px, max(540px, calc(100vh - 230px))); gap: 18px; }
.support-card { min-width: 0; border: 1px solid #d9dde4; border-radius: 14px; background: #fff; box-shadow: 0 9px 24px rgba(35, 43, 58, .035); }
.conversation-card { display: flex; flex-direction: column; min-height: 0; overflow: hidden; }
.card-heading, .chat-heading { display: flex; flex-shrink: 0; align-items: center; justify-content: space-between; gap: 14px; min-height: 92px; padding: 18px 20px; border-bottom: 1px solid #e6e9ee; }
.card-heading h2, .chat-heading h2 { margin: 0; color: #1e2430; font-size: 18px; }
.card-heading p, .chat-heading p { margin: 7px 0 0; color: #788491; font-size: 13px; line-height: 1.5; }
.small-button { flex: 0 0 auto; min-height: 36px; padding: 0 12px; font-size: 13px; }
.support-error { margin: 12px 16px; padding: 10px 12px; border-radius: 8px; color: #a53d37; background: #fff0ef; font-size: 13px; line-height: 1.5; }
.support-error .text-button { margin-left: 8px; }
.conversation-list { flex: 1; min-height: 0; max-height: 510px; overflow-y: auto; padding: 10px; }
.conversation-item { display: flex; align-items: flex-start; gap: 12px; width: 100%; padding: 14px; border: 1px solid transparent; border-radius: 10px; background: transparent; color: inherit; text-align: left; }
.conversation-item:hover { background: #f6f8fb; }
.conversation-item.selected { border-color: #cbd4e2; background: #edf1f7; }
.conversation-item:focus-visible { outline: 3px solid rgba(229, 102, 92, .24); outline-offset: 1px; }
.conversation-avatar { display: grid; width: 38px; height: 38px; flex: 0 0 38px; place-items: center; border-radius: 11px; color: #40516e; background: #e8edf5; font-size: 13px; font-weight: 800; }
.conversation-details { display: grid; min-width: 0; flex: 1; gap: 5px; }
.conversation-unread { display: inline-flex; min-width: 22px; height: 22px; flex: 0 0 auto; align-items: center; justify-content: center; padding: 0 6px; border-radius: 999px; color: #fff; background: #e5665c; font-size: 11px; font-weight: 800; }
.conversation-details strong { color: #1e2430; font-size: 14px; }
.conversation-details span, .conversation-details small { color: #788491; font-size: 12px; line-height: 1.5; }
.empty-state { padding: 32px 16px; color: #788491; text-align: center; font-size: 14px; }
.pagination { display: flex; flex-shrink: 0; align-items: center; justify-content: center; gap: 10px; padding: 12px; border-top: 1px solid #e6e9ee; color: #788491; font-size: 12px; }
.pagination button:disabled { cursor: not-allowed; opacity: .5; }
.chat-card { display: flex; flex-direction: column; min-height: 0; overflow: hidden; }
.empty-chat { display: flex; flex: 1; flex-direction: column; align-items: center; justify-content: center; padding: 30px; text-align: center; }
.empty-chat-icon { display: grid; width: 58px; height: 58px; margin-bottom: 14px; place-items: center; border-radius: 18px; color: #40516e; background: #edf1f7; font-size: 25px; }
.empty-chat h2 { margin: 0; color: #1e2430; font-size: 18px; }
.empty-chat p { margin: 9px 0 0; color: #788491; font-size: 13px; line-height: 1.6; }
.message-error { flex-shrink: 0; }
.message-list { flex: 1; min-height: 0; overflow-y: auto; padding: 20px; background: #f7f9fc; }
.message-row { display: flex; justify-content: flex-start; margin-bottom: 18px; }
.message-row-mine { justify-content: flex-end; }
.message-content { max-width: min(80%, 520px); }
.message-meta { display: flex; flex-wrap: wrap; gap: 8px; margin-bottom: 6px; color: #84909e; font-size: 12px; }
.message-row-mine .message-meta { justify-content: flex-end; }
.message-bubble { margin: 0; padding: 11px 14px; border: 1px solid #e1e6ed; border-radius: 12px; color: #273443; background: #fff; line-height: 1.6; overflow-wrap: anywhere; white-space: pre-wrap; }
.message-row-mine .message-bubble { border-color: #40516e; color: #fff; background: #40516e; }
.message-form { flex-shrink: 0; padding: 16px 20px; border-top: 1px solid #e6e9ee; background: #fff; }
.message-form label { display: block; margin-bottom: 8px; color: #394252; font-size: 13px; font-weight: 700; }
.message-form textarea { width: 100%; height: 80px; padding: 10px 12px; border: 1px solid #dce1e8; border-radius: 9px; outline: none; color: #1e2430; background: #fbfcfe; resize: none; }
.message-form textarea:focus { border-color: #e5665c; box-shadow: 0 0 0 3px rgba(229, 102, 92, .12); }
.message-form-footer { display: flex; align-items: center; justify-content: space-between; gap: 12px; margin-top: 10px; }
.message-form-footer span { color: #84909e; font-size: 12px; }
.message-form-footer .primary { min-height: 40px; }
@media (max-width: 760px) { .support-layout { grid-template-columns: 1fr; height: auto; } .conversation-card { min-height: 0; } .conversation-list { max-height: 260px; } .chat-card { height: 620px; min-height: 0; } .card-heading, .chat-heading { padding: 16px; } .message-list { padding: 16px; } .message-form { padding: 14px 16px; } }
</style>
