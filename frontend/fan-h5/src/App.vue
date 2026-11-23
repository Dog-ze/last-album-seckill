<script setup>
import { onBeforeUnmount, ref, watch } from 'vue'
import { useUserStore } from './stores/user'
import { createNotificationSocket } from './utils/notification-socket'
import { createNoticeTimer } from './utils/notice-timer'

const store = useUserStore()
const hasNewNotice = ref(false)
const notice = createNoticeTimer({
  show: (visible) => { hasNewNotice.value = visible },
  schedule: (callback, delay) => window.setTimeout(callback, delay),
  cancel: (timer) => window.clearTimeout(timer),
})
const client = createNotificationSocket({
  WebSocketImpl: WebSocket,
  location: window.location,
  schedule: (callback, delay) => window.setTimeout(callback, delay),
  cancelSchedule: (timer) => window.clearTimeout(timer),
  onUpdate: () => window.dispatchEvent(new Event('fan-notifications-changed')),
  onNotice: notice.notify,
})
watch(() => store.token, (token) => { notice.dismiss(); client.connect(token) }, { immediate: true })
onBeforeUnmount(() => { notice.dismiss(); client.stop() })
</script>

<template>
  <RouterView :key="$route.path" />
  <RouterLink v-if="hasNewNotice" class="notice-toast" to="/notifications" @click="notice.dismiss">你有一条新消息，点击查看</RouterLink>
</template>

<style scoped>
.notice-toast { position:fixed; z-index:50; top:18px; left:50%; transform:translateX(-50%); max-width:calc(100vw - 32px); padding:12px 18px; border-radius:12px; background:#40516e; color:#fff; font-size:14px; text-decoration:none; box-shadow:0 6px 18px rgba(0,0,0,.18); }
</style>
