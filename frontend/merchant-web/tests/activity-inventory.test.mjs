import test from 'node:test'
import assert from 'node:assert/strict'
import { inventoryDisplay } from '../src/utils/activity-inventory.js'

test('未发布活动显示配置库存', () => {
  assert.deepEqual(inventoryDisplay({ status: 'DRAFT', totalStock: 10, availableStock: 3 }),
    { label: '配置库存', text: '10 件', unavailable: false })
})

test('已发布活动显示服务端剩余库存，售罄不回退到总库存', () => {
  assert.equal(inventoryDisplay({ status: 'PUBLISHED', totalStock: 10, availableStock: 7 }).text, '7 / 10')
  assert.equal(inventoryDisplay({ status: 'PUBLISHED', totalStock: 10, availableStock: 0 }).text, '0 / 10')
})

test('库存缺失或越界时明确显示不可用', () => {
  for (const availableStock of [null, undefined, -1, 11, '7']) {
    const result = inventoryDisplay({ status: 'PUBLISHED', totalStock: 10, availableStock })
    assert.equal(result.text, '库存暂不可用')
    assert.equal(result.unavailable, true)
  }
})

test('已结束及有发布记录的活动仍显示剩余库存', () => {
  assert.deepEqual(inventoryDisplay({ status: 'FINISHED', totalStock: 10, availableStock: 2 }),
    { label: '当前剩余库存', text: '2 / 10', unavailable: false })
  assert.equal(inventoryDisplay({ status: 'CANCELLED', publishedAt: '2026-11-01T10:00:00', totalStock: 10, availableStock: null }).unavailable, true)
})
