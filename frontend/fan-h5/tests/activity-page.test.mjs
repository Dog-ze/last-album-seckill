import assert from 'node:assert/strict'
import { readFile } from 'node:fs/promises'
import test from 'node:test'

test('fan portal provides a protected activity page with status polling and sold-out waitlist entry', async () => {
  const [routerSource, pageSource, activityApiSource, waitlistApiSource] = await Promise.all([
    readFile(new URL('../src/router/index.js', import.meta.url), 'utf8'),
    readFile(new URL('../src/views/activity/ActivityView.vue', import.meta.url), 'utf8'),
    readFile(new URL('../src/api/activity.js', import.meta.url), 'utf8'),
    readFile(new URL('../src/api/waitlist.js', import.meta.url), 'utf8'),
  ])

  assert.match(routerSource, /path:\s*'\/activity'/)
  assert.match(routerSource, /requiresAuth:\s*true/)
  assert.match(activityApiSource, /getCurrentActivity/)
  assert.match(activityApiSource, /getActivityStatus/)
  assert.match(waitlistApiSource, /joinWaitlist/)
  assert.match(waitlistApiSource, /activities\/\$\{activityId\}\/waitlist/)
  assert.match(pageSource, /joinWaitlist/)
  assert.match(pageSource, /canJoinWaitlist/)
  assert.match(pageSource, /submitWaitlist/)
  assert.match(pageSource, /加入候补/)
  assert.match(pageSource, /已加入候补/)
  assert.match(pageSource, /setInterval/)
  assert.match(pageSource, /活动规则/)
  assert.match(pageSource, /当前库存/)
})
