import assert from 'node:assert/strict'
import test from 'node:test'
import { validatePublishSchedule } from '../src/utils/activity-publish.js'

const now = new Date(2026, 10, 18, 10, 0).getTime()

test('publication requires a complete future schedule with end after start', () => {
  assert.equal(validatePublishSchedule('', '', now), '请填写开售时间和结束时间')
  assert.equal(validatePublishSchedule('2026-11-18T09:00', '2026-11-18T12:00', now), '开售时间必须晚于当前时间')
  assert.equal(validatePublishSchedule('2026-11-18T10:00', '2026-11-18T12:00', now), '开售时间必须晚于当前时间')
  assert.equal(validatePublishSchedule('2026-11-18T11:00', '2026-11-18T11:00', now), '结束时间必须晚于开售时间')
  assert.equal(validatePublishSchedule('2026-11-18T11:00', '2026-11-18T12:00', now), '')
})
