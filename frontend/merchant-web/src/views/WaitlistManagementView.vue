<script setup>
import { onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import request from '../api/request'
import { getMyActivities, logout } from '../api/merchant'
import { useMerchantUserStore } from '../stores/merchant-user'

const router = useRouter()
const store = useMerchantUserStore()
const activities = ref([])
const activityId = ref('')
const status = ref('')
const entries = ref([])
const records = ref([])
const recordsExpanded = ref(false)
const entryPage = ref(0)
const recordPage = ref(0)
const entryTotal = ref(0)
const recordTotal = ref(0)
const loadingActivities = ref(false)
const loadingEntries = ref(false)
const loadingRecords = ref(false)
const activityError = ref('')
const entryError = ref('')
const recordError = ref('')
const size = 20
let entryRequest = 0
let recordRequest = 0

const statuses = { WAITING: '候补中', OFFERED: '已获得付款资格', FULFILLED: '已付款', EXPIRED: '已失效', CANCELLED: '已退出', REFUNDED: '已退款' }
function time(value) { return value ? value.replace('T', ' ').replace(/\.\d+$/, '') : '—' }

async function loadActivities() {
  loadingActivities.value = true
  activityError.value = ''
  try {
    const response = await getMyActivities(listPage.value)
    activities.value = response.data || []
    if (activities.value.length) {
      activityId.value = String(activities.value[0].id)
      await changeActivity()
    }
  } catch (error) { activityError.value = error.message } finally { loadingActivities.value = false }
}

async function loadEntries() {
  if (!activityId.value) return
  const current = ++entryRequest
  loadingEntries.value = true
  entryError.value = ''
  try {
    const params = { activityId: activityId.value, page: entryPage.value, size }
    if (status.value) params.status = status.value
    const response = await request.get('/merchant/waitlist/entries', { params })
    if (current !== entryRequest) return
    entries.value = response.data.items
    entryTotal.value = response.data.total
  } catch (error) {
    if (current !== entryRequest) return
    entries.value = []
    entryTotal.value = 0
    entryError.value = error.message
  } finally { if (current === entryRequest) loadingEntries.value = false }
}

async function loadRecords() {
  if (!activityId.value) return
  const current = ++recordRequest
  loadingRecords.value = true
  recordError.value = ''
  try {
    const response = await request.get('/merchant/waitlist/records', { params: { activityId: activityId.value, page: recordPage.value, size } })
    if (current !== recordRequest) return
    records.value = response.data.items
    recordTotal.value = response.data.total
  } catch (error) {
    if (current !== recordRequest) return
    records.value = []
    recordTotal.value = 0
    recordError.value = error.message
  } finally { if (current === recordRequest) loadingRecords.value = false }
}

async function refresh() { await Promise.all([loadEntries(), loadRecords()]) }
async function changeActivity() { recordsExpanded.value = false; entryPage.value = 0; recordPage.value = 0; entries.value = []; records.value = []; await refresh() }
async function changeStatus() { entryPage.value = 0; await loadEntries() }
async function changeEntryPage(delta) { entryPage.value += delta; await loadEntries() }
async function changeRecordPage(delta) { recordPage.value += delta; await loadRecords() }
async function toggleRecords() { recordsExpanded.value = !recordsExpanded.value; if (!recordsExpanded.value && recordPage.value !== 0) { recordPage.value = 0; await loadRecords() } }
async function handleLogout() { try { await logout() } finally { store.clearLogin(); router.replace('/login') } }
onMounted(loadActivities)
const listPage = ref(0)
const pageChanging = ref(false)
async function changeListPage(delta) {
  if (pageChanging.value) return
  pageChanging.value = true
  listPage.value = Math.max(0, listPage.value + delta)
  try { await loadActivities() } finally { pageChanging.value = false }
}
</script>

<template>
  <nav aria-label="列表分页" style="display:flex;gap:12px;align-items:center;padding:12px 24px;background:white">
    <button :disabled="listPage === 0 || pageChanging" @click="changeListPage(-1)">上一页</button>
    <span>第 {{ listPage + 1 }} 页 · 每页最多 50 条</span>
    <button :disabled="activities.length < 50 || pageChanging" @click="changeListPage(1)">下一页</button>
  </nav>
  <header class="nav"><div class="nav-left"><i class="brand-square">L</i> LAST 商家中心</div><div class="nav-right"><RouterLink class="nav-link" to="/dashboard">返回首页</RouterLink><span>{{ store.user?.username }}</span><button class="text-button" @click="handleLogout">退出登录</button></div></header>
  <main class="workspace">
    <div class="workspace-banner"><div class="workspace-title"><span class="workspace-kicker">RELEASE / 03</span><h1>候补管理</h1><p>查看活动的候补队列、递补记录和处理状态。</p></div><div class="workspace-banner-side"><span>我的活动</span><strong>{{ activities.length }}</strong><button class="secondary" :disabled="!activityId || loadingEntries || loadingRecords" @click="refresh">刷新数据</button></div></div>
    <section class="management-card panel"><div class="section-head"><div><h2>选择活动</h2><p>查看自己活动的候补情况。</p></div></div><p v-if="activityError" class="error">{{ activityError }} <button class="text-button" @click="loadActivities">重试</button></p><div v-if="loadingActivities" class="empty">正在加载活动…</div><div v-else-if="!activities.length && !activityError" class="empty">暂无活动。<RouterLink to="/activities">前往活动管理</RouterLink></div><label v-else-if="activities.length" class="field activity-select"><span>活动</span><select v-model="activityId" @change="changeActivity"><option v-for="activity in activities" :key="activity.id" :value="String(activity.id)">#{{ activity.id }} · {{ activity.name }}</option></select></label></section>
    <template v-if="activityId">
      <section class="management-card panel"><div class="section-head heading"><div><h2>候补队列</h2><p>共 {{ entryTotal }} 条符合条件的记录。</p></div><label class="field filter"><span>候补状态</span><select v-model="status" @change="changeStatus"><option value="">全部状态</option><option v-for="(label, key) in statuses" :key="key" :value="key">{{ label }}</option></select></label></div><p v-if="entryError" class="error">{{ entryError }} <button class="text-button" @click="loadEntries">重试</button></p><div v-if="loadingEntries" class="empty">正在加载候补队列…</div><div v-else-if="!entries.length && !entryError" class="empty">当前没有符合条件的候补记录。</div><div v-else-if="entries.length" class="table-scroll"><table><thead><tr><th>排队位置</th><th>用户</th><th>候补状态</th><th>加入时间</th><th>获得资格时间</th><th>关联订单</th></tr></thead><tbody><tr v-for="entry in entries" :key="entry.id"><td>{{ entry.displayPosition != null ? `第 ${entry.displayPosition} 位` : '—' }}</td><td>{{ entry.username || `用户 #${entry.userId}` }}</td><td>{{ statuses[entry.status] || entry.status }}</td><td>{{ time(entry.joinedAt) }}</td><td>{{ time(entry.offeredAt) }}</td><td>{{ entry.orderId ? `#${entry.orderId}` : '—' }}</td></tr></tbody></table></div><div v-if="entryTotal" class="pagination"><span>第 {{ entryPage + 1 }} / {{ Math.ceil(entryTotal / size) }} 页</span><div><button class="secondary" :disabled="entryPage === 0 || loadingEntries" @click="changeEntryPage(-1)">上一页</button> <button class="secondary" :disabled="(entryPage + 1) * size >= entryTotal || loadingEntries" @click="changeEntryPage(1)">下一页</button></div></div></section>
      <section class="management-card panel"><div class="section-head"><div><h2>递补记录</h2><p>查看名额释放后的递补或库存回补处理情况。</p></div><span class="list-count">{{ recordTotal }} 条</span></div><p v-if="recordError" class="error">{{ recordError }} <button class="text-button" @click="loadRecords">重试</button></p><div v-if="loadingRecords" class="empty">正在加载递补记录…</div><div v-else-if="!records.length && !recordError" class="empty">当前活动暂无递补记录。</div><div v-else id="record-list" class="record-list"><article v-for="record in (recordsExpanded ? records : records.slice(0, 1))" :key="record.taskId" class="record"><div class="record-title"><strong>任务 #{{ record.taskId }}</strong><span class="badge">{{ record.taskStatus || '未知' }}</span></div><div class="record-grid"><div><span>原用户</span><strong>{{ record.fromUsername || `用户 #${record.fromUserId}` }}</strong></div><div><span>原订单</span><strong>{{ record.sourceOrderNo || `#${record.sourceOrderId}` }}</strong></div><div><span>释放原因</span><strong>{{ record.releaseReason || '未知' }}</strong></div><div><span>递补用户</span><strong>{{ record.toUserId ? (record.toUsername || `用户 #${record.toUserId}`) : '无候补用户' }}</strong></div><div><span>递补订单</span><strong>{{ record.targetOrderId ? `#${record.targetOrderId}` : '—' }}</strong></div><div><span>创建时间</span><strong>{{ time(record.createdAt) }}</strong></div><div><span>最近更新</span><strong>{{ time(record.updatedAt) }}</strong></div></div><p v-if="!record.toUserId" class="note">该次没有递补用户，请结合处理状态确认库存回补进度。</p></article></div><button v-if="recordTotal > 1 && !loadingRecords && !recordError" class="secondary record-toggle" type="button" :aria-expanded="recordsExpanded" aria-controls="record-list" @click="toggleRecords">{{ recordsExpanded ? '收起记录' : '展开更多记录' }}</button><div v-if="recordsExpanded && recordTotal" class="pagination"><span>第 {{ recordPage + 1 }} / {{ Math.ceil(recordTotal / size) }} 页</span><div><button class="secondary" :disabled="recordPage === 0 || loadingRecords" @click="changeRecordPage(-1)">上一页</button> <button class="secondary" :disabled="(recordPage + 1) * size >= recordTotal || loadingRecords" @click="changeRecordPage(1)">下一页</button></div></div></section>
    </template>
  </main>
</template>

<style scoped>
.record-toggle { display: flex; align-items: center; justify-content: center; gap: 8px; width: 100%; min-height: 44px; margin-top: 14px; border: 1px solid #dce3ed; border-radius: 10px; background: #f7f9fc; color: #405674; font: inherit; font-size: 14px; font-weight: 700; cursor: pointer; transition: background .2s, border-color .2s, color .2s; }
.record-toggle::after { content: ''; width: 7px; height: 7px; border-right: 2px solid currentColor; border-bottom: 2px solid currentColor; transform: rotate(45deg) translateY(-2px); transition: transform .2s; }
.record-toggle[aria-expanded="true"]::after { transform: rotate(225deg) translate(-2px, -2px); }
.record-toggle:hover { border-color: #aebed3; background: #edf2f8; color: #293f60; }
.record-toggle:focus-visible { outline: 3px solid rgba(64, 86, 116, .3); outline-offset: 2px; }
.panel { margin-top: 22px; }.activity-select { max-width: 520px; }.filter { min-width: 180px; }.heading { gap: 20px; align-items: end; }.table-scroll { overflow-x: auto; }table { width: 100%; min-width: 800px; border-collapse: collapse; }th, td { padding: 15px 12px; border-bottom: 1px solid #e6eaf0; text-align: left; white-space: nowrap; color: #53657a; font-size: 14px; }th { color: #7a8798; font-size: 13px; }.record-list { display: grid; gap: 12px; }.record { padding: 18px; border: 1px solid #e1e6ed; border-radius: 12px; background: #fafbfd; }.record-title { display: flex; justify-content: space-between; gap: 12px; }.record-grid { display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); gap: 16px; margin-top: 18px; }.record-grid span, .record-grid strong { display: block; overflow-wrap: anywhere; }.record-grid span { margin-bottom: 6px; color: #8a97a8; font-size: 12px; }.record-grid strong { color: #354760; font-size: 13px; }.note { color: #7c899a; font-size: 12px; }.pagination { display: flex; justify-content: space-between; gap: 12px; align-items: center; margin-top: 18px; color: #7a8798; font-size: 13px; }@media (max-width: 720px) { .heading { align-items: stretch; flex-direction: column; }.record-grid { grid-template-columns: repeat(2, minmax(0, 1fr)); } }@media (max-width: 420px) { .record-grid { grid-template-columns: 1fr; }.pagination { align-items: flex-start; flex-direction: column; } }
</style>
