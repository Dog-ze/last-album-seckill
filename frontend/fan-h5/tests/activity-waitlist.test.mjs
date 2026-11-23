import test from 'node:test'
import assert from 'node:assert/strict'
import { findLatestActivityWaitlist } from '../src/utils/activity-waitlist.js'
import { getActivityAction } from '../src/utils/activity-action.js'

test('候补记录只匹配当前活动并兼容字符串编号', () => {
  const result = findLatestActivityWaitlist([
    { id: 20, activityId: 7, status: 'WAITING' },
    { id: 19, activityId: 6, status: 'WAITING' },
  ], '6')
  assert.equal(result.id, 19)
})

test('接口按时间倒序返回时取最近记录，不使用过期历史记录', () => {
  const result = findLatestActivityWaitlist([
    { id: 22, activityId: 6, status: 'WAITING' },
    { id: 19, activityId: 6, status: 'CANCELLED' },
  ], 6)
  assert.equal(result.id, 22)
})

test('无记录返回空，异常响应不能被视为没有候补', () => {
  assert.equal(findLatestActivityWaitlist([{ activityId: 7 }], 6), null)
  assert.throws(() => findLatestActivityWaitlist(null, 6), /候补记录返回格式异常/)
})

test('候补状态加载中不能参加，失败时只允许重试', () => {
  for (const saleStatus of ['ON_SALE', 'SOLD_OUT']) {
    assert.equal(getActivityAction({ saleStatus, waitlistLoading: true }).enabled, false)
    assert.equal(getActivityAction({ saleStatus, waitlistError: '网络异常' }).type, 'WAITLIST_RETRY')
  }
})

test('等待候补时不能重复参加', () => {
  for (const saleStatus of ['ON_SALE', 'SOLD_OUT']) {
    const action = getActivityAction({ saleStatus, waitlistStatus: 'WAITING' })
    assert.equal(action.enabled, false)
    assert.equal(action.text, '已加入候补')
  }
})

test('已获得资格时仍可在活动结束后查看付款订单', () => {
  const action = getActivityAction({ saleStatus: 'ENDED', waitlistStatus: 'OFFERED' })
  assert.equal(action.type, 'ORDERS')
  assert.equal(action.enabled, true)
})

test('已付款不能再次参加', () => {
  assert.equal(getActivityAction({ saleStatus: 'ON_SALE', waitlistStatus: 'FULFILLED' }).enabled, false)
})

test('取消、超时、退款后按当前活动状态判断可用操作', () => {
  for (const waitlistStatus of ['CANCELLED', 'EXPIRED', 'REFUNDED']) {
    assert.equal(getActivityAction({ saleStatus: 'ON_SALE', waitlistStatus }).type, 'SECKILL')
    assert.equal(getActivityAction({ saleStatus: 'SOLD_OUT', waitlistStatus }).type, 'WAITLIST')
    assert.equal(getActivityAction({ saleStatus: 'ENDED', waitlistStatus }).enabled, false)
  }
})
