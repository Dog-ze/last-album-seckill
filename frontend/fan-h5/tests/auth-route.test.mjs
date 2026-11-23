import test from 'node:test'
import assert from 'node:assert/strict'
import { resolveFanRoute, resolveMerchantRoute, resolveAdminRoute } from '../../shared/auth-route.mjs'

test('protected pages require a nonblank token', () => {
  assert.equal(resolveFanRoute({ requiresAuth: true }, ''), '/login')
  assert.equal(resolveFanRoute({ requiresAuth: true }, '   '), '/login')
  assert.equal(resolveFanRoute({ requiresAuth: true }, 'token'), true)
  assert.equal(resolveFanRoute({}, ''), true)
  assert.equal(resolveMerchantRoute('/dashboard', { requiresMerchant: true }, '', '{"role":"MERCHANT"}'), '/login')
  assert.equal(resolveAdminRoute('/dashboard', { requiresAdmin: true }, '', '{"role":"ADMIN"}'), '/login')
})

test('login pages do not redirect back to protected pages when token is absent', () => {
  assert.equal(resolveMerchantRoute('/login', {}, '', '{"role":"MERCHANT"}'), true)
  assert.equal(resolveAdminRoute('/login', {}, '', '{"role":"ADMIN"}'), true)
})

test('roles are checked when a token is present and malformed user data cannot break navigation', () => {
  assert.equal(resolveMerchantRoute('/dashboard', { requiresMerchant: true }, 'token', '{"role":"MERCHANT"}'), true)
  assert.equal(resolveMerchantRoute('/application-status', { requiresApplicant: true }, 'token', '{"role":"MERCHANT"}'), '/login')
  assert.equal(resolveAdminRoute('/dashboard', { requiresAdmin: true }, 'token', 'bad-json'), '/login')
  assert.equal(resolveAdminRoute('/login', {}, 'token', '{"role":"ADMIN"}'), '/dashboard')
})
