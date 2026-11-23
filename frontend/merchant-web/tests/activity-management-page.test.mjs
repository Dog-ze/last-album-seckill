import assert from 'node:assert/strict'
import { readFile } from 'node:fs/promises'
import test from 'node:test'

test('merchant portal provides an activity management page and protected route', async () => {
  const [routerSource, pageSource] = await Promise.all([
    readFile(new URL('../src/router/index.js', import.meta.url), 'utf8'),
    readFile(new URL('../src/views/ActivityManagementView.vue', import.meta.url), 'utf8'),
  ])

  assert.match(routerSource, /path:\s*'\/activities'/)
  assert.match(routerSource, /requiresMerchant:\s*true/)
  assert.match(pageSource, /createActivity/)
  assert.match(pageSource, /submitActivityReview/)
  assert.match(pageSource, /publishActivity/)
  assert.match(pageSource, /审核通过的专辑/)
  assert.match(pageSource, /activityReviewDialogOpen/)
  assert.match(pageSource, /保存修改并提交审核/)
  assert.match(pageSource, /不保存，提交原版本/)
  assert.match(pageSource, /activityReviewDialogError/)
  assert.match(pageSource, /paymentTimeoutMinutes:\s*15/)
  assert.doesNotMatch(pageSource, /v-model="form\.paymentTimeoutMinutes"/)
})
