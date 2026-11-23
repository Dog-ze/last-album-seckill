import test from 'node:test'
import assert from 'node:assert/strict'
import request from '../src/api/request.js'
import { getActivityMaintenance, updateActivityMaintenance } from '../src/api/activity-maintenance.js'

test('维护接口携带管理员令牌并使用正确地址和请求体', async t => {
  const previousStorage = Object.getOwnPropertyDescriptor(globalThis, 'localStorage')
  const previousAdapter = request.defaults.adapter
  t.after(() => {
    request.defaults.adapter = previousAdapter
    if (previousStorage) Object.defineProperty(globalThis, 'localStorage', previousStorage)
    else delete globalThis.localStorage
  })
  Object.defineProperty(globalThis, 'localStorage', {
    configurable: true,
    value: { getItem: key => key === 'admin_token' ? 'test-admin-token' : null },
  })
  const calls = []
  request.defaults.adapter = async config => {
    calls.push({ method: config.method, url: config.url, baseURL: config.baseURL,
      token: config.headers.get('Authorization'), data: config.data ? JSON.parse(config.data) : null })
    return { status: 200, statusText: 'OK', headers: {}, config,
      data: { code: 200, message: '操作成功', data: { activityId: 4, maintenanceEnabled: true } } }
  }
  const loaded = await getActivityMaintenance(4)
  assert.equal(loaded.data.maintenanceEnabled, true)
  await updateActivityMaintenance(4, { enabled: true, reason: '检查库存' })
  assert.deepEqual(calls, [
    { method: 'get', baseURL: '/api', url: '/admin/activities/4/maintenance', token: 'Bearer test-admin-token', data: null },
    { method: 'post', baseURL: '/api', url: '/admin/activities/4/maintenance', token: 'Bearer test-admin-token',
      data: { enabled: true, reason: '检查库存' } },
  ])
})
