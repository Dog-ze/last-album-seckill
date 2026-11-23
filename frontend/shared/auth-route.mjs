function hasToken(token) {
  return typeof token === 'string' && token.trim().length > 0
}

function readRole(userJson) {
  try { return JSON.parse(userJson || 'null')?.role } catch { return undefined }
}

export function resolveFanRoute(meta, token) {
  return meta.requiresAuth && !hasToken(token) ? '/login' : true
}

export function resolveMerchantRoute(path, meta, token, userJson) {
  const role = hasToken(token) ? readRole(userJson) : undefined
  if (meta.requiresApplicant && role !== 'MERCHANT_APPLICANT') return '/login'
  if (meta.requiresMerchant && role !== 'MERCHANT') return '/login'
  if (path === '/login' && role === 'MERCHANT_APPLICANT') return '/application-status'
  if (path === '/login' && role === 'MERCHANT') return '/dashboard'
  return true
}

export function resolveAdminRoute(path, meta, token, userJson) {
  const role = hasToken(token) ? readRole(userJson) : undefined
  if (meta.requiresAdmin && role !== 'ADMIN') return '/login'
  if (path === '/login' && role === 'ADMIN') return '/dashboard'
  return true
}
