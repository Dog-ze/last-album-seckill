import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
import test from 'node:test'
import { canRefundOrder } from '../src/utils/order-action.js'

const order = {
  status: 'PAID',
  canRefund: true,
  saleStartTime: '2026-11-08T15:00:00',
  refundDeadline: '2026-11-08T15:55:00',
}

test('paid order can be refunded from sale start until the refund deadline', () => {
  assert.equal(canRefundOrder(order, new Date('2026-11-08T15:00:00').getTime()), true)
  assert.equal(canRefundOrder(order, new Date('2026-11-08T15:54:59').getTime()), true)
  assert.equal(canRefundOrder(order, new Date('2026-11-08T15:55:00').getTime()), false)
  assert.equal(canRefundOrder(order, new Date('2026-11-08T14:59:59').getTime()), false)
})

test('refund flow provides a modal with a required reason input', () => {
  const source = readFileSync(
    new URL('../src/views/order/OrderListView.vue', import.meta.url),
    'utf8',
  )

  assert.match(source, /role="dialog"/)
  assert.match(source, /v-model="refundReason"/)
  assert.match(source, /required/)
  assert.match(source, /refundOrder\(order\.id, reason\)/)
  assert.match(source, /refundRequest: response\.data/)
  assert.match(source, /PENDING_MERCHANT: '待商家审核'/)
  const api = readFileSync(
    new URL('../src/api/order.js', import.meta.url),
    'utf8',
  )
  assert.match(api, /request\.post\(`\/fan\/orders\/\$\{orderId\}\/refund-requests`/)
})
