<script setup>
import { onBeforeUnmount, onMounted, ref } from 'vue'
import { getPendingRefundReminder } from '../api/refund'
import { useMerchantUserStore } from '../stores/merchant-user'
import { createNotificationSocket } from '../utils/notification-socket'

const store = useMerchantUserStore()
const hasPendingReminders = ref(false)
const reminderUnavailable = ref(false)
let version = 0
let timer

async function refreshReminder() {
  if (document.hidden) return
  const current = ++version
  try {
    const { data } = await getPendingRefundReminder()
    if (current !== version) return
    if (typeof data?.hasPendingReminders !== 'boolean') {
      reminderUnavailable.value = true
      return
    }
    hasPendingReminders.value = data.hasPendingReminders
    reminderUnavailable.value = false
  } catch {
    if (current === version) reminderUnavailable.value = true
  }
}

const socket = createNotificationSocket({
  WebSocketImpl: window.WebSocket,
  location: window.location,
  schedule: (fn, delay) => window.setTimeout(fn, delay),
  cancelSchedule: id => window.clearTimeout(id),
  onUpdate: refreshReminder,
  onNotice: () => {},
})

onMounted(() => {
  refreshReminder()
  socket.connect(store.token)
  timer = window.setInterval(refreshReminder, 30000)
  document.addEventListener('visibilitychange', refreshReminder)
})

onBeforeUnmount(() => {
  version += 1
  socket.stop()
  window.clearInterval(timer)
  document.removeEventListener('visibilitychange', refreshReminder)
})
</script>

<template>
  <RouterLink class="secondary action-link refund-review-entry" to="/refund-requests"
              :aria-label="hasPendingReminders ? '退款审核，有用户催办的退款待处理' : '退款审核'">
    退款审核
    <span v-if="hasPendingReminders" class="refund-reminder-dot" aria-hidden="true"></span>
  </RouterLink>
  <span v-if="reminderUnavailable" class="refund-reminder-error" role="status">
    催办状态加载失败。
    <button class="text-button" type="button" @click="refreshReminder">重试</button>
  </span>
</template>

<style scoped>
.refund-review-entry { position: relative; }
.refund-reminder-error { align-self: center; color: #a53d37; font-size: 13px; }
.refund-reminder-dot {
  position: absolute;
  top: -4px;
  right: -4px;
  width: 10px;
  height: 10px;
  box-sizing: content-box;
  border: 2px solid white;
  border-radius: 50%;
  background: #cf3434;
  pointer-events: none;
}
</style>
