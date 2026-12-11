import test from 'node:test'
import assert from 'node:assert/strict'
import { readFile } from 'node:fs/promises'
import { ref, computed, nextTick } from 'vue'
import { canRefundOrder } from '../src/utils/order-action.js'
const page = await readFile(new URL('../src/views/order/OrderListView.vue', import.meta.url), 'utf8')
const script = page.match(/<script setup>([\s\S]*?)<\/script>/)[1]
  .replace(/^import[\s\S]*?from ['"][^'"]+['"]\s*\r?\n/gm, '')
function setup(getMyOrders, refundOrder, getOrderUnreadCounts = async () => ({ data: {} })) {
  let unmount
  const deps = { ref, computed, nextTick, watch: () => {}, ORDER_PAGE_SIZE: 50,
    useRoute: () => ({ query: {} }),
    onMounted: () => {}, onBeforeUnmount: fn => { unmount = fn }, getMyOrders, refundOrder, canRefundOrder,
    getOrderUnreadCounts, payOrder: async () => ({ data: { id: 1, status: 'PAID' } }),
    window: { clearInterval() {}, scrollTo() {} }, document: { removeEventListener() {} } }
  const api = new Function(...Object.keys(deps), `${script}; return {
    loadOrders, orders, loading, loadError, hasLoadedOrders, payingOrderId, submitPay,
    changeOrderPage, listPage, hasNextPage, loadUnreadCounts, unreadByOrder,
    openRefundDialog, submitRefund, refundReason, refundSuccessMessage, selectedRefundOrder
  }`)(...Object.values(deps))
  return { ...api, unmount: () => unmount() }
}
function deferred() {
  let resolve
  const promise = new Promise(r => { resolve = r })
  return { promise, resolve }
}
test('failed first load remains distinguishable from an empty list and can retry', async () => {
  let fail = true
  const x = setup(async () => { if (fail) throw Error('offline'); return { data: [] } })
  await x.loadOrders()
  assert.equal(x.hasLoadedOrders.value, false)
  assert.equal(x.loadError.value, 'offline')
  fail = false
  await x.loadOrders()
  assert.equal(x.hasLoadedOrders.value, true)
  assert.equal(x.loadError.value, '')
})
test('overlapping background refresh is skipped', async () => {
  let calls = 0
  const d = deferred()
  const x = setup(() => { calls++; return d.promise })
  x.orders.value = [{ id: 1 }]
  const pending = x.loadOrders({ background: true })
  await x.loadOrders({ background: true })
  assert.equal(calls, 1)
  d.resolve({ data: [{ id: 2 }] })
  await pending
  assert.equal(x.orders.value[0].id, 2)
})
test('list response started before payment cannot overwrite paid order', async () => {
  const d = deferred()
  const x = setup(() => d.promise)
  x.orders.value = [{ id: 1, canPay: true, status: 'PENDING_PAYMENT' }]
  const pending = x.loadOrders({ background: true })
  await x.submitPay(x.orders.value[0])
  d.resolve({ data: [{ id: 1, status: 'PENDING_PAYMENT' }] })
  await pending
  assert.equal(x.orders.value[0].status, 'PAID')
})
test('late response after leaving page is ignored', async () => {
  const d = deferred()
  const x = setup(() => d.promise)
  const pending = x.loadOrders()
  x.unmount()
  d.resolve({ data: [{ id: 1 }] })
  await pending
  assert.deepEqual(x.orders.value, [])
})

test('failed background refresh retains the last successful orders', async () => {
  const x = setup(async () => { throw Error('offline') })
  x.orders.value = [{ id: 1, status: 'PAID' }]
  x.hasLoadedOrders.value = true
  x.loading.value = false
  await x.loadOrders({ background: true })
  assert.equal(x.orders.value[0].status, 'PAID')
  assert.equal(x.loadError.value, 'offline')
  assert.equal(x.loading.value, false)
})

test('an empty next page does not move the user off a full last page', async () => {
  const firstPage = Array.from({ length: 50 }, (_, index) => ({ id: index + 1 }))
  const x = setup(async (page) => ({ data: page === 0 ? firstPage : [] }))

  await x.loadOrders()
  assert.equal(x.hasNextPage.value, true)
  await x.changeOrderPage(1)

  assert.equal(x.listPage.value, 0)
  assert.deepEqual(x.orders.value, firstPage)
  assert.equal(x.hasNextPage.value, false)
})

test('only requests visible order ids and ignores the previous page response', async () => {
  const firstPage = Array.from({ length: 50 }, (_, index) => ({ id: index + 1 }))
  const firstUnread = deferred()
  const secondUnread = deferred()
  const calls = []
  const x = setup(async page => ({ data: page === 0 ? firstPage : [{ id: 51 }] }), undefined, ids => {
    calls.push(ids)
    return calls.length === 1 ? firstUnread.promise : secondUnread.promise
  })

  await x.loadOrders()
  await x.loadUnreadCounts()
  await x.changeOrderPage(1)
  assert.deepEqual(calls, [firstPage.map(order => order.id), [51]])

  secondUnread.resolve({ data: { 51: 1 } })
  await secondUnread.promise
  firstUnread.resolve({ data: { 1: 5 } })
  await firstUnread.promise
  assert.deepEqual(x.unreadByOrder.value, { 51: 1 })
})

test('refund submission updates the order once even if refreshing the list fails', async () => {
  const response = deferred()
  const refundRequest = { id: 21, orderId: 1, status: 'PENDING_MERCHANT' }
  const requests = []
  const x = setup(async () => { throw Error('offline') }, (orderId, reason) => {
    requests.push({ orderId, reason })
    return response.promise
  })
  const order = {
    id: 1, status: 'PAID', canRefund: true,
    saleStartTime: new Date(Date.now() - 60_000).toISOString(),
    refundDeadline: new Date(Date.now() + 60_000).toISOString(),
  }
  x.orders.value = [order]
  x.openRefundDialog(order)
  x.refundReason.value = '  changed my mind  '

  const pending = x.submitRefund()
  await x.submitRefund()
  response.resolve({ data: refundRequest })
  await pending

  assert.deepEqual(requests, [{ orderId: 1, reason: 'changed my mind' }])
  assert.equal(x.orders.value[0].status, 'PAID')
  assert.equal(x.orders.value[0].canRefund, false)
  assert.deepEqual(x.orders.value[0].refundRequest, refundRequest)
  assert.equal(x.refundSuccessMessage.value, '退款申请已提交')
  assert.equal(x.selectedRefundOrder.value, null)
  assert.equal(x.loadError.value, 'offline')
})
