import assert from 'node:assert/strict'
import { test } from 'node:test'

import { shouldCollapseDescription } from '../../shared/album-description.js'

test('long album descriptions are collapsible while descriptions at the limit stay expanded', () => {
  assert.equal(shouldCollapseDescription('a'.repeat(121)), true)
  assert.equal(shouldCollapseDescription('a'.repeat(120)), false)
})

test('empty album descriptions are not collapsible', () => {
  assert.equal(shouldCollapseDescription(''), false)
})
