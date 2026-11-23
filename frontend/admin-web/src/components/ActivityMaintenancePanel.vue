<script setup>
import { onBeforeUnmount, reactive, ref, watch } from 'vue'
import { getActivityMaintenance, updateActivityMaintenance } from '../api/activity-maintenance.js'
import { createActivityMaintenanceController } from '../utils/activity-maintenance.js'

const props = defineProps({ activityId: { type: Number, required: true } })
const emit = defineEmits(['state-change'])
const state = reactive({})
const action = ref(null)
const reason = ref('')
const controller = createActivityMaintenanceController({
  state, getMaintenance: getActivityMaintenance, updateMaintenance: updateActivityMaintenance,
})

function time(value) {
  return value ? String(value).replace('T', ' ').replace(/\.\d+$/, '') : '—'
}
function choose(enabled) {
  if (!state.data || state.loading || state.submitting) return
  state.error = ''
  state.success = ''
  reason.value = ''
  action.value = enabled
}
function cancel() {
  if (state.submitting) return
  action.value = null
  state.error = ''
}
async function refresh() {
  if (state.submitting || state.loading) return
  emit('state-change')
  action.value = null
  reason.value = ''
  try {
    await controller.load(props.activityId)
  } finally {
    emit('state-change')
  }
}
async function confirm() {
  if (action.value === null) return
  emit('state-change')
  try {
    if (await controller.submit(action.value, reason.value)) {
      action.value = null
      reason.value = ''
    }
  } finally {
    // 提交期间也可能生成方案，结束时再次清除，避免保留旧维护状态的快照。
    emit('state-change')
  }
}

watch(() => props.activityId, id => {
  action.value = null
  reason.value = ''
  controller.load(id)
}, { immediate: true })
onBeforeUnmount(controller.dispose)
</script>

<template>
  <section class="maintenance-panel" aria-labelledby="maintenance-heading" :aria-busy="state.loading || state.submitting">
    <div class="maintenance-heading">
      <h3 id="maintenance-heading">活动维护</h3>
      <button class="maintenance-refresh" type="button" :disabled="state.loading || state.submitting" @click="refresh">
        {{ state.loading ? '读取中…' : '刷新维护状态' }}
      </button>
    </div>

    <p v-if="state.loading" class="maintenance-muted" role="status">正在读取当前活动的维护状态…</p>
    <p v-if="state.success" class="maintenance-success" role="status">{{ state.success }}</p>
    <p v-if="state.error" class="maintenance-error" role="alert">{{ state.error }}</p>

    <template v-if="state.data">
      <div class="maintenance-summary">
        <span class="maintenance-badge" :class="{ enabled: state.data.maintenanceEnabled }">
          {{ state.data.maintenanceEnabled ? '维护中' : '未开启维护' }}
        </span>
        <span class="maintenance-muted">活动 #{{ activityId }}</span>
      </div>
      <p class="maintenance-description">
        {{ state.data.maintenanceEnabled
          ? '新抢购和加入候补已暂停。已有订单仍可付款、取消、退款，超时照常处理。'
          : '新抢购和加入候补按活动时间、库存及用户资格判断。' }}
      </p>
      <p v-if="state.data.maintenanceReason" class="maintenance-reason">维护原因：{{ state.data.maintenanceReason }}</p>
      <p v-if="state.data.maintenanceUpdatedAt" class="maintenance-muted">
        最近操作：{{ time(state.data.maintenanceUpdatedAt) }}
        · 管理员 #{{ state.data.maintenanceUpdatedBy ?? '—' }}
      </p>

      <div v-if="action === null" class="maintenance-actions">
        <button class="maintenance-button" :class="{ warning: !state.data.maintenanceEnabled }" type="button"
          :disabled="state.submitting" @click="choose(!state.data.maintenanceEnabled)">
          {{ state.data.maintenanceEnabled ? '关闭维护' : '开启维护' }}
        </button>
      </div>

      <form v-else class="maintenance-form" @submit.prevent="confirm">
        <template v-if="action">
          <label :for="`maintenance-reason-${activityId}`">维护原因</label>
          <textarea :id="`maintenance-reason-${activityId}`" v-model="reason" maxlength="500" rows="3"
            required :disabled="state.submitting" placeholder="例如：检查库存与购买资格异常" />
          <div class="maintenance-counter">{{ reason.length }} / 500</div>
          <p class="maintenance-muted">确认后暂停这场活动的新抢购和加入候补，不会取消已有订单。</p>
        </template>
        <p v-else class="maintenance-description">确认关闭维护？关闭后，新抢购和加入候补将继续按活动原有规则判断。</p>
        <div class="maintenance-actions">
          <button class="maintenance-button secondary" type="button" :disabled="state.submitting" @click="cancel">取消</button>
          <button class="maintenance-button" :class="{ warning: action }" type="submit" :disabled="state.submitting">
            {{ state.submitting ? '提交中…' : action ? '确认开启维护' : '确认关闭维护' }}
          </button>
        </div>
      </form>
    </template>
    <p v-else-if="!state.loading && !state.submitting" class="maintenance-muted">状态尚未确认，请先刷新维护状态。</p>
    <p v-if="state.submitting" class="maintenance-muted" role="status">正在提交并读取最新维护状态…</p>
    <p class="maintenance-note">维护开关只暂停新入口，不会自动修复库存或结束异常任务。已有请求和订单处理仍可能继续。</p>
  </section>
</template>

<style scoped>
.maintenance-panel { margin: 0 0 20px; padding: 16px; border: 1px solid #dce3ed; border-radius: 12px; background: #f8fafc; }
.maintenance-heading,.maintenance-summary,.maintenance-actions { display: flex; align-items: center; flex-wrap: wrap; gap: 10px; }
.maintenance-heading { justify-content: space-between; margin-bottom: 14px; }
.maintenance-heading h3 { margin: 0; font-size: 15px; color: #263850; }
.maintenance-refresh { padding: 6px 10px; border: 1px solid #d7dfeb; border-radius: 7px; background: #fff; color: #40516e; font: inherit; font-size: 12px; cursor: pointer; }
.maintenance-badge { padding: 5px 10px; border-radius: 6px; background: #e8edf4; color: #40516e; font-size: 12px; font-weight: 700; }
.maintenance-badge.enabled { background: #fff0d6; color: #89550c; }
.maintenance-description,.maintenance-reason { margin: 12px 0; color: #40516e; font-size: 13px; line-height: 1.7; overflow-wrap: anywhere; }
.maintenance-muted { color: #66778e; font-size: 12px; line-height: 1.7; }
.maintenance-actions { justify-content: flex-end; margin-top: 14px; }
.maintenance-button { padding: 9px 15px; border: 0; border-radius: 8px; background: #40516e; color: #fff; font: inherit; font-size: 13px; font-weight: 700; cursor: pointer; }
.maintenance-button.warning { background: #8a5b20; }
.maintenance-button.secondary { border: 1px solid #d7dfeb; background: #fff; color: #40516e; }
.maintenance-button:disabled,.maintenance-refresh:disabled { opacity: .55; cursor: not-allowed; }
.maintenance-form { margin-top: 14px; padding-top: 14px; border-top: 1px solid #dfe6ef; }
.maintenance-form label { display: block; margin-bottom: 8px; font-size: 13px; font-weight: 700; color: #40516e; }
.maintenance-form textarea { display: block; width: 100%; box-sizing: border-box; min-height: 86px; resize: vertical; border: 1px solid #cdd7e4; border-radius: 8px; padding: 10px; background: #fff; color: #263850; font: inherit; font-size: 13px; }
.maintenance-counter { margin-top: 6px; text-align: right; color: #72819a; font-size: 12px; }
.maintenance-error,.maintenance-success { margin: 10px 0; padding: 10px; border-radius: 7px; font-size: 13px; line-height: 1.6; overflow-wrap: anywhere; }
.maintenance-error { color: #9b3830; background: #fff0ed; }
.maintenance-success { color: #276149; background: #e9f5ee; }
.maintenance-note { margin: 14px 0 0; padding-top: 12px; border-top: 1px solid #dfe6ef; font-size: 12px; line-height: 1.7; color: #66778e; }
button:focus-visible,textarea:focus-visible { outline: 3px solid #ed7269; outline-offset: 2px; }
@media(max-width:560px) { .maintenance-panel { padding: 12px; }.maintenance-heading { align-items: flex-start; }.maintenance-actions { justify-content: stretch; }.maintenance-actions button { flex: 1; } }
</style>
