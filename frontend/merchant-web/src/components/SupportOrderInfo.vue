<script setup>
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { getSupportOrder } from '../api/support'
import { createSupportOrderLoader } from '../utils/support-order-loader'

const props = defineProps({ conversationId: { type: [Number, String], required: true } })
const { order, loading, error, load, dispose } = createSupportOrderLoader(getSupportOrder)
const expanded = ref(false)
const statusText = computed(() => ({ PENDING_PAYMENT: '待付款', PAID: '已付款', CLOSED: '已关闭', REFUNDED: '已退款' }[order.value?.status] || order.value?.status || '未知'))
function formatTime(value) { return value ? String(value).replace('T', ' ').slice(0, 19) : '—' }
function formatMoney(value) { return value != null && Number.isFinite(Number(value)) ? `¥${Number(value).toFixed(2)}` : '—' }
watch(() => props.conversationId, (id) => { expanded.value = false; if (id) load(id) }, { immediate: true })
onBeforeUnmount(dispose)
</script>

<template>
  <section class="support-order" aria-label="当前会话的订单信息">
    <button type="button" class="support-order-heading" :aria-expanded="expanded" :aria-label="`订单信息，${expanded ? '收起' : '展开'}${order ? `，${statusText}` : ''}`" @click="expanded = !expanded"><strong>订单信息</strong><span class="heading-actions"><span v-if="order" class="order-status">{{ statusText }}</span><span v-if="!expanded" class="chevron" aria-hidden="true">⌄</span></span></button>
    <div v-if="expanded" class="order-details">
    <p v-if="loading" class="order-state">正在加载订单信息…</p>
    <p v-else-if="error" class="order-error" role="alert">{{ error }} <button type="button" @click="load(conversationId)">重试</button></p>
    <template v-else-if="order">
      <div class="album-name"><strong>{{ order.albumName }}</strong><span>{{ order.artistName }}</span></div>
      <div class="order-grid">
        <div class="order-number"><span>订单号</span><strong>{{ order.orderNo }}</strong></div>
        <div><span>订单金额</span><strong>{{ formatMoney(order.totalAmount) }}</strong></div>
        <div><span>购买数量</span><strong>{{ order.quantity }} 件</strong></div>
        <div><span>创建时间</span><strong>{{ formatTime(order.createdAt) }}</strong></div>
        <div v-if="order.paidAt"><span>付款时间</span><strong>{{ formatTime(order.paidAt) }}</strong></div>
      </div>
    </template>
    </div>
    <button v-if="expanded" type="button" class="collapse-order" aria-label="收起订单信息" @click="expanded = false"><span class="chevron is-expanded" aria-hidden="true">⌄</span></button>
  </section>
</template>

<style scoped>
.support-order { flex-shrink: 0; padding: 0 20px; border-bottom: 1px solid #e6e9ee; background: #fff; }
.support-order-heading { display: flex; align-items: center; justify-content: space-between; width: 100%; min-height: 48px; gap: 12px; padding: 0; border: 0; color: #1e2430; background: transparent; text-align: left; font: inherit; font-size: 13px; cursor: pointer; }
.support-order-heading:focus-visible { outline: 3px solid rgba(229,102,92,.24); outline-offset: -3px; border-radius: 4px; }
.heading-actions { display: inline-flex; align-items: center; gap: 10px; }
.chevron { color: #667789; font-size: 19px; line-height: 1; transition: transform .15s ease; }
.chevron.is-expanded { transform: rotate(180deg); }
.collapse-order { display: flex; justify-content: flex-end; align-items: center; width: 100%; min-height: 32px; padding: 0; border: 0; background: transparent; cursor: pointer; }
.collapse-order:focus-visible { outline: 3px solid rgba(229,102,92,.24); outline-offset: -3px; border-radius: 4px; }
.order-details { max-height: 35vh; overflow-y: auto; padding-bottom: 14px; }
.order-status { padding: 5px 9px; border-radius: 999px; color: #40516e; background: #edf1f7; font-size: 12px; font-weight: 700; }
.album-name { display: flex; align-items: baseline; flex-wrap: wrap; gap: 6px 10px; margin-top: 10px; }
.album-name strong { color: #26374d; font-size: 14px; }
.album-name span { color: #788491; font-size: 12px; }
.order-grid { display: grid; grid-template-columns: repeat(4, minmax(0, 1fr)); gap: 10px 14px; margin-top: 12px; }
.order-grid div { min-width: 0; }
.order-grid span { display: block; margin-bottom: 4px; color: #667789; font-size: 11px; }
.order-grid strong { display: block; color: #40516e; font-size: 12px; font-weight: 700; line-height: 1.45; overflow-wrap: anywhere; }
.order-number { grid-column: span 2; }
.order-state { margin: 10px 0 0; color: #788491; font-size: 12px; }
.order-error { margin: 10px 0 0; color: #a53d37; font-size: 12px; }
.order-error button { margin-left: 6px; padding: 0; border: 0; color: #a53d37; background: transparent; font: inherit; font-weight: 700; text-decoration: underline; cursor: pointer; }
@media (max-width: 760px) { .support-order { padding: 0 16px; } .order-grid { grid-template-columns: repeat(2, minmax(0, 1fr)); } }
</style>
