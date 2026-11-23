import test from 'node:test'
import assert from 'node:assert/strict'
import { createActivityMaintenanceController } from '../src/utils/activity-maintenance.js'

const response = (id, enabled) => ({ data: { activityId: id, maintenanceEnabled: enabled,
  maintenanceReason: enabled ? '检查库存' : null } })
function deferred() {
  let resolve, reject
  const promise = new Promise((yes, no) => { resolve = yes; reject = no })
  return { promise, resolve, reject }
}
function setup({ get = async id => response(id, false), update = async () => ({}) } = {}) {
  const state = {}
  const writes = []
  const controller = createActivityMaintenanceController({ state, getMaintenance: get,
    updateMaintenance: (id, payload) => { writes.push({ id, payload }); return update(id, payload) } })
  return { state, writes, controller }
}

test('读取真实维护状态，不把查询失败显示为未维护', async () => {
  const x = setup({ get: async id => response(id, true) })
  await x.controller.load(4)
  assert.equal(x.state.data.maintenanceEnabled, true)
  const broken = setup({ get: async () => { throw new Error('无权访问') } })
  await broken.controller.load(4)
  assert.equal(broken.state.data, null)
  assert.equal(broken.state.error, '无权访问')
  assert.equal(await broken.controller.submit(false), false)
  assert.equal(broken.writes.length, 0)
})

test('开启前验证原因，提交去除两端空格并重新读取状态', async () => {
  let enabled = false
  const x = setup({ get: async id => response(id, enabled), update: async () => { enabled = true } })
  await x.controller.load(4)
  assert.equal(await x.controller.submit(true, '  '), false)
  assert.equal(await x.controller.submit(true, '测'.repeat(501)), false)
  assert.equal(x.writes.length, 0)
  assert.equal(await x.controller.submit(true, ' 检查库存 '), true)
  assert.deepEqual(x.writes, [{ id: 4, payload: { enabled: true, reason: '检查库存' } }])
  assert.equal(x.state.data.maintenanceEnabled, true)
  assert.ok(x.state.success)
})

test('关闭维护仅提交关闭开关，并展示重新查询的结果', async () => {
  let enabled = true
  const x = setup({ get: async id => response(id, enabled), update: async () => { enabled = false } })
  await x.controller.load(4)
  assert.equal(await x.controller.submit(false), true)
  assert.deepEqual(x.writes, [{ id: 4, payload: { enabled: false } }])
  assert.equal(x.state.data.maintenanceEnabled, false)
})

test('提交中重复点击不会发送第二次请求', async () => {
  const pending = deferred()
  const x = setup({ update: () => pending.promise })
  await x.controller.load(4)
  const first = x.controller.submit(true, '检查库存')
  assert.equal(x.state.submitting, true)
  assert.equal(await x.controller.submit(true, '再次点击'), false)
  assert.equal(x.writes.length, 1)
  pending.resolve({})
  await first
  assert.equal(x.state.submitting, false)
})

test('提交失败时状态变为待确认，重新查询后才能再次操作', async () => {
  const x = setup({ update: async () => { throw new Error('网络中断') } })
  await x.controller.load(4)
  assert.equal(await x.controller.submit(true, '检查'), false)
  assert.equal(x.state.data, null)
  assert.match(x.state.error, /网络中断/)
  assert.equal(x.state.success, '')
  assert.equal(await x.controller.submit(true, '检查'), false)
  assert.equal(x.writes.length, 1)
  await x.controller.load(4)
  assert.equal(x.state.data.maintenanceEnabled, false)
})

test('提交成功但刷新失败时，不假装已确认最终状态', async () => {
  let reads = 0
  const x = setup({ get: async id => {
    if (++reads > 1) throw new Error('刷新失败')
    return response(id, false)
  } })
  await x.controller.load(4)
  assert.equal(await x.controller.submit(true, '检查'), false)
  assert.equal(x.state.data, null)
  assert.match(x.state.error, /刷新失败/)
  assert.match(x.state.success, /已提交/)
})

test('切换活动后旧查询结果不覆盖新活动', async () => {
  const old = deferred()
  const x = setup({ get: id => id === 4 ? old.promise : Promise.resolve(response(id, false)) })
  const previous = x.controller.load(4)
  await x.controller.load(5)
  old.resolve(response(4, true))
  await previous
  assert.equal(x.state.activityId, 5)
  assert.equal(x.state.data.activityId, 5)
  assert.equal(x.state.data.maintenanceEnabled, false)
})

test('切换活动后旧提交失败不会污染新活动或解除新提交状态', async () => {
  const old = deferred()
  const x = setup({ update: () => old.promise })
  await x.controller.load(4)
  const previous = x.controller.submit(true, '检查')
  await x.controller.load(5)
  old.reject(new Error('旧活动错误'))
  await previous
  assert.equal(x.state.activityId, 5)
  assert.equal(x.state.error, '')
  assert.equal(x.state.data.activityId, 5)
})

test('组件退出后不再处理旧结果或接受新提交', async () => {
  const pending = deferred()
  const x = setup({ get: () => pending.promise })
  const load = x.controller.load(4)
  x.controller.dispose()
  pending.resolve(response(4, true))
  await load
  assert.equal(x.state.data, null)
  assert.equal(await x.controller.submit(true, '检查'), false)
  assert.equal(x.writes.length, 0)
})

test('响应活动编号不匹配时不能用于维护操作', async () => {
  const x = setup({ get: async () => response(5, true) })
  await x.controller.load(4)
  assert.equal(x.state.data, null)
  assert.ok(x.state.error)
  assert.equal(await x.controller.submit(false), false)
})
