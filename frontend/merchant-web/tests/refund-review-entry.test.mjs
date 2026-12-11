import test from 'node:test'
import assert from 'node:assert/strict'
import { readFile } from 'node:fs/promises'
import { ref } from 'vue'

const source = await readFile(new URL('../src/components/RefundReviewEntry.vue', import.meta.url), 'utf8')
const script = source.match(/<script setup>([\s\S]*?)<\/script>/)[1].replace(/^import .*$/gm, '')

test('退款提醒随通知和审核结果刷新，旧响应不覆盖当前红点', async () => {
  let mount, unmount, onUpdate, onVisible
  let pending = false
  let result
  let token
  let stopped = false
  const dependencies = {
    ref,
    onMounted: fn => { mount = fn },
    onBeforeUnmount: fn => { unmount = fn },
    useMerchantUserStore: () => ({ token: 'merchant-token' }),
    getPendingRefundReminder: () => result || Promise.resolve({ data: { hasPendingReminders: pending } }),
    createNotificationSocket: options => {
      onUpdate = options.onUpdate
      return { connect: value => { token = value }, stop: () => { stopped = true } }
    },
    window: { setInterval: () => 1, clearInterval() {} },
    document: {
      hidden: false,
      addEventListener: (_, fn) => { onVisible = fn },
      removeEventListener: () => { onVisible = null },
    },
  }
  const [dot, unavailable] = new Function(...Object.keys(dependencies), script + '\nreturn [hasPendingReminders, reminderUnavailable]')(
    ...Object.values(dependencies),
  )
  mount()
  await new Promise(resolve => setImmediate(resolve))
  assert.equal(token, 'merchant-token')
  assert.equal(dot.value, false)

  let finishOldRequest
  result = new Promise(resolve => { finishOldRequest = resolve })
  const stale = onUpdate()
  result = null
  pending = true
  await onUpdate()
  assert.equal(dot.value, true)
  finishOldRequest({ data: { hasPendingReminders: false } })
  await stale
  assert.equal(dot.value, true)

  result = Promise.reject(new Error('接口不可用'))
  await onUpdate()
  assert.equal(unavailable.value, true)
  assert.equal(dot.value, true)
  result = null

  pending = false
  await onVisible()
  assert.equal(dot.value, false)
  assert.equal(unavailable.value, false)
  unmount()
  assert.equal(stopped, true)
  assert.equal(onVisible, null)
})
