import test from 'node:test'
import assert from 'node:assert/strict'
import { readFile } from 'node:fs/promises'
import { reactive, ref } from 'vue'
import { createActivityMaintenanceController } from '../src/utils/activity-maintenance.js'

const source = await readFile(new URL('../src/components/ActivityMaintenancePanel.vue', import.meta.url), 'utf8')
const script = source.match(/<script setup>([\s\S]*?)<\/script>/)[1]
  .replace(/^import[\s\S]*?from ['"][^'"]+['"]\s*\r?\n/gm, '')

for (const fails of [false, true]) {
  test(`维护提交${fails ? '失败' : '成功'}后，提交期间生成的方案也会失效`, async () => {
    let resolve, reject, enabled = false, displayedPlan = null
    const pending = new Promise((yes, no) => { resolve = yes; reject = no })
    const dependencies = {
      reactive, ref, defineProps: () => ({ activityId: 4 }),
      defineEmits: () => () => { displayedPlan = null },
      watch: (getter, callback, options) => { if (options?.immediate) callback(getter()) },
      onBeforeUnmount: () => {}, createActivityMaintenanceController,
      getActivityMaintenance: async () => ({ data: { activityId: 4, maintenanceEnabled: enabled } }),
      updateActivityMaintenance: async () => { await pending; enabled = true; return {} },
    }
    const panel = new Function(...Object.keys(dependencies), `${script}; return { choose, reason, confirm, state }`)(...Object.values(dependencies))
    await Promise.resolve()
    panel.choose(true); panel.reason.value = '核对库存'
    const operation = panel.confirm()
    assert.equal(panel.state.submitting, true)
    displayedPlan = { maintenanceEnabled: false }
    if (fails) reject(new Error('网络中断'))
    else resolve({})
    await operation
    assert.equal(displayedPlan, null)
    assert.equal(panel.state.submitting, false)
  })
}
