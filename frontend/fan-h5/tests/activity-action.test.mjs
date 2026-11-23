import assert from 'node:assert/strict'
import test from 'node:test'

import { getActivityAction } from '../src/utils/activity-action.js'

test('sold-out activity enables joining the waitlist exactly until it is joined', () => {
  assert.deepEqual(getActivityAction({ saleStatus: 'SOLD_OUT' }), {
    type: 'WAITLIST',
    enabled: true,
    text: '加入候补',
  })
  assert.deepEqual(getActivityAction({
    saleStatus: 'SOLD_OUT',
    joiningWaitlist: true,
  }), {
    type: null,
    enabled: false,
    text: '正在加入候补…',
  })
  assert.deepEqual(getActivityAction({
    saleStatus: 'SOLD_OUT',
    waitlistJoined: true,
  }), {
    type: null,
    enabled: false,
    text: '已加入候补',
  })
})

test('on-sale activity keeps seckill available while ended activity stays disabled', () => {
  assert.deepEqual(getActivityAction({ saleStatus: 'ON_SALE' }), {
    type: 'SECKILL',
    enabled: true,
    text: '立即抢购',
  })
  assert.deepEqual(getActivityAction({ saleStatus: 'ENDED' }), {
    type: null,
    enabled: false,
    text: '本场活动已结束',
  })
})
