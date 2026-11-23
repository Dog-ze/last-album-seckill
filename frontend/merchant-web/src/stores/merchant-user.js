import { computed, ref } from 'vue'
import { defineStore } from 'pinia'

const TOKEN_KEY = 'merchant_token'
const USER_KEY = 'merchant_user'

export const useMerchantUserStore = defineStore('merchant-user', () => {
  const token = ref(localStorage.getItem(TOKEN_KEY) || '')
  const user = ref(JSON.parse(localStorage.getItem(USER_KEY) || 'null'))
  const isLoggedIn = computed(() => Boolean(token.value))

  function setLogin(data) {
    token.value = data.token
    user.value = { id: data.id, username: data.username, role: data.role }
    localStorage.setItem(TOKEN_KEY, token.value)
    localStorage.setItem(USER_KEY, JSON.stringify(user.value))
  }

  function clearLogin() {
    token.value = ''
    user.value = null
    localStorage.removeItem(TOKEN_KEY)
    localStorage.removeItem(USER_KEY)
  }

  return { token, user, isLoggedIn, setLogin, clearLogin }
})
