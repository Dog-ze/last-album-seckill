<script setup>
import { onMounted, reactive, ref } from 'vue'
import AdminLayout from '../components/AdminLayout.vue'
import FollowupInspectionDialog from '../components/FollowupInspectionDialog.vue'
import request from '../api/request'

const filters = reactive({ merchantId: '', activityId: '', status: '', taskStatus: '' })
const applied = ref({ ...filters })
const entries = ref([])
const records = ref([])
const inspectionTaskId = ref(null)
const recordsExpanded = ref(false)
const entryPage = ref(0)
const recordPage = ref(0)
const entryTotal = ref(0)
const recordTotal = ref(0)
const loadingEntries = ref(false)
const loadingRecords = ref(false)
const entryError = ref('')
const recordError = ref('')
const filterError = ref('')
const size = 20
let entryRequest = 0
let recordRequest = 0

const statuses = { WAITING: '候补中', OFFERED: '已获得付款资格', FULFILLED: '已付款', EXPIRED: '已失效', CANCELLED: '已退出', REFUNDED: '已退款' }
const taskStatuses = { PROCESSING: '处理中', COMPLETED: '已完成', FAILED: '处理异常' }
function time(value) { return value ? String(value).replace('T', ' ').replace(/\.\d+$/, '') : '—' }
function params(page) {
  const result = { page, size }
  if (applied.value.merchantId) result.merchantId = applied.value.merchantId
  if (applied.value.activityId) result.activityId = applied.value.activityId
  return result
}

async function loadEntries() {
  const current = ++entryRequest
  loadingEntries.value = true
  entryError.value = ''
  try {
    const query = params(entryPage.value)
    if (applied.value.status) query.status = applied.value.status
    const response = await request.get('/admin/waitlist/entries', { params: query })
    if (current !== entryRequest) return
    entries.value = response.data?.items || []
    entryTotal.value = response.data?.total || 0
  } catch (error) {
    if (current !== entryRequest) return
    entries.value = []
    entryTotal.value = 0
    entryError.value = error.message || '候补队列加载失败'
  } finally { if (current === entryRequest) loadingEntries.value = false }
}

async function loadRecords() {
  const current = ++recordRequest
  loadingRecords.value = true
  recordError.value = ''
  try {
    const query = params(recordPage.value)
    if (applied.value.taskStatus) query.taskStatus = applied.value.taskStatus
    const response = await request.get('/admin/waitlist/records', { params: query })
    if (current !== recordRequest) return
    records.value = response.data?.items || []
    recordTotal.value = response.data?.total || 0
  } catch (error) {
    if (current !== recordRequest) return
    records.value = []
    recordTotal.value = 0
    recordError.value = error.message || '递补记录加载失败'
  } finally { if (current === recordRequest) loadingRecords.value = false }
}

async function applyFilters() {
  filterError.value = ''
  const merchantId = String(filters.merchantId).trim()
  const activityId = String(filters.activityId).trim()
  for (const [label, value] of [['商家编号', merchantId], ['活动编号', activityId]]) {
    if (value && (!/^[1-9]\d*$/.test(value) || !Number.isSafeInteger(Number(value)))) {
      filterError.value = `${label}必须是有效的正整数`
      return
    }
  }
  applied.value = { merchantId, activityId, status: filters.status, taskStatus: filters.taskStatus }
  recordsExpanded.value = false
  entryPage.value = 0
  recordPage.value = 0
  await Promise.all([loadEntries(), loadRecords()])
}
async function resetFilters() { Object.assign(filters, { merchantId: '', activityId: '', status: '', taskStatus: '' }); await applyFilters() }
async function changeEntryPage(delta) { const next = entryPage.value + delta; if (loadingEntries.value || next < 0 || next * size >= entryTotal.value) return; entryPage.value = next; await loadEntries() }
async function changeRecordPage(delta) { const next = recordPage.value + delta; if (loadingRecords.value || next < 0 || next * size >= recordTotal.value) return; recordPage.value = next; await loadRecords() }
async function toggleRecords() { recordsExpanded.value = !recordsExpanded.value; if (!recordsExpanded.value && recordPage.value !== 0) { recordPage.value = 0; await loadRecords() } }
onMounted(applyFilters)
</script>

<template>
  <AdminLayout><main class="content">
    <div class="page-title"><div><h1>候补管理</h1><p>查看各商家的候补队列、递补记录与任务状态。</p></div></div>
    <section class="card panel"><div class="section-title"><div><h2>筛选条件</h2><p>可按商家、活动、候补状态和任务状态筛选。</p></div></div><form class="filters" @submit.prevent="applyFilters"><label><span>商家编号</span><input v-model="filters.merchantId" inputmode="numeric" placeholder="留空查看全部"></label><label><span>活动编号</span><input v-model="filters.activityId" inputmode="numeric" placeholder="留空查看全部"></label><label><span>候补状态</span><select v-model="filters.status"><option value="">全部状态</option><option v-for="(label, value) in statuses" :key="value" :value="value">{{ label }}</option></select></label><label><span>递补任务状态</span><select v-model="filters.taskStatus"><option value="">全部状态</option><option v-for="(label, value) in taskStatuses" :key="value" :value="value">{{ label }}</option></select></label><div class="actions"><button class="primary" type="submit">查询</button><button class="secondary" type="button" @click="resetFilters">重置</button></div></form><p v-if="filterError" class="error">{{ filterError }}</p><p class="note">候补状态只影响候补队列；任务状态只影响递补记录。</p></section>
    <section class="card panel"><div class="section-title"><div><h2>候补队列</h2><p>共 {{ entryTotal }} 条候补记录。</p></div><button class="secondary" :disabled="loadingEntries" @click="loadEntries">刷新队列</button></div><p v-if="entryError" class="error">{{ entryError }} <button class="text-button" @click="loadEntries">重试</button></p><div v-if="loadingEntries" class="empty-state">正在加载候补队列…</div><div v-else-if="!entries.length && !entryError" class="empty-state">暂无符合条件的候补记录。</div><div v-else-if="entries.length" class="table-scroll"><table><thead><tr><th>商家</th><th>活动</th><th>用户</th><th>排队位置</th><th>候补状态</th><th>加入时间</th><th>获得资格时间</th><th>关联订单</th></tr></thead><tbody><tr v-for="entry in entries" :key="entry.id"><td>{{ entry.merchantName || '未知商家' }} #{{ entry.merchantId }}</td><td>{{ entry.activityName || '未知活动' }} #{{ entry.activityId }}</td><td>{{ entry.username || '未知用户' }} #{{ entry.userId }}</td><td>{{ entry.displayPosition == null ? '—' : `第 ${entry.displayPosition} 位` }}</td><td>{{ statuses[entry.status] || entry.status }}</td><td>{{ time(entry.joinedAt) }}</td><td>{{ time(entry.offeredAt) }}</td><td>{{ entry.orderId ? `#${entry.orderId}` : '—' }}</td></tr></tbody></table></div><div v-if="entryTotal" class="pagination"><span>第 {{ entryPage + 1 }} / {{ Math.ceil(entryTotal / size) }} 页</span><div class="actions"><button class="secondary" :disabled="entryPage === 0 || loadingEntries" @click="changeEntryPage(-1)">上一页</button><button class="secondary" :disabled="(entryPage + 1) * size >= entryTotal || loadingEntries" @click="changeEntryPage(1)">下一页</button></div></div></section>
    <section class="card panel"><div class="section-title"><div><h2>递补记录</h2><p>共 {{ recordTotal }} 条后续任务记录。</p></div><button class="secondary" :disabled="loadingRecords" @click="loadRecords">刷新记录</button></div><p v-if="recordError" class="error">{{ recordError }} <button class="text-button" @click="loadRecords">重试</button></p><div v-if="loadingRecords" class="empty-state">正在加载递补记录…</div><div v-else-if="!records.length && !recordError" class="empty-state">暂无符合条件的递补记录。</div><div v-else-if="records.length" id="record-list" class="record-list"><article v-for="record in (recordsExpanded ? records : records.slice(0, 1))" :key="record.taskId" class="record"><div class="record-heading"><div><h3>任务 #{{ record.taskId }}</h3><p>{{ record.merchantName || '未知商家' }} · {{ record.activityName || '未知活动' }}</p></div><span class="badge" :class="{ failed: record.taskStatus === 'FAILED', completed: record.taskStatus === 'COMPLETED' }">{{ taskStatuses[record.taskStatus] || record.taskStatus || '未知' }}</span></div><div class="record-grid"><div><span>商家编号</span><strong>#{{ record.merchantId }}</strong></div><div><span>活动编号</span><strong>#{{ record.activityId }}</strong></div><div><span>原用户</span><strong>{{ record.fromUsername || `用户 #${record.fromUserId}` }}</strong></div><div><span>原订单</span><strong>{{ record.sourceOrderNo || `#${record.sourceOrderId}` }}</strong></div><div><span>释放原因</span><strong>{{ record.releaseReason || '未知' }}</strong></div><div><span>递补用户</span><strong>{{ record.toUserId ? (record.toUsername || `用户 #${record.toUserId}`) : '无候补用户' }}</strong></div><div><span>递补订单</span><strong>{{ record.targetOrderNo || (record.targetOrderId ? `#${record.targetOrderId}` : '—') }}</strong></div><div><span>重试次数</span><strong>{{ record.retryCount }}</strong></div><div><span>下一次重试</span><strong>{{ record.taskStatus === 'COMPLETED' ? '—' : time(record.nextRetryAt) }}</strong></div><div><span>创建时间</span><strong>{{ time(record.createdAt) }}</strong></div><div><span>最近更新</span><strong>{{ time(record.updatedAt) }}</strong></div></div><button class="secondary inspection-button" type="button" @click="inspectionTaskId = record.taskId">检查异常</button><div v-if="record.lastError" class="error-detail"><strong>最近错误</strong><p>{{ record.lastError }}</p></div></article></div><button v-if="recordTotal > 1 && !loadingRecords && !recordError" class="secondary record-toggle" type="button" :aria-expanded="recordsExpanded" aria-controls="record-list" @click="toggleRecords">{{ recordsExpanded ? '收起记录' : '展开更多记录' }}</button><div v-if="recordsExpanded && recordTotal" class="pagination"><span>第 {{ recordPage + 1 }} / {{ Math.ceil(recordTotal / size) }} 页</span><div class="actions"><button class="secondary" :disabled="recordPage === 0 || loadingRecords" @click="changeRecordPage(-1)">上一页</button><button class="secondary" :disabled="(recordPage + 1) * size >= recordTotal || loadingRecords" @click="changeRecordPage(1)">下一页</button></div></div></section>
  </main><FollowupInspectionDialog :task-id="inspectionTaskId" @close="inspectionTaskId = null" /></AdminLayout>
</template>

<style scoped>
.inspection-button { margin-top: 18px; }
.record-toggle { display: flex; align-items: center; justify-content: center; gap: 8px; width: 100%; min-height: 44px; margin-top: 14px; border: 1px solid #dce3ed; border-radius: 10px; background: #f7f9fc; color: #405674; font: inherit; font-size: 14px; font-weight: 700; cursor: pointer; transition: background .2s, border-color .2s, color .2s; }
.record-toggle::after { content: ''; width: 7px; height: 7px; border-right: 2px solid currentColor; border-bottom: 2px solid currentColor; transform: rotate(45deg) translateY(-2px); transition: transform .2s; }
.record-toggle[aria-expanded="true"]::after { transform: rotate(225deg) translate(-2px, -2px); }
.record-toggle:hover { border-color: #aebed3; background: #edf2f8; color: #293f60; }
.record-toggle:focus-visible { outline: 3px solid rgba(64, 86, 116, .3); outline-offset: 2px; }
.panel { margin-top: 22px; }.section-title { display: flex; justify-content: space-between; gap: 16px; align-items: flex-start; margin-bottom: 18px; }.section-title h2 { margin: 0; }.section-title p, .note { color: #77859a; font-size: 13px; }.filters { display: grid; grid-template-columns: repeat(4, minmax(0, 1fr)); gap: 14px; align-items: end; }.filters label { display: grid; gap: 7px; color: #65748a; font-size: 13px; }.filters input, .filters select { box-sizing: border-box; width: 100%; min-height: 42px; padding: 0 12px; border: 1px solid #dce2ea; border-radius: 8px; background: #fff; font: inherit; }.actions { display: flex; gap: 8px; }.empty-state { padding: 30px 12px; color: #8b97a7; text-align: center; }.table-scroll { overflow-x: auto; }table { width: 100%; min-width: 1100px; border-collapse: collapse; }th, td { padding: 14px 12px; border-bottom: 1px solid #e8edf3; color: #52637a; font-size: 13px; text-align: left; white-space: nowrap; }.record-list { display: grid; gap: 12px; }.record { padding: 18px; border: 1px solid #e1e7ee; border-radius: 12px; background: #fafbfd; }.record-heading { display: flex; justify-content: space-between; gap: 16px; }.record-heading h3 { margin: 0; }.record-heading p { color: #8491a2; }.badge { height: fit-content; padding: 6px 10px; border-radius: 999px; background: #fff2dc; color: #9c6719; font-size: 12px; }.badge.completed { background: #e4f4e9; color: #287b4f; }.badge.failed { background: #fde9e7; color: #bb4a40; }.record-grid { display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); gap: 18px; }.record-grid span, .record-grid strong { display: block; overflow-wrap: anywhere; }.record-grid span { margin-bottom: 6px; color: #929eac; font-size: 12px; }.record-grid strong { color: #42546b; font-size: 13px; }.error-detail { margin-top: 18px; padding: 12px; border-radius: 8px; background: #fff1ef; color: #a7423b; font-size: 13px; }.error-detail p { overflow-wrap: anywhere; white-space: pre-wrap; }.pagination { display: flex; justify-content: space-between; gap: 12px; align-items: center; margin-top: 18px; color: #7e8b9c; font-size: 13px; }@media (max-width: 900px) { .filters, .record-grid { grid-template-columns: repeat(2, minmax(0, 1fr)); } }@media (max-width: 520px) { .filters, .record-grid { grid-template-columns: 1fr; }.section-title, .pagination { align-items: flex-start; flex-direction: column; } }
</style>
