import { readFileSync } from 'node:fs'
import { test } from 'node:test'
import assert from 'node:assert/strict'

test('activity form fixes purchase limit to one in both display and request', () => {
  const source = readFileSync(new URL('../src/views/ActivityManagementView.vue', import.meta.url), 'utf8')
  assert.match(source, /purchaseLimit: 1,/)
  assert.match(source, /value="固定为 1 件" disabled/)
  assert.doesNotMatch(source, /purchaseLimit: Number\(form.purchaseLimit\)/)
  assert.match(source, /form.purchaseLimit = 1/)
})
