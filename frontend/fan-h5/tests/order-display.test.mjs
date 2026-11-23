import assert from 'node:assert/strict'
import test from 'node:test'
import {
  getOrderStatusText,
  getPaymentCountdownText,
} from '../src/utils/order.js'

test('pending order before deadline shows remaining payment time', () => {
  const now = new Date('2026-11-04T10:00:00').getTime()
  const order = {
    status: 'PENDING_PAYMENT',
    paymentDeadline: '2026-11-04T10:14:05',
    paymentExpired: false,
  }

  assert.equal(getOrderStatusText(order), '待付款')
  assert.equal(getPaymentCountdownText(order, now), '14:05')
})

test('expired pending order tells the fan that payment has timed out', () => {
  const now = new Date('2026-11-04T10:15:00').getTime()
  const order = {
    status: 'PENDING_PAYMENT',
    paymentDeadline: '2026-11-04T10:14:59',
    paymentExpired: true,
  }

  assert.equal(getOrderStatusText(order), '付款已超时')
  assert.equal(getPaymentCountdownText(order, now), '付款已超时')
})

test('paid order has completed payment state without a countdown', () => {
  const order = {
    status: 'PAID',
    paymentDeadline: '2026-11-04T10:14:59',
    paymentExpired: false,
  }

  assert.equal(getOrderStatusText(order), '已付款')
  assert.equal(getPaymentCountdownText(order, Date.now()), '付款完成')
})
