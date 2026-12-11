import { computed, ref } from 'vue'
import { defineStore } from 'pinia'

const TOKEN_KEY = 'fan_token'
const USER_KEY = 'fan_user'
const SESSION_KEY = 'fan_session'

function parseJson(value) {
  try { return JSON.parse(value) } catch { return null }
}

export function readFanSession() {
  const raw = localStorage.getItem(SESSION_KEY)
  if (raw !== null) {
    const session = parseJson(raw)
    return typeof session?.token === 'string' ? session : { token: '', user: null }
  }
  const token = localStorage.getItem(TOKEN_KEY) || ''
  return { token, user: token ? parseJson(localStorage.getItem(USER_KEY)) : null }
}

function saveSession(token, user) {
  localStorage.setItem(SESSION_KEY, JSON.stringify({ token, user }))
  localStorage.removeItem(TOKEN_KEY)
  localStorage.removeItem(USER_KEY)
}

export function isFanSessionEvent(event) {
  return event.storageArea === localStorage &&
    [null, SESSION_KEY, TOKEN_KEY, USER_KEY].includes(event.key)
}

export const useUserStore = defineStore('user', () => {
  const initial = readFanSession()
  const token = ref(initial.token)
  const user = ref(initial.user)
  const isLoggedIn = computed(() => Boolean(token.value))
  let leavingPage = false

  function ensureCurrentSession() {
    if (leavingPage) return false
    const latest = readFanSession()
    if (latest.token === token.value) return true
    leavingPage = true
    window.location.replace(latest.token ? '/activity' : '/login')
    return false
  }

  function setLogin(loginData) {
    if (!ensureCurrentSession()) return false
    const nextUser = { id: loginData.id, username: loginData.username, role: loginData.role }
    saveSession(loginData.token, nextUser)
    token.value = loginData.token
    user.value = nextUser
    return true
  }

  function setUser(currentUser) {
    if (!ensureCurrentSession() || !token.value) return false
    user.value = currentUser
    return true
  }

  function clearLogin() {
    if (!ensureCurrentSession()) return false
    saveSession('', null)
    token.value = ''
    user.value = null
    return true
  }

  return { token, user, isLoggedIn, setLogin, setUser, clearLogin, ensureCurrentSession }
})
