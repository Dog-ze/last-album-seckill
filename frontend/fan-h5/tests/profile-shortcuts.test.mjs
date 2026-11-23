import assert from 'node:assert/strict'
import { readFile } from 'node:fs/promises'
import test from 'node:test'

test('profile gives fans direct entry to pending payments, purchased albums, and waitlist', async () => {
  const profile = await readFile(new URL('../src/views/profile/ProfileView.vue', import.meta.url), 'utf8')

  assert.match(profile, /to="\/orders\?status=PENDING_PAYMENT"/)
  assert.match(profile, /待付款/)
  assert.match(profile, /to="\/orders\?status=PAID"/)
  assert.match(profile, /已购专辑/)
  assert.match(profile, /to="\/waitlist"/)
  assert.match(profile, /候补中心/)
})

test('order page limits displayed orders when a status shortcut is selected', async () => {
  const orderPage = await readFile(new URL('../src/views/order/OrderListView.vue', import.meta.url), 'utf8')

  assert.match(orderPage, /useRoute/)
  assert.match(orderPage, /route\.query\.status/)
  assert.match(orderPage, /v-for="order in displayedOrders"/)
})
