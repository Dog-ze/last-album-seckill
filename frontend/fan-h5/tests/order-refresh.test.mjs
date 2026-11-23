import test from 'node:test'
import assert from 'node:assert/strict'
import { readFile } from 'node:fs/promises'
import { ref, computed } from 'vue'
const page = await readFile(new URL('../src/views/order/OrderListView.vue', import.meta.url), 'utf8')
const script = page.match(/<script setup>([\s\S]*?)<\/script>/)[1]
  .replace(/^import[\s\S]*?from ['"][^'"]+['"]\s*\r?\n/gm, '')
function setup(getMyOrders) {
  let unmount
  const deps = { ref, computed, useRoute: () => ({ query: {} }),
    onMounted: () => {}, onBeforeUnmount: fn => { unmount = fn }, getMyOrders,
    payOrder: async () => ({ data: { id: 1, status: 'PAID' } }),
    window: { clearInterval() {} }, document: { removeEventListener() {} } }
  const api = new Function(...Object.keys(deps), `${script}; return {
    loadOrders, orders, loading, loadError, hasLoadedOrders, payingOrderId, submitPay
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
