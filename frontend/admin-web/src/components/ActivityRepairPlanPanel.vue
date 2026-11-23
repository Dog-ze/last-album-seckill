<script setup>
import { onBeforeUnmount, ref, watch } from 'vue'
import { getActivityRepairPlan } from '../api/activity-repair-plan.js'

const props = defineProps({
  activityId: { type: Number, required: true },
  revision: { type: Number, default: 0 },
})
const data = ref(null)
const loading = ref(false)
const error = ref('')
let version = 0
let disposed = false
const conclusions = {
  BLOCKED: '暂不能继续修复', REVIEW_REQUIRED: '发现差异，需要人工复核', NO_CHANGE: '本次未发现需要调整的数据',
}
function time(value) { return value ? String(value).replace('T', ' ').replace(/\.\d+$/, '') : '—' }
function userList(values) {
  if (values == null) return '暂无法计算'
  return values.length ? values.map(id => `#${id}`).join('、') : '无'
}
function reset() { version++; data.value = null; loading.value = false; error.value = '' }
async function load() {
  if (disposed || loading.value) return
  const current = ++version
  const activityId = props.activityId
  loading.value = true
  error.value = ''
  data.value = null
  try {
    const response = await getActivityRepairPlan(activityId)
    if (disposed || current !== version) return
    const plan = response.data
    if (!plan || String(plan.activityId) !== String(activityId) || plan.executable !== false
      || !Object.hasOwn(conclusions, plan.conclusion)
      || !Array.isArray(plan.blockers) || !Array.isArray(plan.tasks) || !Array.isArray(plan.notes)) {
      throw new Error('修复方案返回异常，请重新生成')
    }
    data.value = plan
  } catch (exception) {
    if (!disposed && current === version) error.value = exception.message || '生成修复方案失败'
  } finally {
    if (!disposed && current === version) loading.value = false
  }
}
watch(() => [props.activityId, props.revision], reset)
onBeforeUnmount(() => { disposed = true; reset() })
</script>

<template>
  <section class="repair-panel" aria-labelledby="repair-heading" :aria-busy="loading">
    <div class="repair-heading">
      <div><h3 id="repair-heading">异常修复方案</h3><p>核对整场活动的库存、购买资格和未完成任务。</p></div>
      <button class="repair-button" type="button" :disabled="loading" @click="load">
        {{ loading ? '正在核对…' : data ? '重新生成方案' : '生成修复方案' }}
      </button>
    </div>
    <p v-if="loading" class="repair-muted" role="status">正在读取订单、任务和 Redis 数据…</p>
    <p v-if="error" class="repair-error" role="alert">{{ error }}</p>
    <template v-if="data">
      <div class="repair-result" :class="{ blocked: data.conclusion === 'BLOCKED' }" role="status">
        <strong>{{ conclusions[data.conclusion] }}</strong><span>生成时间：{{ time(data.generatedAt) }}</span>
      </div>
      <ul v-if="data.blockers.length" class="repair-blockers"><li v-for="item in data.blockers" :key="item">{{ item }}</li></ul>
      <div v-if="data.stock" class="repair-grid">
        <div><span>总库存</span><strong>{{ data.stock.totalStock ?? '未知' }}</strong></div>
        <div><span>有效订单占用数量</span><strong>{{ data.stock.occupiedQuantity }}</strong></div>
        <div><span>Redis 当前库存</span><strong>{{ data.stock.currentStock ?? '缺失或格式异常' }}</strong></div>
        <div><span>按订单核算的建议库存</span><strong>{{ data.stock.suggestedStock ?? '暂无法计算' }}</strong></div>
        <div><span>待付款订单</span><strong>{{ data.stock.pendingOrderCount }} 笔</strong></div>
        <div><span>处理中抢购请求</span><strong>{{ data.stock.processingRequestCount }} 条</strong></div>
      </div>
      <section v-if="data.qualification" class="repair-section">
        <h4>购买资格核对</h4>
        <p>Redis 资格人数：{{ data.qualification.currentUserCount ?? '未知' }} · 有效订单对应人数：{{ data.qualification.expectedUserCount }}</p>
        <p>订单对应用户：{{ userList(data.qualification.expectedUserIds) }}</p>
        <p>缺失资格：{{ userList(data.qualification.missingUserIds) }}</p>
        <p>相对订单核算目标多出的资格：{{ userList(data.qualification.extraUserIds) }}</p>
      </section>
      <section class="repair-section">
        <h4>未完成或状态异常的任务（{{ data.tasks.length }} 条）</h4>
        <p v-if="!data.tasks.length" class="repair-muted">本次没有需要核对的任务。</p>
        <article v-for="task in data.tasks" :key="task.taskId" class="repair-task">
          <strong>任务 #{{ task.taskId }}</strong>
          <p>原订单 #{{ task.sourceOrderId }} · 递补订单 {{ task.targetOrderId == null ? '无' : `#${task.targetOrderId}` }}</p>
          <p>Redis 同步：{{ task.redisDone ? '已同步' : '未同步' }} · 完成标记：{{ task.redisMarkerExists ? '存在' : '不存在' }}</p>
          <p>{{ task.suggestion }}</p>
        </article>
      </section>
      <ul class="repair-notes"><li v-for="note in data.notes" :key="note">{{ note }}</li></ul>
    </template>
    <p class="repair-footnote">当前仅生成只读方案，不会修改库存、资格或任务。维护状态或订单变化后请重新生成；后续执行修复前也必须重新核对。</p>
  </section>
</template>

<style scoped>
.repair-panel { margin-bottom: 20px; padding: 16px; border: 1px solid #dce3ed; border-radius: 12px; background: #f8fafc; color: #40516e; }
.repair-heading { display: flex; justify-content: space-between; align-items: flex-start; flex-wrap: wrap; gap: 12px; }
.repair-heading h3 { margin: 0; font-size: 15px; color: #263850; }
.repair-heading p { margin: 7px 0 0; font-size: 12px; line-height: 1.6; }
.repair-button { padding: 9px 14px; border: 0; border-radius: 8px; background: #40516e; color: #fff; font: inherit; font-size: 13px; font-weight: 700; cursor: pointer; }
.repair-button:disabled { opacity: .55; cursor: not-allowed; }
.repair-button:focus-visible { outline: 3px solid #ed7269; outline-offset: 2px; }
.repair-result { display: flex; flex-wrap: wrap; justify-content: space-between; gap: 8px; margin: 16px 0; padding: 12px; border-radius: 8px; background: #eaf0f7; font-size: 13px; }
.repair-result.blocked { background: #fff0e5; color: #86501d; }
.repair-result span { font-size: 12px; }
.repair-grid { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 14px; }
.repair-grid span { display: block; margin-bottom: 5px; color: #71809a; font-size: 12px; }
.repair-grid strong { font-size: 14px; overflow-wrap: anywhere; }
.repair-section { margin-top: 18px; }
.repair-section h4 { margin: 0 0 10px; font-size: 14px; }
.repair-section p { margin: 7px 0; font-size: 13px; line-height: 1.7; overflow-wrap: anywhere; }
.repair-task { margin-top: 10px; padding: 12px; border: 1px solid #e0e6ef; border-radius: 8px; background: #fff; font-size: 13px; }
.repair-blockers { padding-left: 20px; color: #a44735; font-size: 13px; line-height: 1.8; }
.repair-notes { margin-top: 16px; padding-left: 20px; color: #66778e; font-size: 12px; line-height: 1.8; }
.repair-footnote { margin: 16px 0 0; padding-top: 12px; border-top: 1px solid #dfe6ef; color: #66778e; font-size: 12px; line-height: 1.8; }
.repair-error { padding: 10px; border-radius: 7px; background: #fff0ed; color: #9b3830; font-size: 13px; }
.repair-muted { color: #71809a; font-size: 12px; }
@media (max-width: 560px) { .repair-panel { padding: 12px; }.repair-grid { grid-template-columns: 1fr; } }
</style>
