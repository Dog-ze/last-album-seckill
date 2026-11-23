import assert from 'node:assert/strict'
import { readFile } from 'node:fs/promises'
import test from 'node:test'
import { canCancelOrder } from '../src/utils/order-action.js'

test('only an unexpired pending order can be cancelled', () => {
  assert.equal(canCancelOrder({
    status: 'PENDING_PAYMENT',
    canPay: true,
    paymentExpired: false,
  }), true)

  assert.equal(canCancelOrder({
    status: 'PAID',
    canPay: false,
    paymentExpired: false,
  }), false)

  assert.equal(canCancelOrder({
    status: 'PENDING_PAYMENT',
    canPay: false,
    paymentExpired: true,
  }), false)
})

test('cancel and payment buttons share the same size in the order card', async () => {
  const orderPage = await readFile(new URL('../src/views/order/OrderListView.vue', import.meta.url), 'utf8')

  assert.match(orderPage, /\.order-action-row button \{ flex: 1; min-height: 42px; height: 42px; margin-top: 12px; \}/)
  assert.match(orderPage, /\.secondary-button \{[^}]*border-radius: 10px;[^}]*font-weight: 700;/)
})
