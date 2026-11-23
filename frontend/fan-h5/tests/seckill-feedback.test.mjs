import assert from 'node:assert/strict'
import test from 'node:test'
import {
  buildSeckillFeedback,
  buildSeckillResultFeedback,
} from '../src/utils/seckill.js'

test('successful seckill response enters order-creating state and preserves request id', () => {
  const feedback = buildSeckillFeedback({
    result: 'SUCCESS',
    requestId: 'request-123',
    message: '抢购请求已提交，正在创建订单',
  })

  assert.deepEqual(feedback, {
    state: 'PROCESSING',
    requestId: 'request-123',
    orderId: null,
    message: '抢购请求已提交，正在创建订单',
  })
})

test('sold-out seckill response gives the fan a clear stock message', () => {
  const feedback = buildSeckillFeedback({
    result: 'SOLD_OUT',
    requestId: null,
    message: '',
  })

  assert.deepEqual(feedback, {
    state: 'SOLD_OUT',
    requestId: '',
    orderId: null,
    message: '很抱歉，当前库存不足。',
  })
})

test('processing result keeps polling state and request id', () => {
  const feedback = buildSeckillResultFeedback({
    requestId: 'request-123',
    activityId: 2,
    status: 'PROCESSING',
    orderId: null,
    message: '订单正在生成，请稍后刷新',
  })

  assert.deepEqual(feedback, {
    state: 'PROCESSING',
    requestId: 'request-123',
    orderId: null,
    message: '订单正在生成，请稍后刷新',
  })
})

test('successful order result displays order id and payment reminder', () => {
  const feedback = buildSeckillResultFeedback({
    requestId: 'request-123',
    activityId: 2,
    status: 'SUCCESS',
    orderId: 88,
    message: '订单创建成功，请在 15 分钟内完成付款',
  })

  assert.deepEqual(feedback, {
    state: 'SUCCESS',
    requestId: 'request-123',
    orderId: 88,
    message: '订单创建成功，请在 15 分钟内完成付款',
  })
})

test('failed order result displays the backend failure reason', () => {
  const feedback = buildSeckillResultFeedback({
    requestId: 'request-123',
    activityId: 2,
    status: 'FAILED',
    orderId: null,
    message: '库存补偿失败，请联系管理员',
  })

  assert.deepEqual(feedback, {
    state: 'FAILED',
    requestId: 'request-123',
    orderId: null,
    message: '库存补偿失败，请联系管理员',
  })
})
