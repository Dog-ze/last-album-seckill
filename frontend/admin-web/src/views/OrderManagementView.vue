<script setup>
import { computed, nextTick, onMounted, reactive, ref } from 'vue'
import AdminLayout from '../components/AdminLayout.vue'
import request from '../api/request'

const filters = reactive({ orderNo: '', username: '', status: '', merchantId: '', activityId: '' })
const appliedFilters = ref({ ...filters })
const orders = ref([])
const page = ref(0)
const size = 20
const total = ref(0)
const loading = ref(false)
const errorMessage = ref('')
const filterError = ref('')
const selectedOrder = ref(null)
const closeButton = ref(null)
let detailTrigger = null
let requestId = 0

const statusLabels = { PENDING_PAYMENT: '待付款', PAID: '已付款', CLOSED: '已关闭', REFUNDED: '已退款' }
const sourceLabels = { SECKILL: '抢购', WAITLIST: '候补' }
const totalPages = computed(() => Math.ceil(total.value / size))
function formatTime(value) { return value ? String(value).replace('T', ' ').replace(/\.\d+$/, '') : '—' }
function formatMoney(value) { return value != null && value !== '' && Number.isFinite(Number(value)) ? `¥${Number(value).toFixed(2)}` : '—' }
async function openDetails(order, event) { detailTrigger = event.currentTarget; selectedOrder.value = order; await nextTick(); closeButton.value?.focus() }
function closeDetails() { selectedOrder.value = null; nextTick(() => detailTrigger?.focus()) }

async function loadOrders() {
  const current = ++requestId
  loading.value = true
  errorMessage.value = ''
  const params = { page: page.value, size }
  for (const [key, value] of Object.entries(appliedFilters.value)) if (value) params[key] = value
  try {
    const response = await request.get('/admin/orders', { params })
    if (current !== requestId) return
    orders.value = response.data?.items || []
    total.value = response.data?.total || 0
  } catch (error) {
    if (current !== requestId) return
    orders.value = []
    total.value = 0
    errorMessage.value = error.message || '订单加载失败'
  } finally { if (current === requestId) loading.value = false }
}
async function searchOrders() {
  filterError.value = ''
  const merchantId = filters.merchantId.trim()
  const activityId = filters.activityId.trim()
  for (const [label, value] of [['商家编号', merchantId], ['活动编号', activityId]]) {
    if (value && (!/^[1-9]\d*$/.test(value) || BigInt(value) > 9223372036854775807n)) {
      filterError.value = `${label}必须是有效的正整数`
      return
    }
  }
  appliedFilters.value = { orderNo: filters.orderNo.trim(), username: filters.username.trim(), status: filters.status, merchantId, activityId }
  page.value = 0
  await loadOrders()
}
async function resetFilters() { Object.assign(filters, { orderNo: '', username: '', status: '', merchantId: '', activityId: '' }); await searchOrders() }
async function changePage(delta) {
  const next = page.value + delta
  if (loading.value || next < 0 || next * size >= total.value) return
  page.value = next
  await loadOrders()
}
onMounted(searchOrders)
</script>

<template>
  <AdminLayout><main class="content">
    <div class="page-title"><div><h1>订单管理</h1><p>查看平台订单，可按订单号、用户、商家、活动或状态筛选。</p></div></div>
    <section class="card panel">
      <div class="section-title"><div><h2>筛选订单</h2><p>订单号和用户名需要填写完整内容。</p></div></div>
      <form class="filters" @submit.prevent="searchOrders">
        <label><span>订单号</span><input v-model="filters.orderNo" type="text" placeholder="请输入完整订单号"></label>
        <label><span>用户名</span><input v-model="filters.username" type="text" placeholder="请输入完整用户名"></label>
        <label><span>商家编号</span><input v-model="filters.merchantId" type="text" inputmode="numeric" placeholder="留空查看全部"></label>
        <label><span>活动编号</span><input v-model="filters.activityId" type="text" inputmode="numeric" placeholder="留空查看全部"></label>
        <label><span>订单状态</span><select v-model="filters.status"><option value="">全部状态</option><option v-for="(label, value) in statusLabels" :key="value" :value="value">{{ label }}</option></select></label>
        <div class="actions"><button class="primary" type="submit" :disabled="loading">查询</button><button class="secondary" type="button" :disabled="loading" @click="resetFilters">重置</button></div>
      </form>
      <p v-if="filterError" class="error" role="alert">{{ filterError }}</p>
    </section>
    <section class="card panel">
      <div class="section-title"><div><h2>订单列表</h2><p>共 {{ total }} 条订单。</p></div><button class="refresh-button" type="button" :disabled="loading" @click="loadOrders"><span class="refresh-icon" aria-hidden="true">↻</span>{{ loading ? '刷新中…' : '刷新订单' }}</button></div>
      <p v-if="errorMessage" class="error" role="alert">{{ errorMessage }} <button class="text-button" type="button" @click="loadOrders">重试</button></p>
      <div v-if="loading" class="empty-state">正在加载订单…</div>
      <div v-else-if="!orders.length && !errorMessage" class="empty-state">暂无符合条件的订单。</div>
      <div v-else-if="orders.length" class="table-scroll"><table>
        <thead><tr><th>订单号</th><th>用户</th><th>商家</th><th>活动编号</th><th>订单金额</th><th>数量</th><th>订单状态</th><th>订单来源</th><th>创建时间</th><th>操作</th></tr></thead>
        <tbody><tr v-for="order in orders" :key="order.id"><td>{{ order.orderNo }}</td><td>{{ order.username || '未知用户' }} <span class="id-text">#{{ order.userId }}</span></td><td>{{ order.merchantName || '未知商家' }} <span class="id-text">#{{ order.merchantId }}</span></td><td>#{{ order.activityId }}</td><td class="amount">{{ formatMoney(order.totalAmount) }}</td><td>{{ order.quantity }} 件</td><td><span class="status" :class="{ paid: order.status === 'PAID', closed: order.status === 'CLOSED', refunded: order.status === 'REFUNDED' }">{{ statusLabels[order.status] || order.status || '未知' }}</span></td><td>{{ sourceLabels[order.source] || order.source || '—' }}</td><td>{{ formatTime(order.createdAt) }}</td><td><button class="detail-button" type="button" @click="openDetails(order, $event)">查看详情</button></td></tr></tbody>
      </table></div>
      <div v-if="total" class="pagination"><span>第 {{ page + 1 }} / {{ totalPages }} 页</span><div class="actions"><button class="secondary" type="button" :disabled="page === 0 || loading" @click="changePage(-1)">上一页</button><button class="secondary" type="button" :disabled="(page + 1) * size >= total || loading" @click="changePage(1)">下一页</button></div></div>
    </section>
    <Teleport to="body"><div v-if="selectedOrder" class="dialog-mask" @click.self="closeDetails" @keydown.esc="closeDetails"><section class="dialog" role="dialog" aria-modal="true" aria-labelledby="order-detail-title">
      <header class="dialog-header"><div><h2 id="order-detail-title">订单详情</h2><p>{{ selectedOrder.orderNo }}</p></div><button ref="closeButton" class="close-button" type="button" aria-label="关闭订单详情" @click="closeDetails">×</button></header>
      <div class="dialog-body"><div class="detail-grid">
        <div class="detail-item"><span>订单状态</span><strong>{{ statusLabels[selectedOrder.status] || selectedOrder.status || '未知' }}</strong></div>
        <div class="detail-item"><span>订单来源</span><strong>{{ sourceLabels[selectedOrder.source] || selectedOrder.source || '—' }}</strong></div>
        <div class="detail-item"><span>用户名</span><strong>{{ selectedOrder.username || '未知用户' }} #{{ selectedOrder.userId }}</strong></div>
        <div class="detail-item"><span>商家</span><strong>{{ selectedOrder.merchantName || '未知商家' }} #{{ selectedOrder.merchantId }}</strong></div>
        <div class="detail-item"><span>活动编号</span><strong>#{{ selectedOrder.activityId }}</strong></div>
        <div class="detail-item"><span>专辑编号</span><strong>#{{ selectedOrder.albumId }}</strong></div>
        <div class="detail-item"><span>商品单价</span><strong>{{ formatMoney(selectedOrder.unitPrice) }}</strong></div>
        <div class="detail-item"><span>购买数量</span><strong>{{ selectedOrder.quantity }} 件</strong></div>
        <div class="detail-item"><span>订单金额</span><strong class="amount">{{ formatMoney(selectedOrder.totalAmount) }}</strong></div>
        <div class="detail-item"><span>创建时间</span><strong>{{ formatTime(selectedOrder.createdAt) }}</strong></div>
        <div class="detail-item"><span>付款截止时间</span><strong>{{ formatTime(selectedOrder.paymentDeadline) }}</strong></div>
        <div class="detail-item"><span>付款时间</span><strong>{{ formatTime(selectedOrder.paidAt) }}</strong></div>
        <div v-if="selectedOrder.status === 'CLOSED'" class="detail-item"><span>关闭时间</span><strong>{{ formatTime(selectedOrder.closedAt) }}</strong></div>
        <div v-if="selectedOrder.status === 'CLOSED'" class="detail-item detail-wide"><span>关闭原因</span><strong>{{ selectedOrder.closeReason || '—' }}</strong></div>
        <div v-if="selectedOrder.status === 'REFUNDED'" class="detail-item"><span>退款时间</span><strong>{{ formatTime(selectedOrder.refundedAt) }}</strong></div>
        <div v-if="selectedOrder.status === 'REFUNDED'" class="detail-item detail-wide"><span>退款原因</span><strong>{{ selectedOrder.refundReason || '—' }}</strong></div>
      </div></div><footer class="dialog-footer"><button class="dialog-close-action" type="button" @click="closeDetails">关闭</button></footer>
    </section></div></Teleport>
  </main></AdminLayout>
</template>

<style scoped>
.panel { margin-top: 22px; }
.section-title { display: flex; justify-content: space-between; align-items: flex-start; gap: 16px; margin-bottom: 18px; }
.section-title h2 { margin: 0; }
.section-title p { color: #77859a; font-size: 13px; }
.refresh-button { display: inline-flex; align-items: center; justify-content: center; gap: 7px; min-height: 40px; padding: 0 15px; border: 1px solid #d6e0ec; border-radius: 10px; background: #f7f9fc; color: #405674; font: inherit; font-size: 13px; font-weight: 700; cursor: pointer; transition: background .2s, border-color .2s, color .2s; }
.refresh-button:hover:not(:disabled) { border-color: #aebed3; background: #edf2f8; color: #293f60; }
.refresh-button:focus-visible { outline: 3px solid rgba(64, 86, 116, .3); outline-offset: 2px; }
.refresh-button:disabled { opacity: .6; cursor: wait; }
.refresh-icon { font-size: 18px; line-height: 1; }
.filters { display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)) auto; align-items: end; gap: 14px; }
.filters label { display: grid; gap: 7px; color: #65748a; font-size: 13px; }
.filters input, .filters select { box-sizing: border-box; width: 100%; min-height: 42px; padding: 0 12px; border: 1px solid #dce2ea; border-radius: 8px; background: #fff; font: inherit; }
.actions { display: flex; gap: 8px; }
.empty-state { padding: 30px 12px; color: #8b97a7; text-align: center; }
.table-scroll { overflow-x: auto; }
table { width: 100%; min-width: 1100px; border-collapse: collapse; }
th, td { padding: 14px 12px; border-bottom: 1px solid #e8edf3; color: #52637a; font-size: 13px; text-align: left; white-space: nowrap; }
th { color: #77859a; font-weight: 600; }
.id-text { color: #98a4b3; }
.amount { color: #d45c55; font-weight: 700; }
.status { display: inline-block; padding: 5px 9px; border-radius: 999px; background: #fff2dc; color: #9c6719; font-size: 12px; }
.status.paid { background: #e4f4e9; color: #287b4f; }
.status.closed { background: #edf1f5; color: #67778a; }
.status.refunded { background: #fcebe8; color: #b7544b; }
.detail-button { padding: 7px 11px; border: 1px solid #d6e0ec; border-radius: 8px; background: #f7f9fc; color: #405674; font: inherit; font-weight: 600; cursor: pointer; }
.detail-button:hover { border-color: #aebed3; background: #edf2f8; }
.dialog-mask { position: fixed; inset: 0; z-index: 1000; display: flex; align-items: center; justify-content: center; padding: 20px; background: rgba(20, 32, 48, .45); }
.dialog { display: flex; flex-direction: column; width: min(680px, 100%); max-height: min(80vh, 760px); overflow: hidden; border-radius: 16px; background: #fff; box-shadow: 0 20px 60px rgba(20, 32, 48, .2); }
.dialog-header { display: flex; justify-content: space-between; align-items: flex-start; gap: 16px; padding: 22px 24px; border-bottom: 1px solid #e8edf3; }
.dialog-header h2 { margin: 0; color: #26374d; font-size: 20px; }
.dialog-header p { margin: 8px 0 0; color: #77859a; font-size: 13px; overflow-wrap: anywhere; }
.close-button { width: 34px; height: 34px; padding: 0; border: 0; border-radius: 8px; background: #f2f5f9; color: #65748a; font-size: 24px; line-height: 1; cursor: pointer; }
.close-button:hover { background: #e8edf4; }
.dialog-body { overflow-y: auto; padding: 24px; }
.detail-grid { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 20px; }
.detail-item { min-width: 0; }
.detail-item span, .detail-item strong { display: block; }
.detail-item span { margin-bottom: 7px; color: #8b99aa; font-size: 12px; }
.detail-item strong { color: #40516e; font-size: 14px; font-weight: 600; line-height: 1.5; overflow-wrap: anywhere; white-space: pre-wrap; }
.detail-item strong.amount { color: #d45c55; }
.detail-wide { grid-column: 1 / -1; }
.dialog-footer { display: flex; justify-content: flex-end; padding: 16px 24px; border-top: 1px solid #e8edf3; }
.dialog-close-action { min-width: 88px; min-height: 40px; padding: 0 20px; border: 1px solid #d6e0ec; border-radius: 10px; background: #f7f9fc; color: #405674; font: inherit; font-size: 14px; font-weight: 700; cursor: pointer; transition: background .2s, border-color .2s, color .2s; }
.dialog-close-action:hover { border-color: #aebed3; background: #edf2f8; color: #293f60; }
.dialog-close-action:focus-visible { outline: 3px solid rgba(64, 86, 116, .3); outline-offset: 2px; }
.pagination { display: flex; justify-content: space-between; align-items: center; gap: 12px; margin-top: 18px; color: #7e8b9c; font-size: 13px; }
@media (max-width: 900px) { .filters { grid-template-columns: repeat(2, minmax(0, 1fr)); } }
@media (max-width: 520px) { .filters, .detail-grid { grid-template-columns: 1fr; } .section-title, .pagination { align-items: flex-start; flex-direction: column; } .dialog-mask { padding: 12px; } .dialog-header, .dialog-body { padding: 18px; } .dialog-footer { padding: 14px 18px; } }
</style>
