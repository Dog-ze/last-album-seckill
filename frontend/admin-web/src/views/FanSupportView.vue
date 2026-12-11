<script setup>
import { computed, nextTick, onBeforeUnmount, onMounted, ref } from 'vue'
import {
  appendSupportMessages,
  isAtSupportBottom,
  readLatestSupportMessages,
  startSupportPolling,
} from '../../../shared/support-live.mjs'
import '../../../shared/support-handoff.css'
import AdminLayout from '../components/AdminLayout.vue'
import { useAdminUserStore } from '../stores/admin-user'
import {
  claimFanSupportConversation,
  getFanSupportConversation,
  getFanSupportConversations,
  getFanSupportMessages,
  markFanSupportRead,
  releaseFanSupportConversation,
  sendFanSupportReply,
} from '../api/fan-support'

const store = useAdminUserStore()
const conversations = ref([])
const selectedId = ref(null)
const conversation = ref(null)
const messages = ref([])
const messageList = ref(null)
const content = ref('')
const page = ref(0)
const morePages = ref(false)
const moreMessages = ref(false)
const listBusy = ref(false)
const busy = ref(false)
const listError = ref('')
const chatError = ref('')
const readError = ref('')
let disposed = false
let retryReply = null
let chatRevision = 0
let newestFetchedId = null
let stopPolling

function isMine(item) {
  return item?.assignedAdminId != null && store.user?.id != null
    && String(item.assignedAdminId) === String(store.user.id)
}

function canMarkRead(item) {
  return item.status === 'WAITING_AGENT' || (item.status === 'IN_PROGRESS' && isMine(item))
}

const canReply = computed(() => conversation.value?.status === 'IN_PROGRESS' && isMine(conversation.value))

function statusText(status) {
  return {
    WAITING_AGENT: '待人工接入',
    IN_PROGRESS: '人工处理中',
    AI_ACTIVE: 'AI接入中',
    CLOSED: '已结束',
  }[status] || status
}

function formatTime(value) {
  return value ? value.replace('T', ' ').slice(0, 19) : ''
}

async function loadList(targetPage = page.value) {
  if (listBusy.value || disposed) return
  listBusy.value = true
  listError.value = ''
  try {
    const { data } = await getFanSupportConversations(targetPage)
    if (disposed) return
    conversations.value = data.items
    page.value = targetPage
    morePages.value = data.hasMore
  } catch (error) {
    if (!disposed) listError.value = error.message || '咨询列表加载失败'
  } finally {
    if (!disposed) listBusy.value = false
  }
}

async function runChatAction(action) {
  if (busy.value || disposed) return
  chatRevision += 1
  busy.value = true
  chatError.value = ''
  try {
    await action()
  } catch (error) {
    if (!disposed) chatError.value = error.message || '操作失败，请重试'
  } finally {
    if (!disposed) busy.value = false
  }
}

async function loadChat(id, { background = false } = {}) {
  const revision = chatRevision
  const isCurrent = () => !disposed && selectedId.value === id && chatRevision === revision
  const [detail, history] = await Promise.all([
    getFanSupportConversation(id),
    readLatestSupportMessages((beforeId) => getFanSupportMessages(id, beforeId), newestFetchedId, isCurrent),
  ])
  if (!isCurrent()) return false

  const item = detail.data
  const previous = conversation.value
  const followLatest = !background || isAtSupportBottom(messageList.value)
  conversation.value = item
  if (newestFetchedId == null && history.newestId != null) moreMessages.value = history.hasOlder
  newestFetchedId = history.newestId ?? newestFetchedId
  const merged = appendSupportMessages(messages.value, history.items)
  const changed = merged !== messages.value || item.status !== previous?.status
    || item.unreadCount !== previous?.unreadCount
  if (merged !== messages.value) messages.value = merged

  await nextTick()
  if (!isCurrent()) return false
  if (followLatest && messageList.value) messageList.value.scrollTop = messageList.value.scrollHeight
  if (!item.unreadCount || !canMarkRead(item)) readError.value = ''
  if (history.newestId == null || !canMarkRead(item) || !item.unreadCount || document.hidden || !followLatest) {
    return changed
  }
  try {
    await markFanSupportRead(id, history.newestId)
    if (isCurrent()) {
      readError.value = ''
      window.dispatchEvent(new Event('fan-support-read'))
      return true
    }
  } catch (error) {
    if (isCurrent()) readError.value = error.message || '已读状态更新失败，可刷新重试'
  }
  return changed
}

async function syncChat() {
  const id = selectedId.value
  if (id == null || busy.value || !conversation.value) return
  const changed = await loadChat(id, { background: true })
  if (changed && !busy.value) await loadList()
}

function resetChat(id) {
  selectedId.value = id
  conversation.value = null
  messages.value = []
  newestFetchedId = null
  moreMessages.value = false
  content.value = ''
  retryReply = null
  readError.value = ''
}

function selectConversation(id) {
  if (id === selectedId.value) return refreshChat()
  return runChatAction(async () => {
    resetChat(id)
    await loadChat(id)
    await loadList()
  })
}

function refreshChat() {
  if (selectedId.value == null) return
  return runChatAction(async () => {
    await loadChat(selectedId.value)
    await loadList()
  })
}

function loadOlder() {
  const oldest = messages.value[0]
  if (!oldest) return
  return runChatAction(async () => {
    const { data } = await getFanSupportMessages(selectedId.value, oldest.id)
    if (disposed) return
    const list = messageList.value
    const height = list?.scrollHeight ?? 0
    const top = list?.scrollTop ?? 0
    messages.value = [...data.items].reverse().concat(messages.value)
    moreMessages.value = data.hasMore
    await nextTick()
    if (!disposed && list && list === messageList.value) {
      list.scrollTop = top + list.scrollHeight - height
    }
  })
}

function changeAssignment(action, { leave = false } = {}) {
  return runChatAction(async () => {
    const id = selectedId.value
    try {
      await action(id)
    } catch (error) {
      if (!disposed) {
        await loadChat(id).catch(() => {})
        await loadList()
      }
      throw error
    }
    if (disposed) return
    window.dispatchEvent(new Event('fan-support-read'))
    if (leave) resetChat(null)
    else await loadChat(id)
    await loadList()
  })
}

function reply() {
  const body = content.value.trim()
  if (!canReply.value || !body) return

  return runChatAction(async () => {
    const id = selectedId.value
    if (retryReply?.body !== body) {
      const key = Array.from(crypto.getRandomValues(new Uint8Array(16)),
        (byte) => byte.toString(16).padStart(2, '0')).join('')
      retryReply = { body, key }
    }
    await sendFanSupportReply(id, body, retryReply.key)
    if (disposed) return
    retryReply = null
    content.value = ''
    await loadChat(id)
    await loadList()
  })
}

onMounted(() => {
  loadList(0)
  stopPolling = startSupportPolling(syncChat)
})
onBeforeUnmount(() => {
  disposed = true
  stopPolling?.()
})
</script>

<template>
  <AdminLayout>
    <main class="user-support">
      <h1>用户咨询</h1>

      <div class="support-columns">
        <section class="support-panel" aria-labelledby="conversation-list-title">
          <header class="panel-header">
            <h2 id="conversation-list-title">会话列表</h2>
            <button type="button" :disabled="listBusy" @click="loadList()">刷新</button>
          </header>

          <p v-if="listError" class="error" role="alert">{{ listError }}</p>
          <p v-if="listBusy && !conversations.length" class="empty" role="status">正在加载…</p>
          <p v-else-if="!conversations.length && !listError" class="empty">暂无咨询</p>
          <ul v-if="conversations.length" class="conversation-list">
            <li v-for="item in conversations" :key="item.id">
              <button type="button" class="conversation"
                      :aria-current="item.id === selectedId ? 'true' : undefined"
                      :disabled="busy" @click="selectConversation(item.id)">
                <span class="conversation-top">
                  <strong>用户 #{{ item.fanId }}</strong>
                  <span>{{ statusText(item.status) }}</span>
                </span>
                <span>{{ item.orderId ? `订单 #${item.orderId}` : '普通咨询' }}</span>
                <span v-if="item.latestMessage" class="preview">{{ item.latestMessage }}</span>
                <span class="conversation-top">
                  <time>{{ formatTime(item.updatedAt) }}</time>
                  <span v-if="item.unreadCount && canMarkRead(item)" class="unread">{{ item.unreadCount }} 条未读</span>
                </span>
              </button>
            </li>
          </ul>

          <nav v-if="page > 0 || morePages" class="pagination" aria-label="会话分页">
            <button type="button" :disabled="page === 0 || listBusy" @click="loadList(page - 1)">上一页</button>
            <span>第 {{ page + 1 }} 页</span>
            <button type="button" :disabled="!morePages || listBusy" @click="loadList(page + 1)">下一页</button>
          </nav>
        </section>

        <section class="support-panel" aria-labelledby="conversation-detail-title">
          <header class="panel-header">
            <div>
              <h2 id="conversation-detail-title">{{ conversation ? `用户 #${conversation.fanId}` : '会话详情' }}</h2>
              <p v-if="conversation" class="subtle">
                {{ conversation.orderId ? `订单 #${conversation.orderId}` : '普通咨询' }}
                · {{ statusText(conversation.status) }}
                <template v-if="conversation.status === 'IN_PROGRESS'">
                  · {{ canReply ? '由我接手' : `管理员 #${conversation.assignedAdminId} 已接手` }}
                </template>
              </p>
            </div>
            <div v-if="selectedId != null" class="actions">
              <button type="button" :disabled="busy" @click="refreshChat">刷新消息</button>
              <button v-if="['WAITING_AGENT', 'AI_ACTIVE'].includes(conversation?.status)" type="button"
                      class="primary" :disabled="busy"
                      @click="changeAssignment(claimFanSupportConversation)">接手</button>
              <button v-if="canReply" type="button" :disabled="busy"
                      @click="changeAssignment(releaseFanSupportConversation, { leave: true })">退出人工</button>
            </div>
          </header>

          <p v-if="chatError" class="error" role="alert">{{ chatError }}</p>
          <p v-if="readError" class="error" role="status">{{ readError }}</p>
          <p v-if="selectedId == null" class="empty">选择一条咨询查看详情。</p>
          <p v-else-if="busy && !conversation" class="empty" role="status">正在打开会话…</p>

          <template v-if="conversation">
            <div v-if="moreMessages" class="pagination">
              <button type="button" :disabled="busy" @click="loadOlder">查看更早的消息</button>
            </div>
            <div ref="messageList" class="messages" aria-live="polite">
              <p v-if="!messages.length" class="empty">暂无消息</p>
              <template v-for="message in messages" :key="message.id">
                <div v-if="message.senderType === 'HANDOFF'" class="support-handoff-divider">
                  {{ message.body }}
                </div>
                <article v-else class="message" :class="{ 'from-platform': message.senderType !== 'FAN' }">
                  <div class="message-meta">
                    {{ ({ FAN: '用户', ADMIN: '平台客服', AI: 'AI 客服', SYSTEM: '系统' })[message.senderType] || '平台' }}
                    <time>{{ formatTime(message.createdAt) }}</time>
                  </div>
                  <p>{{ message.body }}</p>
                </article>
              </template>
            </div>
            <form v-if="canReply" class="reply-form" @submit.prevent="reply">
              <label for="fan-support-reply">回复内容</label>
              <textarea id="fan-support-reply" v-model="content" :disabled="busy"
                        rows="3" maxlength="2000" placeholder="请输入给用户的回复" required />
              <div class="reply-footer">
                <span>{{ content.length }} / 2000</span>
                <button type="submit" class="primary" :disabled="busy || !content.trim()">发送回复</button>
              </div>
            </form>
          </template>
        </section>
      </div>
    </main>
  </AdminLayout>
</template>

<style scoped>
.user-support { padding: 24px; }
.user-support h1 { margin: 0 0 18px; font-size: 24px; }
.support-columns { display: grid; grid-template-columns: minmax(0, 310px) minmax(0, 1fr); gap: 16px; align-items: start; }
.support-panel { min-width: 0; border: 1px solid #dce2eb; border-radius: 12px; background: #fff; }
.panel-header { display: flex; flex-wrap: wrap; justify-content: space-between; align-items: center; gap: 10px; padding: 14px; border-bottom: 1px solid #e8ecf1; }
.panel-header h2 { margin: 0; font-size: 16px; }
.subtle { margin: 5px 0 0; color: #5b6779; font-size: 13px; }
.actions, .pagination, .reply-footer { display: flex; flex-wrap: wrap; align-items: center; gap: 8px; }
.pagination { justify-content: center; padding: 10px; }
.user-support button { padding: 7px 11px; border: 1px solid #dce2eb; border-radius: 8px; color: #2c3b55; background: #fff; font: inherit; cursor: pointer; }
.user-support button:disabled { opacity: .58; cursor: not-allowed; }
.user-support button.primary { border-color: #40516e; background: #40516e; color: #fff; }
.conversation-list { display: grid; gap: 8px; margin: 0; padding: 10px; list-style: none; }
.user-support .conversation { display: grid; grid-template-columns: minmax(0, 1fr); gap: 6px; width: 100%; text-align: left; font-size: 13px; }
.conversation[aria-current="true"] { border-color: #8498b5; background: #f0f4fa; }
.conversation-top { display: flex; flex-wrap: wrap; justify-content: space-between; gap: 6px; }
.preview { overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.unread { color: #9b2e2c; background: #fdebe9; border-radius: 999px; padding: 2px 7px; }
.messages { display: flex; flex-direction: column; gap: 12px; height: min(48vh, 460px); min-height: 220px; overflow: auto; padding: 14px; background: #f6f8fb; }
.message { max-width: 85%; align-self: flex-start; }
.message.from-platform { align-self: flex-end; }
.message-meta { margin-bottom: 5px; color: #5b6779; font-size: 12px; }
.message.from-platform .message-meta { text-align: right; }
.message p { margin: 0; padding: 9px 12px; border: 1px solid #dce2eb; border-radius: 10px; background: #fff; overflow-wrap: anywhere; white-space: pre-wrap; }
.message.from-platform p { border-color: #40516e; background: #40516e; color: #fff; }
.empty { padding: 12px 14px; color: #5b6779; }
.error { margin: 10px 14px; color: #a13631; overflow-wrap: anywhere; }
.reply-form { display: grid; gap: 8px; padding: 14px; border-top: 1px solid #e8ecf1; }
.reply-form textarea { width: 100%; padding: 9px; border: 1px solid #dce2eb; border-radius: 8px; font: inherit; resize: vertical; }
.reply-footer { justify-content: space-between; color: #5b6779; font-size: 13px; }

@media (max-width: 850px) {
  .support-columns { grid-template-columns: minmax(0, 1fr); }
}
</style>

