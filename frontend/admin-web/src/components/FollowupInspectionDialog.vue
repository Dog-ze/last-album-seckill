<script setup>
import { nextTick, onBeforeUnmount, ref, watch } from 'vue'
import request from '../api/request'
import ActivityMaintenancePanel from './ActivityMaintenancePanel.vue'
import ActivityRepairPlanPanel from './ActivityRepairPlanPanel.vue'

const props = defineProps({ taskId: { type: Number, default: null } })
const emit = defineEmits(['close'])
const data = ref(null)
const loading = ref(false)
const error = ref('')
const closeButton = ref(null)
const repairPlanRevision = ref(0)
let version = 0
let returnFocus = null

const orderStatuses = { PENDING_PAYMENT: '待付款', PAID: '已付款', CLOSED: '已关闭', REFUNDED: '已退款' }
const sources = { SECKILL: '抢购', WAITLIST: '候补' }
function time(value) { return value ? String(value).replace('T', ' ').replace(/\.\d+$/, '') : '—' }
function qualification(value) { return value === true ? '在名单中' : value === false ? '不在名单中' : '无递补用户或结果未知' }
function orderStatus(value) { return orderStatuses[value] || value || '未知' }
function taskStatus(task) { return task.completed ? '已完成' : task.lastError ? '处理异常' : '处理中' }

async function load() {
  const current = ++version
  const id = props.taskId
  if (id == null) return
  loading.value = true
  error.value = ''
  data.value = null
  try {
    const response = await request.get(`/admin/waitlist/records/${id}/inspection`)
    if (current === version) data.value = response.data
  } catch (e) {
    if (current === version) error.value = e.message || '检查失败，请重试'
  } finally {
    if (current === version) loading.value = false
  }
}
function close() { emit('close') }
function onKeydown(event) { if (event.key === 'Escape' && props.taskId != null) close() }
watch(() => props.taskId, async (id, previous) => {
  if (id == null) {
    version++
    data.value = null
    error.value = ''
    loading.value = false
    if (previous != null) returnFocus?.focus()
    return
  }
  if (previous == null) returnFocus = document.activeElement
  load()
  await nextTick()
  closeButton.value?.focus()
}, { immediate: true })
window.addEventListener('keydown', onKeydown)
onBeforeUnmount(() => { version++; window.removeEventListener('keydown', onKeydown) })
</script>

<template>
  <div v-if="taskId != null" class="inspection-mask" @click.self="close">
    <section class="inspection-dialog" role="dialog" aria-modal="true" aria-labelledby="inspection-title">
      <header class="dialog-header"><div><h2 id="inspection-title">递补异常检查</h2><p>任务 #{{ taskId }}</p></div><button ref="closeButton" class="close-icon" type="button" aria-label="关闭检查详情" @click="close">×</button></header>
      <div class="dialog-body">
        <p v-if="loading" class="state" role="status">正在检查订单和库存…</p>
        <div v-else-if="error" class="state error" role="alert"><p>{{ error }}</p><button type="button" class="retry" @click="load">重新检查</button></div>
        <template v-else-if="data">
          <ActivityMaintenancePanel :activity-id="data.activity.id" @state-change="repairPlanRevision++" />
          <ActivityRepairPlanPanel :activity-id="data.activity.id" :revision="repairPlanRevision" />
          <p class="notice">{{ data.notice }}</p>
          <section class="group"><h3>活动与库存</h3><div class="grid">
            <div><span>活动</span><strong>{{ data.activity.name }} #{{ data.activity.id }}</strong></div>
            <div><span>活动状态</span><strong>{{ data.activity.status }}</strong></div>
            <div><span>总库存</span><strong>{{ data.activity.totalStock ?? '—' }}</strong></div>
            <div><span>Redis 库存</span><strong>{{ data.redis.stockKeyExists ? data.redis.redisStockValue : '库存记录不存在' }}</strong></div>
            <div><span>数据库库存字段</span><strong>{{ data.activity.databaseAvailableStock ?? '—' }}（不一定是实时库存）</strong></div>
            <div><span>检查时间</span><strong>{{ time(data.inspectedAt) }}</strong></div>
          </div></section>
          <section class="group"><h3>当前任务与资格</h3><div class="grid">
            <div><span>任务状态</span><strong>{{ taskStatus(data.task) }}</strong></div>
            <div><span>重试次数</span><strong>{{ data.task.retryCount }}</strong></div>
            <div><span>原用户 #{{ data.redis.sourceUserId }}</span><strong>{{ qualification(data.redis.sourceUserHasQualification) }}</strong></div>
            <div><span>递补用户 {{ data.redis.targetUserId != null ? `#${data.redis.targetUserId}` : '—' }}</span><strong>{{ qualification(data.redis.targetUserHasQualification) }}</strong></div>
            <div><span>Redis 完成标记</span><strong>{{ data.redis.taskDoneMarkerExists === true ? '存在' : data.redis.taskDoneMarkerExists === false ? '不存在' : '未知' }}</strong></div>
            <div><span>Redis 处理状态</span><strong>{{ data.task.redisDone ? '已处理' : '未处理' }}</strong></div>
          </div><p v-if="data.task.lastError" class="task-error">最近错误：{{ data.task.lastError }}</p></section>
          <section class="group"><h3>关联订单</h3><div class="order-grid"><div v-for="entry in [{label:'原订单', order:data.sourceOrder}, {label:'递补订单', order:data.targetOrder}]" :key="entry.label" class="order-box"><span>{{ entry.label }}</span><template v-if="entry.order"><strong>#{{ entry.order.id }} · {{ orderStatus(entry.order.status) }}</strong><p>用户 #{{ entry.order.userId }} · {{ sources[entry.order.source] || entry.order.source }} · {{ entry.order.quantity }} 件</p><p>订单号：{{ entry.order.orderNo }}</p></template><p v-else>{{ entry.label === '递补订单' && !data.task.targetOrderId ? '没有递补订单' : '订单不存在或无法找到' }}</p></div></div></section>
          <section class="group"><h3>前后关联任务</h3><div v-for="chain in [{label:'前一任务', items:data.previousTasks}, {label:'后一任务', items:data.nextTasks}]" :key="chain.label" class="chain"><span>{{ chain.label }}</span><p v-if="!chain.items?.length">暂无</p><p v-for="task in chain.items" :key="task.id">任务 #{{ task.id }} · {{ taskStatus(task) }} · Redis {{ task.redisDone ? '已处理' : '未处理' }}<template v-if="task.lastError"> · {{ task.lastError }}</template></p></div></section>
          <section class="group"><h3>有效订单（{{ data.activeOrderCount }} 笔）</h3><p v-if="!data.activeOrders?.length" class="muted">暂无待付款或已付款订单</p><div v-for="order in data.activeOrders" :key="order.id" class="active-order"><strong>订单 #{{ order.id }} · {{ orderStatus(order.status) }}</strong><span>用户 #{{ order.userId }} · {{ order.quantity }} 件 · {{ sources[order.source] || order.source }}</span></div><p v-if="data.activeOrdersTruncated" class="muted">仅显示前 100 笔，请结合订单管理查看完整记录。</p></section>
        </template>
      </div>
      <footer class="dialog-footer"><button type="button" class="close-button" @click="close">关闭</button></footer>
    </section>
  </div>
</template>

<style scoped>
.inspection-mask { position:fixed; inset:0; z-index:1000; display:flex; justify-content:center; align-items:center; padding:20px; background:rgba(25,38,57,.5); }
.inspection-dialog { display:flex; flex-direction:column; width:min(760px,100%); max-height:min(90vh,900px); overflow:hidden; border-radius:16px; background:#fff; box-shadow:0 22px 60px rgba(20,30,45,.25); color:#263850; }
.dialog-header { display:flex; align-items:flex-start; justify-content:space-between; gap:16px; padding:22px 24px; border-bottom:1px solid #e5eaf0; }.dialog-header h2 { margin:0; font-size:21px; }.dialog-header p { margin:6px 0 0; color:#8290a4; font-size:13px; }
.close-icon { width:38px; height:38px; border:0; border-radius:9px; color:#61748e; background:#f0f3f7; font-size:26px; cursor:pointer; }
.dialog-body { overflow:auto; min-height:0; padding:20px 24px; }.dialog-footer { display:flex; justify-content:flex-end; padding:16px 24px; border-top:1px solid #e5eaf0; }
.close-button,.retry { padding:9px 22px; border:0; border-radius:9px; color:#fff; background:#40516e; font:inherit; font-weight:700; cursor:pointer; }
.notice { margin:0 0 18px; padding:12px 14px; border-radius:9px; color:#725d36; background:#fff7e8; font-size:13px; line-height:1.6; }.group { margin:0 0 20px; }.group h3 { margin:0 0 12px; font-size:15px; }
.grid,.order-grid { display:grid; grid-template-columns:repeat(2,minmax(0,1fr)); gap:14px; }.grid span,.order-box>span,.chain>span { display:block; margin-bottom:5px; color:#8491a2; font-size:12px; }.grid strong,.order-box strong { display:block; overflow-wrap:anywhere; color:#40516e; font-size:13px; }.order-box { padding:12px; border:1px solid #e3e9f0; border-radius:9px; background:#f8fafc; }.order-box p,.chain p { margin:7px 0 0; color:#64758b; font-size:13px; overflow-wrap:anywhere; }.chain { margin-bottom:10px; }.task-error { padding:12px; border-radius:8px; color:#a7423b; background:#fff1ef; overflow-wrap:anywhere; font-size:13px; }.muted,.state { color:#71809a; font-size:13px; }.state { padding:28px 0; text-align:center; }.state.error { color:#b94c40; }.active-order { display:flex; flex-wrap:wrap; justify-content:space-between; gap:8px; padding:9px 0; border-bottom:1px solid #edf0f4; color:#64758b; font-size:13px; }
@media(max-width:560px) { .inspection-mask { padding:10px; }.dialog-header,.dialog-body,.dialog-footer { padding:16px; }.grid,.order-grid { grid-template-columns:1fr; } }
</style>
