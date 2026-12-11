import assert from 'node:assert/strict'
import test from 'node:test'
import { createSupportSender } from '../../shared/support-send.mjs'

test('retry after a lost response uses the same id until the send is confirmed', () => {
  const sender = createSupportSender()
  const first = sender.prepare(12, '请核对退款')
  assert.match(first.clientMessageId, /^[0-9a-f]{32}$/)
  assert.equal(sender.prepare(12, '请核对退款').clientMessageId, first.clientMessageId)

  sender.confirm(first)
  assert.notEqual(sender.prepare(12, '请核对退款').clientMessageId, first.clientMessageId)
})

test('an acknowledgement from an older send cannot clear another attempt', () => {
  const sender = createSupportSender()
  const first = sender.prepare(12, '核对退款')
  const otherConversation = sender.prepare(18, '核对退款')
  const changedContent = sender.prepare(12, '核对发货')

  sender.confirm(first)
  assert.equal(sender.prepare(18, '核对退款'), otherConversation)
  assert.equal(sender.prepare(12, '核对发货'), changedContent)
  assert.notEqual(changedContent.clientMessageId, first.clientMessageId)
})
