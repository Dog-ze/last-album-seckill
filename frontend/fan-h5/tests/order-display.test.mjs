import assert from 'node:assert/strict'
import test from 'node:test'
import {
  getOrderStatusText,
  getPaymentCountdownText,
  isRefundRejected,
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

test('only paid orders with a refund under review show waiting for refund', () => {
  for (const status of ['PENDING_MERCHANT', 'PLATFORM_REVIEW']) {
    const order = { status: 'PAID', refundRequest: { status } }
    assert.equal(getOrderStatusText(order), '等待退款')
    assert.equal(getPaymentCountdownText(order, Date.now()), '等待退款')
  }

  const rejected = { status: 'PAID', refundRequest: { status: 'MERCHANT_REJECTED' } }
  assert.equal(getOrderStatusText(rejected), '拒绝退款')
  assert.equal(getPaymentCountdownText(rejected, Date.now()), '拒绝退款')

  const refunded = { status: 'REFUNDED', refundRequest: { status: 'REFUNDED' } }
  assert.equal(getOrderStatusText(refunded), '已退款')
  assert.equal(getPaymentCountdownText(refunded, Date.now()), '已退款')
})

test('platform rejection shows the refund outcome while keeping the paid order label', () => {
  const order = {
    status: 'PAID',
    refundRequest: { status: 'PLATFORM_REJECTED', decisionReason: '申请材料不足' },
  }
  assert.equal(isRefundRejected(order), true)
  assert.equal(getOrderStatusText(order), '已付款')
  assert.equal(getPaymentCountdownText(order, Date.now()), '平台已拒绝退款')
})
