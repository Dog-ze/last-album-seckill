import test from 'node:test'
import assert from 'node:assert/strict'
import { readFile } from 'node:fs/promises'
import { ref } from 'vue'

const source = await readFile(new URL('../src/components/ActivityRepairPlanPanel.vue', import.meta.url), 'utf8')
const script = source.match(/<script setup>([\s\S]*?)<\/script>/)[1]
  .replace(/^import[\s\S]*?from ['"][^'"]+['"]\s*\r?\n/gm, '')
function deferred() {
  let resolve, reject
  const promise = new Promise((yes, no) => { resolve = yes; reject = no })
  return { promise, resolve, reject }
}
function plan(activityId) {
  return { activityId, executable: false, conclusion: 'REVIEW_REQUIRED', blockers: [], tasks: [], notes: [] }
}
function setup(getPlan) {
  const props = { activityId: 4 }
  let reset, unmount, calls = 0
  const dependencies = { ref, defineProps: () => props,
    watch: (_, callback) => { reset = callback }, onBeforeUnmount: callback => { unmount = callback },
    getActivityRepairPlan: id => { calls++; return getPlan(id) } }
  const api = new Function(...Object.keys(dependencies), `${script}; return { load, data, error, loading }`)(...Object.values(dependencies))
  return { api, calls: () => calls, changeActivity(id) { props.activityId = id; reset() },
    invalidate: () => reset(), unmount: () => unmount() }
}
test('展示后台只读方案，包含禁止执行标记', async () => {
  const x = setup(async id => ({ data: plan(id) })); await x.api.load()
  assert.equal(x.api.data.value.activityId, 4)
  assert.equal(x.api.data.value.executable, false)
  assert.equal(x.api.loading.value, false)
})
test('读取失败不伪造方案', async () => {
  const x = setup(async () => { throw new Error('Redis 暂时不可用') }); await x.api.load()
  assert.equal(x.api.data.value, null); assert.equal(x.api.error.value, 'Redis 暂时不可用')
})
test('加载期间重复点击只发送一次请求', async () => {
  const pending = deferred(); const x = setup(() => pending.promise)
  const first = x.api.load(); await x.api.load(); assert.equal(x.calls(), 1)
  pending.resolve({ data: plan(4) }); await first
})
test('切换活动后旧方案不覆盖新活动', async () => {
  const pending = deferred()
  const x = setup(id => id === 4 ? pending.promise : Promise.resolve({ data: plan(id) }))
  const first = x.api.load(); x.changeActivity(5); await x.api.load()
  pending.resolve({ data: plan(4) }); await first
  assert.equal(x.api.data.value.activityId, 5)
})
test('退出后不处理晚返回的方案', async () => {
  const pending = deferred(); const x = setup(() => pending.promise)
  const first = x.api.load(); x.unmount(); pending.resolve({ data: plan(4) }); await first
  assert.equal(x.api.data.value, null)
})
test('拒绝活动不匹配或可执行的异常响应', async () => {
  for (const data of [plan(5), { ...plan(4), executable: true }]) {
    const x = setup(async () => ({ data })); await x.api.load()
    assert.equal(x.api.data.value, null); assert.ok(x.api.error.value)
  }
})

test('维护状态变化后清除旧方案，并忽略正在返回的旧快照', async () => {
  const pending = deferred()
  const x = setup(() => pending.promise)
  const first = x.api.load(); x.invalidate()
  pending.resolve({ data: plan(4) }); await first
  assert.equal(x.api.data.value, null)
  const shown = setup(async id => ({ data: plan(id) }))
  await shown.api.load(); shown.invalidate()
  assert.equal(shown.api.data.value, null)
  assert.equal(shown.calls(), 1)
})
