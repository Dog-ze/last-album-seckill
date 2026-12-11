import test from 'node:test'
import assert from 'node:assert/strict'
import { createNotificationSocket } from '../src/utils/notification-socket.js'

function setup() {
  const sockets = []
  const pending = new Map()
  let updates = 0
  let notices = 0
  const replies = []
  let timerId = 0
  class Socket {
    constructor(url) { this.url = url; this.sent = []; sockets.push(this) }
    send(value) { this.sent.push(value) }
    close() { this.closed = true }
  }
  const client = createNotificationSocket({
    WebSocketImpl: Socket,
    location: { protocol: 'https:', host: 'example.test' },
    schedule: (fn, delay) => { assert.equal(delay, 5000); pending.set(++timerId, fn); return timerId },
    cancelSchedule: id => pending.delete(id),
    onUpdate: () => updates++,
    onNotice: () => notices++,
    onPlatformReply: id => replies.push(id),
  })
  return { client, sockets, pending, replies, counts: () => ({ updates, notices }) }
}

test('authenticates and refreshes on connect and notification', () => {
  const x = setup(); x.client.connect('secret'); const socket = x.sockets[0]
  assert.equal(socket.url, 'wss://example.test/ws/notifications')
  socket.onopen(); assert.deepEqual(socket.sent, ['secret'])
  socket.onmessage({ data: 'READY' }); socket.onmessage({ data: 'NOTIFICATION' })
  assert.deepEqual(x.counts(), { updates: 2, notices: 1 })
})

test('reconnects on interruption, refreshes after ready and stops on logout', () => {
  const x = setup(); x.client.connect('secret'); const first = x.sockets[0]
  first.onclose({ code: 1006 }); assert.equal(x.pending.size, 1)
  const retry = [...x.pending.values()][0]; retry(); const second = x.sockets[1]
  second.onopen(); second.onmessage({ data: 'READY' })
  assert.deepEqual(x.counts(), { updates: 1, notices: 0 })
  x.client.stop(); assert.equal(second.closed, true)
  first.onmessage({ data: 'NOTIFICATION' }); assert.equal(x.counts().notices, 0)
})

test('does not reconnect after authentication rejection', () => {
  const x = setup(); x.client.connect('bad'); x.sockets[0].onclose({ code: 1008 })
  assert.equal(x.pending.size, 0)
})

test('a platform reply delivers its conversation id without a general notice', () => {
  const x = setup()
  x.client.connect('first')
  const first = x.sockets[0]
  first.onmessage({ data: 'PLATFORM_REPLY:38' })
  first.onmessage({ data: 'PLATFORM_REPLY:invalid' })
  x.client.connect('second')
  first.onmessage({ data: 'PLATFORM_REPLY:40' })
  assert.deepEqual(x.replies, ['38'])
  assert.deepEqual(x.counts(), { updates: 0, notices: 0 })
})
