import test from 'node:test'
import assert from 'node:assert/strict'
import {
  appendSupportMessages,
  isAtSupportBottom,
  readLatestSupportMessages,
  startSupportPolling,
} from '../../shared/support-live.mjs'

const message = (id) => ({ id })

test('polling fills a multi-page gap and does not duplicate history or an optimistic send', async () => {
  const pages = new Map([
    [undefined, { items: [9, 8, 7].map(message), hasMore: true }],
    [7, { items: [6, 5, 4].map(message), hasMore: true }],
    [4, { items: [3, 2, 1].map(message), hasMore: false }],
  ])
  const cursors = []
  const latest = await readLatestSupportMessages(async (beforeId) => {
    cursors.push(beforeId)
    return { data: pages.get(beforeId) }
  }, 4, () => true)

  assert.deepEqual(cursors, [undefined, 7])
  assert.equal(latest.newestId, 9)
  const existing = [2, 3, 4, 8].map(message)
  assert.deepEqual(appendSupportMessages(existing, latest.items).map(({ id }) => id), [2, 3, 4, 5, 6, 7, 8, 9])
  assert.equal(appendSupportMessages(existing, [message(4)]), existing)
})

test('catch-up stops when the open conversation changes', async () => {
  const cursors = []
  await readLatestSupportMessages(async (beforeId) => {
    cursors.push(beforeId)
    return { data: { items: [message(20)], hasMore: true } }
  }, 1, () => false)
  assert.deepEqual(cursors, [undefined])
})

test('scroll follows the newest message only when the reader is near the bottom', () => {
  assert.equal(isAtSupportBottom({ scrollHeight: 800, clientHeight: 200, scrollTop: 590 }), true)
  assert.equal(isAtSupportBottom({ scrollHeight: 800, clientHeight: 200, scrollTop: 310 }), false)
})

test('polling pauses in a hidden tab, resumes on visibility, and does not overlap', async (t) => {
  let tick
  let requestCount = 0
  let finishRequest
  let cleared = false
  const tab = new EventTarget()
  tab.hidden = true
  t.mock.method(globalThis, 'setInterval', (callback) => { tick = callback; return 1 })
  t.mock.method(globalThis, 'clearInterval', () => { cleared = true })
  globalThis.window = globalThis
  globalThis.document = tab
  t.after(() => {
    delete globalThis.window
    delete globalThis.document
  })
  const stop = startSupportPolling(() => {
    requestCount += 1
    return new Promise((resolve) => { finishRequest = resolve })
  })

  await tick()
  assert.equal(requestCount, 0)
  tab.hidden = false
  tab.dispatchEvent(new Event('visibilitychange'))
  await tick()
  assert.equal(requestCount, 1)
  finishRequest()
  await Promise.resolve()
  stop()
  tab.dispatchEvent(new Event('visibilitychange'))
  await tick()
  assert.equal(cleared, true)
  assert.equal(requestCount, 1)
})
