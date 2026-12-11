<script setup>
import { computed, nextTick, onBeforeUnmount, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import './support-chat.css'
import { getConversationMessages, getOrCreateConversation, markSupportMessagesRead, sendConversationMessage } from '../../api/support'

const route = useRoute()
const conversationId = ref(null)
const messages = ref([])
const messageList = ref(null)
const content = ref('')
const page = ref(0)
const totalPages = ref(0)
const totalMessages = ref(0)
const loading = ref(true)
const refreshing = ref(false)
const sending = ref(false)
const errorMessage = ref('')
const readError = ref('')
const pageLabel = computed(() => totalPages.value ? `${page.value + 1} / ${totalPages.value}` : '0 / 0')
const pageSize = 20
let generation = 0
let timer = null
let refreshPromise = null
let lastReadMessageId = 0
let readPromise = null

async function markDisplayedMessagesRead(currentGeneration) {
  if (currentGeneration !== generation || document.hidden || loading.value || !conversationId.value || !messages.value.length || readPromise) return
  if (totalPages.value > 0 && page.value < totalPages.value - 1) return
  const id = conversationId.value
  const lastId = messages.value[messages.value.length - 1].id
  if (!lastId || lastId <= lastReadMessageId) return
  const task = (async () => {
    try {
      await markSupportMessagesRead(id, lastId)
      if (currentGeneration === generation) { lastReadMessageId = lastId; readError.value = '' }
    } catch (error) {
      if (currentGeneration === generation) readError.value = error.message || '更新已读状态失败'
    }
  })()
  readPromise = task
  try { await task } finally { if (readPromise === task) readPromise = null }
}

async function loadMessages(targetPage, { latest = false, silent = false } = {}) {
  if (!conversationId.value || refreshPromise) return
  const currentGeneration = generation
  const id = conversationId.value
  if (!silent) refreshing.value = true

  const task = (async () => {
    let loaded = false
    try {
      let response = await getConversationMessages(id, targetPage, pageSize)
      if (currentGeneration !== generation) return
      const hasNewMessages = silent && response.data.totalElements > totalMessages.value
      const lastPage = Math.max(response.data.totalPages - 1, 0)
      if ((latest || hasNewMessages) && lastPage !== targetPage) {
        response = await getConversationMessages(id, lastPage, pageSize)
        if (currentGeneration !== generation) return
      }
      messages.value = response.data.items
      page.value = response.data.page
      totalPages.value = response.data.totalPages
      totalMessages.value = response.data.totalElements
      errorMessage.value = ''
      loaded = true
      if (hasNewMessages && currentGeneration === generation) {
        await nextTick()
        if (currentGeneration === generation && messageList.value) messageList.value.scrollTop = messageList.value.scrollHeight
      }
    } catch (error) {
      if (currentGeneration === generation) errorMessage.value = error.message || '加载消息失败'
    } finally {
      if (currentGeneration === generation) refreshing.value = false
    }
    if (latest && currentGeneration === generation) {
      await nextTick()
      if (currentGeneration === generation && messageList.value) {
        messageList.value.scrollTop = messageList.value.scrollHeight
      }
    }
    if (loaded && currentGeneration === generation && !loading.value) {
      await nextTick()
      await markDisplayedMessagesRead(currentGeneration)
    }
  })()
  refreshPromise = task
  try { await task } finally { if (refreshPromise === task) refreshPromise = null }
}

async function openConversation(orderId) {
  const currentGeneration = ++generation
  conversationId.value = null
  messages.value = []
  content.value = ''
  page.value = 0
  totalPages.value = 0
  totalMessages.value = 0
  errorMessage.value = ''
  readError.value = ''
  lastReadMessageId = 0
  refreshing.value = false
  sending.value = false
  loading.value = true
  try {
    const response = await getOrCreateConversation(orderId)
    if (currentGeneration !== generation) return
    if (refreshPromise) await refreshPromise
    if (currentGeneration !== generation) return
    conversationId.value = response.data.id
    await loadMessages(0, { latest: true })
  } catch (error) {
    if (currentGeneration === generation) errorMessage.value = error.message || '打开客服会话失败'
  } finally {
    if (currentGeneration === generation) loading.value = false
  }
  // 初次加载时聊天区域直到 loading 结束才渲染，需在渲染后再定位。
  if (currentGeneration === generation && conversationId.value) {
    await nextTick()
    if (currentGeneration === generation && messageList.value) {
      messageList.value.scrollTop = messageList.value.scrollHeight
    }
    await markDisplayedMessagesRead(currentGeneration)
  }
}

async function submitMessage() {
  const text = content.value.trim()
  if (!conversationId.value || sending.value || refreshing.value) return
  if (!text) { errorMessage.value = '请输入消息内容'; return }
  if (text.length > 1000) { errorMessage.value = '消息内容不能超过 1000 个字符'; return }
  const currentGeneration = generation
  const id = conversationId.value
  sending.value = true
  errorMessage.value = ''
  try {
    await sendConversationMessage(id, text)
    if (currentGeneration !== generation) return
    if (content.value.trim() === text) content.value = ''
    // 等待正在进行的自动刷新，确保发送后总能更新到最新消息。
    if (refreshPromise) await refreshPromise
    if (currentGeneration === generation) await loadMessages(page.value, { latest: true })
  } catch (error) {
    if (currentGeneration === generation) errorMessage.value = error.message || '发送消息失败'
  } finally {
    if (currentGeneration === generation) sending.value = false
  }
}

function changePage(target) {
  if (target < 0 || target >= totalPages.value || refreshing.value || sending.value || refreshPromise) return
  loadMessages(target)
}

watch(() => route.params.orderId, (orderId) => {
  if (orderId) openConversation(orderId)
}, { immediate: true })

timer = window.setInterval(() => {
  if (!document.hidden && conversationId.value && !loading.value && !sending.value && !refreshPromise) {
    loadMessages(page.value, { silent: true })
  }
}, 500)

onBeforeUnmount(() => { generation += 1; window.clearInterval(timer) })
</script>

<template>
  <main class="fan-page support-chat-page">
    <div class="shell">
      <header class="fan-nav">
        <RouterLink class="brand" to="/activity"><i class="record-mark" /> LAST</RouterLink>
        <RouterLink class="profile-link" to="/profile">返回我的</RouterLink>
      </header>

      <section class="chat-heading">
        <RouterLink class="back-link" to="/orders">← 返回订单</RouterLink>
        <h1>联系商家</h1>
        <p>订单问题可以在这里与商家沟通。</p>
      </section>

      <section v-if="loading" class="chat-state">正在打开客服会话…</section>
      <template v-else>
        <div v-if="readError" class="chat-error" role="status">消息已显示，未读状态暂时无法更新，稍后会重试。</div>
        <div v-if="errorMessage" class="chat-error" role="alert">
          <span>{{ errorMessage }}</span>
          <button v-if="!conversationId" type="button" @click="openConversation(route.params.orderId)">重试</button>
        </div>

        <section v-if="conversationId" class="chat-panel" aria-label="客服聊天记录">
          <div class="chat-panel-header">
            <div><h2>订单咨询</h2><p>有新消息时将自动显示。</p></div>
            <button class="refresh-button" type="button" :disabled="refreshing || sending" @click="loadMessages(page, { latest: true })">刷新</button>
          </div>

          <div ref="messageList" class="message-list" aria-live="polite">
            <p v-if="refreshing" class="empty-messages">正在加载消息…</p>
            <p v-else-if="!messages.length" class="empty-messages">暂无消息，可以先向商家说明你的问题。</p>
            <template v-else>
              <article v-for="message in messages" :key="message.id" class="message-row" :class="{ 'message-row-mine': message.senderRole === 'FAN' }">
                <div class="message-content">
                  <div class="message-meta">
                    <span>{{ message.senderRole === 'FAN' ? '我' : message.senderRole === 'MERCHANT' ? '商家' : '其他' }}</span>
                    <time>{{ message.createdAt ? message.createdAt.replace('T', ' ').slice(0, 19) : '' }}</time>
                  </div>
                  <p class="message-bubble">{{ message.content }}</p>
                </div>
              </article>
            </template>
          </div>

          <nav v-if="totalPages > 1" class="message-pagination" aria-label="消息分页">
            <button type="button" :disabled="page <= 0 || refreshing || sending" @click="changePage(page - 1)">上一页</button>
            <span>{{ pageLabel }}</span>
            <button type="button" :disabled="page >= totalPages - 1 || refreshing || sending" @click="changePage(page + 1)">下一页</button>
          </nav>

          <form class="message-form" @submit.prevent="submitMessage">
            <label for="support-message">消息内容</label>
            <textarea id="support-message" v-model="content" maxlength="1000" placeholder="请输入想咨询的问题" :disabled="sending" />
            <div class="message-form-footer">
              <span>{{ content.length }} / 1000</span>
              <button type="submit" :disabled="sending || refreshing || !content.trim()">{{ sending ? '发送中…' : '发送消息' }}</button>
            </div>
          </form>
        </section>
      </template>
    </div>
  </main>
</template>
