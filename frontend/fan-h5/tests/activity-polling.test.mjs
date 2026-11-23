import test from 'node:test'
import assert from 'node:assert/strict'
import { readFile } from 'node:fs/promises'
import { ref, computed } from 'vue'
import { getActivityAction } from '../src/utils/activity-action.js'
import { findLatestActivityWaitlist } from '../src/utils/activity-waitlist.js'
import { buildSeckillFeedback, buildSeckillResultFeedback } from '../src/utils/seckill.js'

const page = await readFile(new URL('../src/views/activity/ActivityView.vue', import.meta.url), 'utf8')
const script = page.match(/<script setup>([\s\S]*?)<\/script>/)[1]
  .replace(/^import[\s\S]*?from ['"][^'"]+['"]\s*\r?\n/gm, '')

async function fireNextTimer(x) {
  const [id, callback] = [...x.timers.entries()][0]
  x.timers.delete(id)
  await callback()
}

test('a transient result-query error retries the original request and reaches success', async () => {
  let calls = 0
  const queried = []
  const x = setup({ result: async id => {
    queried.push(id)
    if (++calls === 1) throw new Error('offline')
    return { data: { status: 'SUCCESS', orderId: 123 } }
  } })
  x.api.seckillState.value = 'PROCESSING'
  await x.api.pollSeckillResult()
  assert.equal(x.timers.size, 1)
  assert.equal(x.api.seckillRequestId.value, 'old')
  assert.equal(x.api.showOrdersLink.value, true)
  await fireNextTimer(x)
  assert.deepEqual(queried, ['old', 'old'])
  assert.equal(x.api.seckillState.value, 'SUCCESS')
  assert.equal(x.api.errorMessage.value, '')
  assert.equal(x.timers.size, 0)
})

test('exhausted retries expose manual query without allowing a duplicate purchase', async () => {
  let offline = true
  const x = setup({ result: async () => {
    if (offline) throw new Error('offline')
    return { data: { status: 'SUCCESS', orderId: 123 } }
  } })
  x.api.seckillState.value = 'PROCESSING'
  await x.api.pollSeckillResult()
  for (let n = 0; n < 3; n++) await fireNextTimer(x)
  assert.equal(x.counts().resultCalls, 4)
  assert.equal(x.timers.size, 0)
  assert.equal(x.api.canRetryResult.value, true)
  assert.equal(x.api.activityAction.value.enabled, false)
  assert.equal(x.api.seckillRequestId.value, 'old')
  offline = false
  await x.api.startResultPolling()
  assert.equal(x.api.seckillState.value, 'SUCCESS')
  assert.equal(x.api.canRetryResult.value, false)
})

test('authorization failures do not schedule automatic or manual retries', async () => {
  for (const status of [401, 403]) {
    const x = setup({ result: async () => { throw Object.assign(new Error('denied'), { status }) } })
    x.api.seckillState.value = 'PROCESSING'
    await x.api.pollSeckillResult()
    assert.equal(x.timers.size, 0)
    assert.equal(x.api.canRetryResult.value, false)
    assert.equal(x.api.showOrdersLink.value, true)
  }
})

test('temporary server errors retry while a 404 offers manual recovery only', async () => {
  for (const status of [503, 404]) {
    const x = setup({ result: async () => { throw Object.assign(new Error('failed'), { status }) } })
    await x.api.pollSeckillResult()
    assert.equal(x.timers.size, status === 503 ? 1 : 0)
    assert.equal(x.api.canRetryResult.value, status === 404)
  }
})

test('unmount cancels a retry and an already queued callback cannot query again', async () => {
  const x = setup({ result: async () => { throw new Error('offline') } })
  await x.api.pollSeckillResult()
  const callback = [...x.timers.values()][0]
  x.unmount()
  await callback()
  assert.equal(x.counts().resultCalls, 1)
  assert.equal(x.timers.size, 0)
})

test('repeated manual query clicks cannot start overlapping result requests', async () => {
  const pending = deferred()
  const x = setup({ result: () => pending.promise })
  const first = x.api.startResultPolling()
  await x.api.startResultPolling()
  assert.equal(x.counts().resultCalls, 1)
  pending.resolve({ data: { status: 'SUCCESS', orderId: 123 } })
  await first
  assert.equal(x.api.resultQueryPending.value, false)
})

function deferred() {
  let resolve, reject
  const promise = new Promise((yes, no) => { resolve = yes; reject = no })
  return { promise, resolve, reject }
}

function setup({ result = async () => ({ data: { status: 'PROCESSING' } }), submit,
  waitlist = async () => ({ data: [] }) } = {}) {
  const timers = new Map()
  let timerId = 0, unmount, resultCalls = 0, statusCalls = 0
  const navigations = []
  const dependencies = {
    ref, computed, onMounted: () => {}, onBeforeUnmount: fn => { unmount = fn },
    useRoute: () => ({ params: { activityId: '6' } }),
    useRouter: () => ({ push: path => navigations.push(path) }),
    getMyWaitlist: waitlist, findLatestActivityWaitlist,
    getActivityStatus: async () => { statusCalls++; return { data: { saleStatus: 'ON_SALE' } } },
    getActivityDetail: async () => ({ data: { id: 6 } }),
    getSeckillResult: id => { resultCalls++; return result(id) },
    seckill: submit || (async () => ({ data: { result: 'SUCCESS', requestId: 'new' } })),
    joinWaitlist: async () => ({}), getActivityAction, buildSeckillFeedback, buildSeckillResultFeedback,
    window: {
      setTimeout: fn => { timers.set(++timerId, fn); return timerId },
      clearTimeout: id => timers.delete(id), clearInterval: () => {},
    },
  }
  const api = new Function(...Object.keys(dependencies), `${script}
    return { activity, activityStatus, seckillRequestId, seckillState, errorMessage,
      pollSeckillResult, startResultPolling, stopResultPolling, submitSeckill,
      loadActivity, handleActivityAction, activityAction, canRetryResult, resultQueryPending, showOrdersLink }`)(...Object.values(dependencies))
  api.activity.value = { id: 6 }
  api.activityStatus.value = { saleStatus: 'ON_SALE' }
  api.seckillRequestId.value = 'old'
  return { api, timers, navigations, unmount: () => unmount(), counts: () => ({ resultCalls, statusCalls }) }
}

test('离开页面后，晚返回的处理中结果不会重启轮询或改状态', async () => {
  const pending = deferred()
  const x = setup({ result: () => pending.promise })
  const request = x.api.pollSeckillResult()
  x.unmount()
  pending.resolve({ data: { status: 'PROCESSING' } })
  await request
  assert.equal(x.timers.size, 0)
  assert.equal(x.api.seckillState.value, 'IDLE')
})

test('停止查询后，晚返回的错误不显示在页面上', async () => {
  const pending = deferred()
  const x = setup({ result: () => pending.promise })
  const request = x.api.pollSeckillResult()
  x.api.stopResultPolling()
  pending.reject(new Error('old error'))
  await request
  assert.equal(x.api.errorMessage.value, '')
})

test('旧查询晚返回不会覆盖新一轮结果或取消其定时器', async () => {
  const old = deferred()
  const x = setup({ result: id => id === 'old' ? old.promise : Promise.resolve({ data: { status: 'PROCESSING' } }) })
  const previous = x.api.pollSeckillResult()
  x.api.stopResultPolling()
  x.api.seckillRequestId.value = 'new'
  await x.api.pollSeckillResult()
  old.resolve({ data: { status: 'SUCCESS', orderId: 123 } })
  await previous
  assert.equal(x.api.seckillState.value, 'PROCESSING')
  assert.equal(x.timers.size, 1)
  assert.equal(x.counts().statusCalls, 0)
})

test('正常处理中继续查询，退出后已排队的回调也不能查询', async () => {
  const x = setup()
  await x.api.pollSeckillResult()
  assert.equal(x.timers.size, 1)
  const callback = [...x.timers.values()][0]
  x.unmount()
  await callback()
  assert.equal(x.timers.size, 0)
  assert.equal(x.counts().resultCalls, 1)
})

test('正常成功后停止轮询并刷新库存', async () => {
  const x = setup({ result: async () => ({ data: { status: 'SUCCESS', orderId: 123 } }) })
  await x.api.pollSeckillResult()
  assert.equal(x.api.seckillState.value, 'SUCCESS')
  assert.equal(x.timers.size, 0)
  assert.equal(x.counts().statusCalls, 1)
})

test('抢购提交在退出后才成功，也不会启动结果查询', async () => {
  const pending = deferred()
  const x = setup({ submit: () => pending.promise })
  const request = x.api.submitSeckill()
  x.unmount()
  pending.resolve({ data: { result: 'SUCCESS', requestId: 'new' } })
  await request
  assert.equal(x.counts().resultCalls, 0)
  assert.equal(x.timers.size, 0)
})

test('重新进入活动页恢复正在候补状态，不受其他活动影响', async () => {
  const x = setup({ waitlist: async () => ({ data: [
    { id: 20, activityId: 7, status: 'OFFERED' },
    { id: 19, activityId: 6, status: 'WAITING' },
  ] }) })
  await x.api.loadActivity()
  assert.equal(x.api.activityAction.value.text, '已加入候补')
  assert.equal(x.api.activityAction.value.enabled, false)
})

test('候补查询返回前不允许抢购', async () => {
  const pending = deferred()
  const x = setup({ waitlist: () => pending.promise })
  const loading = x.api.loadActivity()
  await Promise.resolve()
  assert.equal(x.api.activityAction.value.enabled, false)
  pending.resolve({ data: [] })
  await loading
  assert.equal(x.api.activityAction.value.type, 'SECKILL')
})

test('候补查询失败后只能重试，重试成功恢复后台状态', async () => {
  let attempts = 0
  const x = setup({ waitlist: async () => {
    if (++attempts === 1) throw new Error('网络异常')
    return { data: [{ activityId: 6, status: 'WAITING' }] }
  } })
  await x.api.loadActivity()
  assert.equal(x.api.activityAction.value.type, 'WAITLIST_RETRY')
  await x.api.handleActivityAction()
  assert.equal(x.api.activityAction.value.text, '已加入候补')
})

test('获得资格恢复后可以前往订单页', async () => {
  const x = setup({ waitlist: async () => ({ data: [{ activityId: 6, status: 'OFFERED', orderId: 123 }] }) })
  await x.api.loadActivity()
  assert.equal(x.api.activityAction.value.type, 'ORDERS')
  await x.api.handleActivityAction()
  assert.deepEqual(x.navigations, ['/orders'])
})

test('候补已付款时禁止重复购买', async () => {
  const x = setup({ waitlist: async () => ({ data: [{ activityId: 6, status: 'FULFILLED' }] }) })
  await x.api.loadActivity()
  assert.equal(x.api.activityAction.value.enabled, false)
})

test('最近的退款记录不会被历史已付款记录覆盖', async () => {
  const x = setup({ waitlist: async () => ({ data: [
    { id: 20, activityId: 6, status: 'REFUNDED' },
    { id: 19, activityId: 6, status: 'FULFILLED' },
  ] }) })
  await x.api.loadActivity()
  assert.equal(x.api.activityAction.value.type, 'SECKILL')
})

test('退出页面后晚返回的候补状态不再更新按钮', async () => {
  const pending = deferred()
  const x = setup({ waitlist: () => pending.promise })
  const loading = x.api.loadActivity()
  await Promise.resolve()
  x.unmount()
  pending.resolve({ data: [{ activityId: 6, status: 'OFFERED' }] })
  await loading
  assert.notEqual(x.api.activityAction.value.type, 'ORDERS')
})
