import test from 'node:test'
import assert from 'node:assert/strict'
import { createSupportOrderLoader } from '../src/utils/support-order-loader.js'

test('switching conversations keeps the newest order when requests finish out of order', async () => {
  const pending = new Map()
  const loader = createSupportOrderLoader(id => new Promise(resolve => pending.set(id, resolve)))
  const first = loader.load(1)
  const second = loader.load(2)
  pending.get(2)({ data: { orderNo: 'B' } })
  await second
  pending.get(1)({ data: { orderNo: 'A' } })
  await first
  assert.equal(loader.order.value.orderNo, 'B')
  assert.equal(loader.loading.value, false)
})

test('failed order load displays error and retry replaces it', async () => {
  let attempts = 0
  const loader = createSupportOrderLoader(async () => {
    if (++attempts === 1) throw new Error('连接失败')
    return { data: { orderNo: 'OK' } }
  })
  await loader.load(5)
  assert.equal(loader.error.value, '连接失败')
  assert.equal(loader.order.value, null)
  await loader.load(5)
  assert.equal(loader.error.value, '')
  assert.equal(loader.order.value.orderNo, 'OK')
})
