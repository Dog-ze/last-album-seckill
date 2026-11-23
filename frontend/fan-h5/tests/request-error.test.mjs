import test from 'node:test'
import assert from 'node:assert/strict'
import { readFile } from 'node:fs/promises'
import axios from 'axios'

const source = (await readFile(new URL('../src/api/request.js', import.meta.url), 'utf8'))
  .replace(/^import .*\r?\n/gm, '')
  .replace('export default request', 'return request')

function client(adapter) {
  const request = new Function('axios', 'handleSessionExpiry', 'localStorage', 'window', source)(
    axios, () => {}, { getItem: () => null }, { location: { assign() {} } },
  )
  request.defaults.adapter = adapter
  return request
}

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
