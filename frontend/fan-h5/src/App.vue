<script setup>
import { onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { isFanSessionEvent, useUserStore } from './stores/user'
import { createNotificationSocket } from './utils/notification-socket'
import { createNoticeTimer } from './utils/notice-timer'

const store = useUserStore()
const route = useRoute()
const hasNewNotice = ref(false)
const platformConversationId = ref(null)
const hasPlatformReply = ref(false)
const notice = createNoticeTimer({
  show: (visible) => { hasNewNotice.value = visible },
  schedule: (callback, delay) => window.setTimeout(callback, delay),
  cancel: (timer) => window.clearTimeout(timer),
})
const platformNotice = createNoticeTimer({
  show: (visible) => { hasPlatformReply.value = visible },
  schedule: (callback, delay) => window.setTimeout(callback, delay),
  cancel: (timer) => window.clearTimeout(timer),
})

function isViewingConversation(conversationId) {
  return !document.hidden && route.params.conversationId === conversationId
}

function handlePlatformReply(conversationId) {
  if (!store.ensureCurrentSession()) return
  window.dispatchEvent(new Event('fan-platform-unread-changed'))
  if (isViewingConversation(conversationId)) return

  platformConversationId.value = conversationId
  platformNotice.notify()
}

const client = createNotificationSocket({
  WebSocketImpl: WebSocket,
  location: window.location,
  schedule: (callback, delay) => window.setTimeout(callback, delay),
  cancelSchedule: (timer) => window.clearTimeout(timer),
  onUpdate: () => {
    if (store.ensureCurrentSession()) window.dispatchEvent(new Event('fan-notifications-changed'))
  },
  onNotice: () => { if (store.ensureCurrentSession()) notice.notify() },
  onPlatformReply: handlePlatformReply,
})
watch(() => store.token, (token) => {
  notice.dismiss()
  platformNotice.dismiss()
  platformConversationId.value = null
  client.connect(token)
}, { immediate: true })
watch(() => route.params.conversationId, () => {
  if (hasPlatformReply.value && isViewingConversation(platformConversationId.value)) platformNotice.dismiss()
})
function handleStorage(event) {
  if (isFanSessionEvent(event)) store.ensureCurrentSession()
}
function checkVisibleSession() {
  if (document.hidden || !store.ensureCurrentSession()) return
  if (hasPlatformReply.value && isViewingConversation(platformConversationId.value)) platformNotice.dismiss()
}
onMounted(() => {
  window.addEventListener('storage', handleStorage)
  window.addEventListener('pageshow', checkVisibleSession)
  document.addEventListener('visibilitychange', checkVisibleSession)
  checkVisibleSession()
})
onBeforeUnmount(() => {
  window.removeEventListener('storage', handleStorage)
  window.removeEventListener('pageshow', checkVisibleSession)
  document.removeEventListener('visibilitychange', checkVisibleSession)
  notice.dismiss()
  platformNotice.dismiss()
  client.stop()
})
</script>

<template>
  <RouterView :key="$route.path" />
  <RouterLink v-if="hasPlatformReply" class="notice-toast"
              :to="`/platform-support/${platformConversationId}`" @click="platformNotice.dismiss">
    平台客服有新回复，点击查看
  </RouterLink>
  <RouterLink v-else-if="hasNewNotice" class="notice-toast" to="/notifications" @click="notice.dismiss">你有一条新消息，点击查看</RouterLink>
</template>

<style scoped>
.notice-toast { position:fixed; z-index:50; top:18px; left:50%; transform:translateX(-50%); max-width:calc(100vw - 32px); padding:12px 18px; border-radius:12px; background:#40516e; color:#fff; font-size:14px; text-decoration:none; box-shadow:0 6px 18px rgba(0,0,0,.18); }
</style>
