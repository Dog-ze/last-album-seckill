<script setup>
import { computed, nextTick, onBeforeUnmount, onMounted, ref } from 'vue'
import AdminLayout from '../components/AdminLayout.vue'
import request from '../api/request'
import { createSupportSender } from '../../../shared/support-send.mjs'

const supportSender = createSupportSender()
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
    const attempt = supportSender.prepare(conversation.id, text)
    await request.post(`/platform-support/conversations/${conversation.id}/messages`, {
      content: attempt.content,
      clientMessageId: attempt.clientMessageId,
    })
    supportSender.confirm(attempt)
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
  <AdminLayout>
    <main class="content support-page">
      <div class="page-title"><h1>商家咨询</h1></div>

      <div class="support-layout">
        <section class="support-card conversation-card" aria-labelledby="merchant-conversations-title">
          <header class="card-heading">
            <div class="conversation-heading">
              <h2 id="merchant-conversations-title">商家会话</h2>
              <span class="conversation-count">{{ conversationTotal }} 个</span>
            </div>
            <button class="support-button" type="button" :disabled="loadingConversations" @click="loadConversations()">
              <span class="refresh-icon" aria-hidden="true">↻</span>
              刷新
            </button>
          </header>

          <p v-if="conversationError" class="support-error" role="alert">{{ conversationError }}</p>
          <div class="conversation-list">
            <p v-if="loadingConversations && !conversations.length" class="empty-state" role="status">正在加载会话…</p>
            <p v-else-if="!conversations.length && !conversationError" class="empty-state">暂无商家会话。</p>
            <button
              v-for="conversation in conversations" :key="conversation.id" type="button"
              class="conversation-item"
              :class="{ selected: selectedConversation?.id === conversation.id }"
              :aria-pressed="selectedConversation?.id === conversation.id"
              @click="selectConversation(conversation)"
            >
              <span class="conversation-details">
                <strong :title="conversation.merchantName || '未知商家'">{{ conversation.merchantName || '未知商家' }}</strong>
                <small>商家 #{{ conversation.merchantId }}</small>
                <small>创建于 {{ formatTime(conversation.createdAt) }}</small>
              </span>
              <span v-if="conversation.unreadCount > 0" class="unread-badge"
                    :aria-label="`${conversation.unreadCount} 条未读消息`">
                {{ conversation.unreadCount > 99 ? '99+' : conversation.unreadCount }}
              </span>
            </button>
          </div>

          <nav v-if="conversationTotalPages > 1" class="pagination" aria-label="商家会话分页">
            <button class="support-button" type="button" :disabled="conversationPage === 0 || loadingConversations"
                    @click="changeConversationPage(conversationPage - 1)">上一页</button>
            <span>{{ conversationPage + 1 }} / {{ conversationTotalPages }}</span>
            <button class="support-button" type="button"
                    :disabled="conversationPage >= conversationTotalPages - 1 || loadingConversations"
                    @click="changeConversationPage(conversationPage + 1)">下一页</button>
          </nav>
        </section>

        <section class="support-card chat-card" aria-label="商家对话">
          <div v-if="!selectedConversation" class="empty-chat">
            <span class="empty-chat-icon" aria-hidden="true"><span></span></span>
            <h2>选择一个商家会话</h2>
            <p>点击左侧会话，查看消息并回复。</p>
          </div>

          <template v-else>
            <header class="card-heading chat-heading">
              <div class="chat-identity">
                <h2>{{ selectedConversation.merchantName || '未知商家' }}</h2>
                <p>商家 #{{ selectedConversation.merchantId }} · {{ messagePage === 0 ? '自动更新' : '历史消息' }}</p>
              </div>
              <button class="support-button" type="button" :disabled="loadingMessages || sending" @click="refreshMessages">
                <span class="refresh-icon" aria-hidden="true">↻</span>
                刷新消息
              </button>
            </header>

            <p v-if="messageError" class="support-error" role="alert">{{ messageError }}</p>
            <p v-if="readError" class="support-error" role="status">消息已显示，但未读状态暂时无法更新，稍后会重试。</p>

            <div ref="messageList" class="message-list" aria-live="polite">
              <p v-if="loadingMessages && !messages.length" class="empty-state">正在加载消息…</p>
              <p v-else-if="!messages.length && !messageError" class="empty-state">暂无聊天消息。</p>
              <article v-for="message in messages" :key="message.id" class="message-row"
                       :class="{ 'message-row-mine': message.senderRole === 'ADMIN' }">
                <div class="message-content">
                  <div class="message-meta">
                    <span>{{ message.senderRole === 'ADMIN' ? '我' : '商家' }}</span>
                    <time>{{ formatTime(message.createdAt) }}</time>
                  </div>
                  <p class="message-bubble">{{ message.content }}</p>
                </div>
              </article>
            </div>

            <nav v-if="messageTotalPages > 1" class="pagination" aria-label="消息分页">
              <button class="support-button" type="button"
                      :disabled="messagePage >= messageTotalPages - 1 || loadingMessages || sending"
                      @click="changeMessagePage(messagePage + 1)">更早消息</button>
              <span>{{ messagePage + 1 }} / {{ messageTotalPages }}</span>
              <button class="support-button" type="button" :disabled="messagePage === 0 || loadingMessages || sending"
                      @click="changeMessagePage(messagePage - 1)">较新消息</button>
            </nav>

            <form class="message-form" @submit.prevent="sendMessage">
              <label for="platform-support-message">回复商家</label>
              <textarea id="platform-support-message" v-model="content" maxlength="1000"
                        placeholder="请输入回复内容" :disabled="sending" />
              <div class="message-form-footer">
                <span>{{ content.length }} / 1000</span>
                <button class="primary send-button" type="submit" :disabled="sending || loadingMessages || !content.trim()">
                  {{ sending ? '发送中…' : '发送消息' }}
                </button>
              </div>
            </form>
          </template>
        </section>
      </div>
    </main>
  </AdminLayout>
</template>

<style scoped>
.support-page .page-title h1 { margin: 0; }
.support-layout {
  display: grid;
  grid-template-columns: clamp(248px, 29%, 326px) minmax(0, 1fr);
  height: clamp(490px, calc(100dvh - 196px), 740px);
  gap: 16px;
}
.support-card {
  display: flex;
  min-width: 0;
  min-height: 0;
  flex-direction: column;
  overflow: hidden;
  border: 1px solid #dce2ec;
  border-radius: 14px;
  background: #fff;
  box-shadow: 0 6px 20px rgb(30 42 62 / 5%);
}
.card-heading {
  display: flex;
  min-height: 68px;
  flex-shrink: 0;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  padding: 14px 16px;
  border-bottom: 1px solid #e6ebf2;
}
.card-heading h2 { margin: 0; color: #26374d; font-size: 16px; }
.conversation-heading { display: flex; flex-wrap: wrap; align-items: center; gap: 8px; }
.conversation-count {
  padding: 3px 8px;
  border-radius: 999px;
  background: #edf1f7;
  color: #40516e;
  font-size: 12px;
  font-weight: 700;
  white-space: nowrap;
}
.support-button {
  display: inline-flex;
  min-height: 36px;
  flex-shrink: 0;
  align-items: center;
  gap: 5px;
  padding: 0 11px;
  border: 1px solid #d5deea;
  border-radius: 8px;
  background: #f8fafc;
  color: #40516e;
  font-size: 13px;
  font-weight: 700;
  white-space: nowrap;
}
.support-button:hover:not(:disabled) { border-color: #b8c7da; background: #edf2f8; }
.support-button:disabled { cursor: default; opacity: .55; }
.support-button:focus-visible,
.conversation-item:focus-visible,
.send-button:focus-visible { outline: 2px solid #40516e; outline-offset: -2px; }
.refresh-icon { font-size: 17px; line-height: 1; }

.conversation-list,
.message-list {
  flex: 1;
  min-height: 0;
  overflow-y: auto;
  scrollbar-width: thin;
  scrollbar-color: #c6cfdd transparent;
}
.conversation-list { padding: 10px; }
.conversation-item {
  display: flex;
  width: 100%;
  align-items: flex-start;
  justify-content: space-between;
  gap: 10px;
  padding: 12px;
  border: 1px solid #e6ebf2;
  border-radius: 9px;
  background: #fff;
  color: inherit;
  text-align: left;
}
.conversation-item + .conversation-item { margin-top: 7px; }
.conversation-item:hover { border-color: #cbd7e7; background: #f7f9fc; }
.conversation-item.selected {
  border-color: #bac9df;
  background: #edf2f9;
  box-shadow: inset 3px 0 #40516e;
}
.conversation-details { display: grid; min-width: 0; gap: 4px; }
.conversation-details strong {
  overflow: hidden;
  color: #26374d;
  font-size: 14px;
  line-height: 1.45;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.conversation-details small,
.message-meta,
.message-form-footer span { color: #5f6d82; font-size: 12px; }
.unread-badge {
  display: inline-flex;
  min-width: 22px;
  height: 22px;
  flex-shrink: 0;
  align-items: center;
  justify-content: center;
  padding: 0 6px;
  border-radius: 999px;
  background: #b74740;
  color: #fff;
  font-size: 11px;
  font-weight: 700;
}

.empty-chat {
  display: flex;
  flex: 1;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  margin: 12px;
  padding: 24px;
  border: 1px solid #e6ebf2;
  border-radius: 10px;
  background: #f8fafd;
  text-align: center;
}
.empty-chat h2 { margin: 16px 0 6px; color: #26374d; font-size: 18px; }
.empty-chat p,
.empty-state { color: #56667d; font-size: 14px; }
.empty-chat p { margin: 0; }
.empty-state { margin: 0; padding: 28px 12px; text-align: center; }
.empty-chat-icon {
  display: grid;
  width: 52px;
  height: 52px;
  place-items: center;
  border-radius: 13px;
  background: #eaf0f8;
  color: #40516e;
}
.empty-chat-icon > span { position: relative; width: 22px; height: 17px; border: 2px solid; border-radius: 5px; }
.empty-chat-icon > span::after {
  position: absolute;
  bottom: -4px;
  left: 3px;
  width: 5px;
  height: 5px;
  border-width: 0 0 2px 2px;
  border-style: solid;
  background: #eaf0f8;
  content: '';
  transform: skewY(-32deg);
}

.chat-heading { padding-inline: 20px; }
.chat-identity { min-width: 0; }
.chat-identity h2 { overflow-wrap: anywhere; }
.chat-identity p { margin: 5px 0 0; color: #5f6d82; font-size: 12px; }
.message-list { padding: 18px 20px; background: #f7f9fc; }
.message-row { display: flex; margin-bottom: 16px; }
.message-row:last-child { margin-bottom: 0; }
.message-row-mine { justify-content: flex-end; }
.message-content { max-width: min(86%, 540px); }
.message-meta { display: flex; flex-wrap: wrap; gap: 6px 9px; margin-bottom: 5px; }
.message-row-mine .message-meta { justify-content: flex-end; }
.message-bubble {
  margin: 0;
  padding: 10px 13px;
  border: 1px solid #e0e6ef;
  border-radius: 4px 12px 12px;
  background: #fff;
  color: #273443;
  font-size: 14px;
  line-height: 1.65;
  overflow-wrap: anywhere;
  white-space: pre-wrap;
}
.message-row-mine .message-bubble {
  border-color: #40516e;
  border-radius: 12px 4px 12px 12px;
  background: #40516e;
  color: #fff;
}
.support-error {
  flex-shrink: 0;
  margin: 8px 12px;
  padding: 9px 12px;
  border-radius: 8px;
  background: #fff0ef;
  color: #a33a35;
  font-size: 13px;
}
.pagination,
.message-form-footer { display: flex; align-items: center; gap: 10px; }
.pagination {
  flex-shrink: 0;
  justify-content: center;
  padding: 9px 10px;
  border-top: 1px solid #e6ebf2;
  color: #5f6d82;
  font-size: 12px;
  font-variant-numeric: tabular-nums;
}
.pagination .support-button { min-height: 32px; }
.message-form {
  flex-shrink: 0;
  padding: 12px 20px 14px;
  border-top: 1px solid #e6ebf2;
  background: #fff;
}
.message-form label { display: block; margin-bottom: 7px; color: #36465c; font-size: 13px; font-weight: 700; }
.message-form textarea {
  display: block;
  width: 100%;
  height: 72px;
  padding: 10px 12px;
  border: 1px solid #d7dfec;
  border-radius: 8px;
  background: #f9fbfd;
  color: inherit;
  font-size: 14px;
  resize: none;
}
.message-form textarea:focus {
  outline: 2px solid #40516e;
  outline-offset: -2px;
  background: #fff;
}
.message-form-footer { justify-content: space-between; margin-top: 9px; }
.send-button { min-height: 38px; border-radius: 8px; font-size: 13px; }

@media (max-width: 760px) {
  .support-layout { grid-template-columns: 1fr; height: auto; }
  .conversation-card { height: 290px; }
  .chat-card { height: 560px; }
}
</style>
