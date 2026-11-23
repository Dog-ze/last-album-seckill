// Only invalidate the session that actually received the 401. A late response
// from a previous login must not log out a newly authenticated user.
export function handleSessionExpiry(error, prefix, storage, navigate) {
  if (error.response?.status !== 401) return false
  const token = storage.getItem(`${prefix}_token`)
  const authorization = error.config?.headers?.Authorization
    ?? error.config?.headers?.get?.('Authorization')
  if (!token || authorization !== `Bearer ${token}`) return false
  storage.removeItem(`${prefix}_token`)
  storage.removeItem(`${prefix}_user`)
  navigate('/login')
  return true
}
