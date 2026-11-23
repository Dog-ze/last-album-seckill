import test from 'node:test'
import assert from 'node:assert/strict'
import { createNoticeTimer } from '../src/utils/notice-timer.js'

test('notice disappears after five seconds and new messages restart the timer', () => {
  let visible = false
  let nextId = 0
  const timers = new Map()
  const notice = createNoticeTimer({
    show: value => { visible = value },
    schedule: (fn, delay) => { assert.equal(delay, 5000); const id = ++nextId; timers.set(id, fn); return id },
    cancel: id => timers.delete(id),
  })
  notice.notify()
  assert.equal(visible, true)
  notice.notify()
  assert.equal(timers.has(1), false)
  timers.get(2)()
  assert.equal(visible, false)
  notice.notify()
  notice.dismiss()
  assert.equal(visible, false)
  assert.equal(timers.has(3), false)
})
