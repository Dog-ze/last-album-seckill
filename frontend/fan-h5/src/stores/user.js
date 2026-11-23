import { computed, ref } from 'vue'
import { defineStore } from 'pinia'

const TOKEN_KEY = 'fan_token'
const USER_KEY = 'fan_user'

export const useUserStore = defineStore('user', () => {
  const token = ref(localStorage.getItem(TOKEN_KEY) || '')
  const user = ref(JSON.parse(localStorage.getItem(USER_KEY) || 'null'))
  const isLoggedIn = computed(() => Boolean(token.value))

  function setLogin(loginData) {
    token.value = loginData.token
    user.value = { id: loginData.id, username: loginData.username, role: loginData.role }
    localStorage.setItem(TOKEN_KEY, token.value)
    localStorage.setItem(USER_KEY, JSON.stringify(user.value))
  }

  function setUser(currentUser) {
    user.value = currentUser
    localStorage.setItem(USER_KEY, JSON.stringify(currentUser))
  }

  function clearLogin() {
    token.value = ''
    user.value = null
    localStorage.removeItem(TOKEN_KEY)
    localStorage.removeItem(USER_KEY)
  }

  return { token, user, isLoggedIn, setLogin, setUser, clearLogin }
})
