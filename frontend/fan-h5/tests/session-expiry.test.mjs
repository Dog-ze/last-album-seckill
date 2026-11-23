import test from 'node:test'
import assert from 'node:assert/strict'
import { handleSessionExpiry } from '../../shared/session-expiry.mjs'

function fixture() {
  const values = new Map([['fan_token', 'current'], ['fan_user', '{}']])
  return { values, storage: { getItem: k => values.get(k), removeItem: k => values.delete(k) } }
}
test('401 clears the matching session and navigates to login', () => {
  const { values, storage } = fixture(); let path
  assert.equal(handleSessionExpiry({ response: { status: 401 }, config: { headers: { Authorization: 'Bearer current' } } }, 'fan', storage, p => { path = p }), true)
  assert.equal(values.size, 0); assert.equal(path, '/login')
})
test('a late 401 cannot clear a newer login', () => {
  const { values, storage } = fixture()
  assert.equal(handleSessionExpiry({ response: { status: 401 }, config: { headers: { Authorization: 'Bearer old' } } }, 'fan', storage, () => assert.fail()), false)
  assert.equal(values.get('fan_token'), 'current')
})
test('503 and anonymous login errors preserve the existing session', () => {
  const { values, storage } = fixture()
  for (const error of [{ response: { status: 503 } }, { response: { status: 401 }, config: {} }])
    assert.equal(handleSessionExpiry(error, 'fan', storage, () => assert.fail()), false)
  assert.equal(values.get('fan_token'), 'current')
})
