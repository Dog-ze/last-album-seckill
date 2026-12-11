import test from 'node:test'
import assert from 'node:assert/strict'
import axios from 'axios'
import { createPinia, setActivePinia } from 'pinia'
import request from '../src/api/request.js'
import { readFanSession, useUserStore } from '../src/stores/user.js'

function client(adapter) {
  const values = new Map()
  Object.defineProperty(globalThis, 'localStorage', { configurable: true, value: {
    getItem: key => values.get(key) ?? null,
    setItem: (key, value) => values.set(key, value),
    removeItem: key => values.delete(key),
  } })
  setActivePinia(createPinia())
  request.defaults.adapter = adapter
  return request
}

const alice = { id: 1, username: 'A', role: 'FAN', token: 'test-a' }
const bob = { id: 2, username: 'B', role: 'FAN', token: 'test-b' }

test('old tab cancels a refund before dispatch after another tab signs in', async () => {
  client(() => assert.fail('stale refund was dispatched'))
  const paths = []
  globalThis.window = { location: { replace: path => paths.push(path) } }
  const firstTab = createPinia()
  const first = useUserStore(firstTab)
  first.setLogin(alice)
  useUserStore(createPinia()).setLogin(bob)
  setActivePinia(firstTab)
  await assert.rejects(request.post('/refund'), axios.isCancel)
  assert.equal(first.clearLogin(), false)
  assert.equal(readFanSession().user.id, bob.id)
  assert.deepEqual(paths, ['/activity'])
})

for (const status of [200, 401]) {
  test('late response from previous account is discarded: ' + status, async () => {
    let finish
    let started
    const sent = new Promise(resolve => { started = resolve })
    client(config => new Promise((resolve, reject) => {
      assert.equal(config.headers.Authorization, 'Bearer test-a')
      started()
      finish = () => status === 200
        ? resolve({ config, data: { code: 200, data: 'private A' } })
        : reject({ config, response: { status } })
    }))
    globalThis.window = { location: { replace() {} } }
    const firstTab = createPinia()
    useUserStore(firstTab).setLogin(alice)
    const pending = request.get('/orders')
    await sent
    useUserStore(createPinia()).setLogin(bob)
    setActivePinia(firstTab)
    finish()
    await assert.rejects(pending, axios.isCancel)
    assert.equal(readFanSession().token, bob.token)
  })
}

test('old storage is accepted and another tab logging out redirects to login', () => {
  client(() => assert.fail())
  localStorage.setItem('fan_token', alice.token)
  localStorage.setItem('fan_user', JSON.stringify(alice))
  let path
  globalThis.window = { location: { replace: value => { path = value } } }
  const first = useUserStore(createPinia())
  assert.equal(first.user.id, alice.id)
  useUserStore(createPinia()).clearLogin()
  assert.equal(first.ensureCurrentSession(), false)
  assert.equal(path, '/login')
  assert.equal(readFanSession().token, '')
})

test('HTTP failure status reaches callers so result polling can distinguish retryable errors', async () => {
  for (const status of [401, 403, 404, 429, 503]) {
    const request = client(async () => { throw { response: { status, data: { message: 'failed' } } } })
    await assert.rejects(request.get('/isolated-test'), error => error.status === status && error.message === 'failed')
  }
})

test('network failures expose status zero for bounded retry without an HTTP response', async () => {
  const request = client(async () => { throw new Error('offline') })
  await assert.rejects(request.get('/isolated-test'), error => error.status === 0 && error.message === 'offline')
})
