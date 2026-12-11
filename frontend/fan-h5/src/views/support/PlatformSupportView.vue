<script setup>
import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import {
  appendSupportMessages,
  isAtSupportBottom,
  readLatestSupportMessages,
  startSupportPolling,
} from '../../../../shared/support-live.mjs'
import '../../../../shared/support-handoff.css'
import './support-chat.css'
import {
  applyForRefundIntervention,
  getPlatformConversation,
  getPlatformConversations,
  getPlatformMessages,
  handoffPlatformConversation,
  markPlatformMessagesRead,
  openPlatformConversation,
  sendPlatformMessage,
} from '../../api/platform-support'

const route = useRoute()
const router = useRouter()
const id = computed(() => route.params.conversationId)
const orderId = computed(() => typeof route.query.orderId === 'string' ? route.query.orderId : null)
const conversations = ref([])
const conversation = ref(null)
const messages = ref([])
const messageList = ref(null)
const draft = ref('')
const messageLimit = 2000
const page = ref(0)
const moreConversations = ref(false)
const moreMessages = ref(false)
const loading = ref(false)
const loadingOlder = ref(false)
const opening = ref(false)
const sending = ref(false)
const requestingHuman = ref(false)
const errorMessage = ref('')
const readError = ref('')
let viewVersion = 0
let interactionVersion = 0
let retryMessage = null
let newestFetchedId = null
let lastReadId = null
let readingVersion = null
let stopPolling
let refreshingList = false

function statusText(status) {
  return {
    WAITING_AGENT: '待人工接入',
    IN_PROGRESS: '人工处理中',
    AI_ACTIVE: 'AI接入中',
    CLOSED: '已结束',
  }[status] || status
}

function formatTime(value) {
  return value ? value.replace('T', ' ').replace(/\.\d+$/, '') : ''
}

async function scrollToLatest(version) {
  await nextTick()
  if (version === viewVersion && messageList.value) {
    messageList.value.scrollTop = messageList.value.scrollHeight
  }
}

async function loadList(targetPage = 0, { background = false } = {}) {
  if (background && (id.value || loading.value || opening.value || refreshingList)) return
  const version = background ? viewVersion : ++viewVersion
  if (background) {
    refreshingList = true
  } else {
    loading.value = true
    errorMessage.value = ''
  }
  try {
    const { data } = await getPlatformConversations(targetPage)
    if (version !== viewVersion) return
    conversations.value = data.items
    page.value = targetPage
    moreConversations.value = data.hasMore
    errorMessage.value = ''
  } catch (error) {
    if (!background && version === viewVersion) errorMessage.value = error.message || '咨询记录加载失败'
  } finally {
    if (background) refreshingList = false
    else if (version === viewVersion) loading.value = false
  }
}

async function markLatestRead(conversationId, messageId, version) {
  if (document.hidden || readingVersion === version || (lastReadId != null && messageId <= lastReadId)) return
  readingVersion = version
  try {
    await markPlatformMessagesRead(conversationId, messageId)
    if (version === viewVersion) {
      lastReadId = messageId
      readError.value = ''
      window.dispatchEvent(new Event('fan-platform-unread-changed'))
    }
  } catch {
    if (version === viewVersion) readError.value = '未能更新已读状态，可刷新会话重试。'
  } finally {
    if (readingVersion === version) readingVersion = null
  }
}

async function syncChat() {
  const conversationId = id.value
  if (!conversationId || !conversation.value || loading.value || loadingOlder.value || sending.value) return
  const version = viewVersion
  const interaction = interactionVersion
  const isCurrent = () => version === viewVersion && interaction === interactionVersion
  const [detail, history] = await Promise.all([
    getPlatformConversation(conversationId),
    readLatestSupportMessages((beforeId) => getPlatformMessages(conversationId, beforeId), newestFetchedId, isCurrent),
  ])
  if (!isCurrent()) return
  const followLatest = isAtSupportBottom(messageList.value)
  conversation.value = detail.data
  if (newestFetchedId == null && history.newestId != null) moreMessages.value = history.hasOlder
  newestFetchedId = history.newestId ?? newestFetchedId
  const merged = appendSupportMessages(messages.value, history.items)
  if (merged !== messages.value) messages.value = merged
  if (!followLatest || document.hidden) return
  await scrollToLatest(version)
  if (isCurrent() && history.newestId != null) {
    await markLatestRead(conversationId, history.newestId, version)
  }
}

async function loadChat() {
  const conversationId = id.value
  const version = ++viewVersion
  loading.value = true
  loadingOlder.value = false
  errorMessage.value = ''
  readError.value = ''
  conversation.value = null
  messages.value = []
  moreMessages.value = false
  newestFetchedId = null
  try {
    const [detail, history] = await Promise.all([
      getPlatformConversation(conversationId),
      getPlatformMessages(conversationId),
    ])
    if (version !== viewVersion) return
    conversation.value = detail.data
    messages.value = [...history.data.items].reverse()
    moreMessages.value = history.data.hasMore
    const latest = messages.value.at(-1)
    newestFetchedId = latest?.id ?? null
    if (latest) markLatestRead(conversationId, latest.id, version)
  } catch (error) {
    if (version === viewVersion) errorMessage.value = error.message || '会话加载失败'
  } finally {
    if (version === viewVersion) loading.value = false
  }
  if (version === viewVersion && conversation.value) await scrollToLatest(version)
}

async function openConversation() {
  if (opening.value || loading.value) return
  const version = viewVersion
  opening.value = true
  errorMessage.value = ''
  try {
    const { data } = await openPlatformConversation(orderId.value)
    if (version === viewVersion) await router.push(`/platform-support/${data.id}`)
  } catch (error) {
    if (version === viewVersion) errorMessage.value = error.message || '打开咨询失败'
  } finally {
    if (version === viewVersion) opening.value = false
  }
}

async function loadOlder() {
  const first = messages.value[0]
  if (!conversation.value || !first || loadingOlder.value) return
  interactionVersion += 1
  const version = viewVersion
  loadingOlder.value = true
  errorMessage.value = ''
  try {
    const { data } = await getPlatformMessages(conversation.value.id, first.id)
    if (version !== viewVersion) return
    const list = messageList.value
    const previousHeight = list?.scrollHeight
    const previousTop = list?.scrollTop
    messages.value = [...data.items].reverse().concat(messages.value)
    moreMessages.value = data.hasMore
    await nextTick()
    if (version === viewVersion && list && list === messageList.value) {
      list.scrollTop = previousTop + list.scrollHeight - previousHeight
    }
  } catch (error) {
    if (version === viewVersion) errorMessage.value = error.message || '历史消息加载失败'
  } finally {
    if (version === viewVersion) loadingOlder.value = false
  }
}

const applying = ref(false)
const interventionMessage = ref('')
const showInterventionRules = ref(false)
const canRequestHuman = computed(() => conversation.value?.status === 'AI_ACTIVE')
const refundAction = computed(() => conversation.value?.refundAction)
const refundEligibility = computed(() => refundAction.value?.eligibility)
const canRequestIntervention = computed(() =>
  ['CAN_INTERVENE', 'CAN_APPEAL'].includes(refundEligibility.value))
const refundActionLabel = computed(() =>
  refundEligibility.value === 'CAN_APPEAL' ? '申请平台复核' : '申请平台介入')
const refundActionNote = computed(() => {
  switch (refundEligibility.value) {
    case 'WAITING_MERCHANT':
      return `${formatTime(refundAction.value.eligibleAt)} 后，若商家仍未审核，可申请平台介入。`
    case 'CAN_INTERVENE':
      return '退款申请已满 72 小时，商家仍未审核，可申请平台介入。'
    case 'CAN_APPEAL':
      return `请在 ${formatTime(refundAction.value.appealDeadline)} 前申请平台复核。`
    case 'APPEAL_EXPIRED':
      return '退款申诉期已结束。'
    case 'PLATFORM_REVIEW':
      return '平台审核中'
    default:
      return ''
  }
})
watch(id, () => {
  interventionMessage.value = ''
  showInterventionRules.value = false
})

async function requestIntervention() {
  const currentId = id.value
  const requestId = refundAction.value?.requestId
  if (applying.value || !canRequestIntervention.value || !requestId) return
  const version = viewVersion
  interactionVersion += 1
  applying.value = true
  interventionMessage.value = ''
  try {
    const { data } = await applyForRefundIntervention(currentId, requestId)
    if (version === viewVersion && currentId === id.value && conversation.value) {
      interactionVersion += 1
      conversation.value = { ...conversation.value, refundAction: data }
    }
  } catch (error) {
    if (version === viewVersion && currentId === id.value) {
      interventionMessage.value = error.message || '申请失败，请重试'
    }
  } finally {
    applying.value = false
  }
}

async function requestHuman() {
  const current = conversation.value
  if (!current || requestingHuman.value) return

  const version = viewVersion
  interactionVersion += 1
  requestingHuman.value = true
  errorMessage.value = ''
  try {
    const { data } = await handoffPlatformConversation(current.id)
    if (version === viewVersion) {
      interactionVersion += 1
      conversation.value = { ...conversation.value, ...data }
    }
  } catch (error) {
    if (version === viewVersion) errorMessage.value = error.message || '转接失败，请重试。'
  } finally {
    requestingHuman.value = false
  }
}

async function send() {
  const current = conversation.value
  const body = draft.value.trim()
  if (!current || current.status === 'CLOSED' || !body || sending.value || loading.value) return

  if (retryMessage?.conversationId !== current.id || retryMessage.body !== body) {
    const key = Array.from(crypto.getRandomValues(new Uint8Array(16)),
      (byte) => byte.toString(16).padStart(2, '0')).join('')
    retryMessage = { conversationId: current.id, body, key }
  }

  const version = viewVersion
  interactionVersion += 1
  sending.value = true
  errorMessage.value = ''
  try {
    const { data } = await sendPlatformMessage(current.id, body, retryMessage.key)
    if (version !== viewVersion) return
    if (!messages.value.some((message) => message.id === data.id)) {
      messages.value.push(data)
      messages.value.sort((first, second) => first.id - second.id)
    }
    retryMessage = null
    draft.value = ''
    await scrollToLatest(version)
  } catch (error) {
    if (version === viewVersion) errorMessage.value = error.message || '消息发送失败，请重试'
  } finally {
    if (version === viewVersion) sending.value = false
  }
}

watch([id, orderId], () => {
  draft.value = ''
  retryMessage = null
  opening.value = false
  sending.value = false
  readError.value = ''
  lastReadId = null
  if (id.value) loadChat()
  else loadList()
}, { immediate: true })

function refreshConversationList() {
  if (!document.hidden && !id.value) return loadList(page.value, { background: true })
}

onMounted(() => {
  stopPolling = startSupportPolling(() => id.value ? syncChat() : refreshConversationList())
  window.addEventListener('fan-platform-unread-changed', refreshConversationList)
})
onBeforeUnmount(() => {
  viewVersion += 1
  stopPolling?.()
  window.removeEventListener('fan-platform-unread-changed', refreshConversationList)
})
</script>

<template>
  <main class="fan-page" :class="{ 'support-chat-page': id }">
    <div class="shell">
      <header class="fan-nav">
        <RouterLink class="brand" to="/activity"><i class="record-mark" /> LAST</RouterLink>
        <RouterLink class="profile-link" to="/profile">返回我的</RouterLink>
      </header>

      <template v-if="id">
        <section class="chat-heading">
          <RouterLink class="back-link" to="/platform-support">← 返回咨询列表</RouterLink>
          <h1>联系平台</h1>
          <p>使用问题或订单异常，可以在这里与平台沟通。</p>
        </section>

        <section v-if="loading" class="chat-state" role="status">正在打开客服会话…</section>
        <template v-else>
          <div v-if="readError" class="chat-error" role="status">{{ readError }}</div>
          <div v-if="errorMessage" class="chat-error" role="alert">
            <span>{{ errorMessage }}</span>
            <button v-if="!conversation" type="button" @click="loadChat">重试</button>
          </div>

          <section v-if="conversation" class="chat-panel" aria-label="平台客服聊天记录">
            <div class="chat-panel-header">
              <div>
                <h2>{{ conversation.orderId ? '订单咨询' : '普通咨询' }}</h2>
                <p><template v-if="conversation.orderId">订单 #{{ conversation.orderId }} · </template>{{ statusText(conversation.status) }}</p>
              </div>
              <button class="refresh-button" type="button" :disabled="sending || loadingOlder" @click="loadChat">刷新</button>
            </div>

            <div v-if="canRequestHuman || refundActionNote || interventionMessage" class="support-actions">
              <div v-if="canRequestHuman || canRequestIntervention" class="support-action-row">
                <button v-if="canRequestIntervention" class="intervention-rules-button" type="button"
                        :aria-expanded="showInterventionRules" aria-controls="intervention-rules"
                        @click="showInterventionRules = !showInterventionRules">
                  申请条件
                </button>
                <button v-if="canRequestHuman" class="refresh-button" type="button"
                        :disabled="requestingHuman" @click="requestHuman">
                  {{ requestingHuman ? '转接中…' : '转人工' }}
                </button>
                <button v-if="canRequestIntervention" class="refresh-button" type="button"
                        :disabled="applying" @click="requestIntervention">
                  {{ applying ? '申请中…' : refundActionLabel }}
                </button>
              </div>
              <p v-if="canRequestIntervention" v-show="showInterventionRules" id="intervention-rules" class="support-action-note">
                {{ refundActionNote }}
              </p>
              <p v-else-if="refundActionNote" class="support-action-note" role="status">{{ refundActionNote }}</p>
              <p v-if="refundAction?.merchantRejectionReason" class="support-action-note refund-rejection">
                商家拒绝理由 {{ refundAction.merchantRejectionReason }}
              </p>
              <p v-if="interventionMessage" class="support-action-note" role="status">{{ interventionMessage }}</p>
            </div>

            <div ref="messageList" class="message-list" aria-live="polite">
              <p v-if="!messages.length" class="empty-messages">
                {{ conversation.status === 'CLOSED' ? '暂无消息。' : '暂无消息，可以先向平台说明你的问题。' }}
              </p>
              <template v-for="message in messages" :key="message.id">
                <div v-if="message.senderType === 'HANDOFF'" class="support-handoff-divider">
                  {{ message.body }}
                </div>
                <article v-else class="message-row"
                         :class="{ 'message-row-mine': message.senderType === 'FAN' }">
                  <div class="message-content">
                    <div class="message-meta">
                      <span>{{ ({ FAN: '我', ADMIN: '平台客服', AI: 'AI 客服', SYSTEM: '系统' })[message.senderType] || '平台' }}</span>
                      <time>{{ formatTime(message.createdAt) }}</time>
                    </div>
                    <p class="message-bubble">{{ message.body }}</p>
                  </div>
                </article>
              </template>
            </div>

            <nav v-if="moreMessages" class="message-pagination" aria-label="历史消息">
              <button type="button" :disabled="loadingOlder" @click="loadOlder">
                {{ loadingOlder ? '加载中…' : '查看更早的消息' }}
              </button>
            </nav>

            <form v-if="conversation.status !== 'CLOSED'" class="message-form" @submit.prevent="send">
              <label for="platform-message">消息内容</label>
              <textarea id="platform-message" v-model="draft" :maxlength="messageLimit"
                        placeholder="请输入想咨询的问题" :disabled="sending" required />
              <div class="message-form-footer">
                <span>{{ draft.length }} / {{ messageLimit }}</span>
                <button type="submit" :disabled="sending || !draft.trim()">{{ sending ? '发送中…' : '发送消息' }}</button>
              </div>
            </form>
          </section>
        </template>
      </template>

      <div v-else class="support-layout">
        <div class="support-heading support-page-heading">
          <h1 id="platform-support-title">联系平台</h1>
        </div>

        <section class="fan-section support-card" aria-label="发起咨询">
          <div class="support-heading">
            <h2>{{ orderId ? '订单咨询' : '普通咨询' }}</h2>
            <span v-if="orderId" class="support-badge order-reference">订单 #{{ orderId }}</span>
          </div>
          <button class="primary-button start-button" type="button"
                  :disabled="opening || loading" @click="openConversation">
            {{ opening ? '正在打开…' : orderId ? '发起订单咨询' : '发起普通咨询' }}
          </button>
        </section>

        <p v-if="errorMessage" class="form-error support-error" role="alert">{{ errorMessage }}</p>

        <section class="fan-section support-card" aria-labelledby="platform-history-title">
          <h2 id="platform-history-title">我的咨询</h2>
          <p v-if="loading" class="support-empty" role="status">正在加载…</p>
          <p v-else-if="!conversations.length && !errorMessage" class="support-empty support-history-empty">
            <span class="empty-message-icon" aria-hidden="true"></span>
            暂无咨询记录
          </p>
          <ul v-else-if="conversations.length" class="support-list">
            <li v-for="item in conversations" :key="item.id">
              <RouterLink :to="`/platform-support/${item.id}`">
                <strong class="support-list-title">
                  {{ item.orderId ? `订单 #${item.orderId}` : '普通咨询' }}
                  <span v-if="item.hasUnreadReply" class="support-unread-dot" role="img"
                        aria-label="有未读回复"></span>
                </strong>
                <span class="support-badge" :data-status="item.status">{{ statusText(item.status) }}</span>
              </RouterLink>
            </li>
          </ul>
          <nav v-if="!loading && (page > 0 || moreConversations)" class="support-heading support-pagination" aria-label="咨询分页">
            <button class="secondary-button compact-button" type="button" :disabled="page === 0 || opening"
                    @click="loadList(page - 1)">上一页</button>
            <span>第 {{ page + 1 }} 页</span>
            <button class="secondary-button compact-button" type="button" :disabled="!moreConversations || opening"
                    @click="loadList(page + 1)">下一页</button>
          </nav>
          <button v-if="errorMessage && !loading" class="secondary-button" type="button" @click="loadList(page)">重试加载</button>
        </section>
      </div>
    </div>
  </main>
</template>

<style scoped>
.support-actions {
  flex: none;
  padding: 8px 16px;
  border-bottom: 1px solid var(--fan-line);
}
.support-action-row {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: flex-end;
  gap: 6px;
}
.support-action-row button { white-space: nowrap; }
.refund-rejection { overflow-wrap: anywhere; white-space: pre-wrap; }

.intervention-rules-button {
  margin-right: auto;
  padding: 7px 0;
  border: 0;
  background: transparent;
  color: var(--fan-button);
  font: inherit;
  font-size: 12px;
  text-decoration: underline;
  cursor: pointer;
}
.support-action-note {
  margin: 6px 0 0;
  color: var(--fan-muted);
  font-size: 12px;
  overflow-wrap: anywhere;
}
.support-action-note:empty { margin: 0; }

.support-layout { display: grid; gap: 12px; }
.support-heading {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}
.support-page-heading { padding: 4px 2px 2px; }
.support-page-heading h1 { margin: 0; font-size: 26px; line-height: 1.2; }
.support-card { display: grid; gap: 12px; min-width: 0; margin: 0; }
.support-card h2 { margin: 0; font-size: 16px; line-height: 1.35; }
.start-button { min-height: 44px; height: auto; padding: 10px 14px; font-size: 14px; }
.support-badge {
  max-width: 100%;
  padding: 5px 9px;
  border-radius: 999px;
  background: #eef1f6;
  color: var(--fan-button);
  font-size: 12px;
  font-weight: 700;
  line-height: 1.4;
  overflow-wrap: anywhere;
}
.support-badge[data-status="WAITING_AGENT"] { color: #79511d; background: #faf1e1; }
.support-badge[data-status="CLOSED"] { color: #565f6d; background: #eff1f3; }
.order-reference { font-variant-numeric: tabular-nums; }
.support-error { margin: 0 2px; overflow-wrap: anywhere; }
.support-empty {
  display: grid;
  justify-items: center;
  align-content: center;
  gap: 10px;
  padding: 18px 12px;
  margin: 0;
  border: 1px solid #e9edf2;
  border-radius: 10px;
  background: #f7f8fa;
  color: #606a79;
  font-size: 13px;
  text-align: center;
}
.support-history-empty { min-height: 102px; }
.empty-message-icon {
  position: relative;
  width: 25px;
  height: 18px;
  margin-bottom: 3px;
  border: 1.5px solid #78869c;
  border-radius: 6px;
}
.empty-message-icon::after {
  position: absolute;
  bottom: -4px;
  left: 5px;
  width: 6px;
  height: 6px;
  border-right: 1.5px solid #78869c;
  border-bottom: 1.5px solid #78869c;
  background: #f7f8fa;
  content: '';
  transform: rotate(45deg);
}
.compact-button { width: auto; min-height: 38px; height: auto; padding: 6px 10px; font-size: 13px; }
.compact-button:disabled { cursor: not-allowed; opacity: .55; }
.support-pagination { color: #606a79; font-size: 13px; }
.support-list { display: grid; gap: 8px; margin: 0; padding: 0; list-style: none; }
.support-list a {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  padding: 12px;
  border: 1px solid var(--fan-line);
  border-radius: 10px;
  color: var(--fan-ink);
  font-size: 14px;
  text-decoration: none;
}
.support-list a:hover { background: #f7f8fa; }
.support-list-title { display: inline-flex; align-items: center; gap: 8px; }
.support-unread-dot {
  flex: none;
  width: 8px;
  height: 8px;
  border-radius: 50%;
  background: #cf3434;
}
.support-list a:focus-visible {
  outline: 2px solid var(--fan-button);
  outline-offset: 2px;
}
</style>
