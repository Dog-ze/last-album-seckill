import assert from 'node:assert/strict'
import { readFile } from 'node:fs/promises'
import test from 'node:test'

test('admin portal provides an activity review page and protected route', async () => {
  const [routerSource, layoutSource, pageSource] = await Promise.all([
    readFile(new URL('../src/router/index.js', import.meta.url), 'utf8'),
    readFile(new URL('../src/components/AdminLayout.vue', import.meta.url), 'utf8'),
    readFile(new URL('../src/views/ActivityReviewsView.vue', import.meta.url), 'utf8'),
  ])

  assert.match(routerSource, /path:\s*'\/activity-reviews'/)
  assert.match(routerSource, /requiresAdmin:\s*true/)
  assert.match(layoutSource, /to="\/activity-reviews"/)
  assert.match(pageSource, /getPendingActivities/)
  assert.match(pageSource, /approveActivity/)
  assert.match(pageSource, /rejectActivity/)
})
