import axios from 'axios'
import { useUserStore } from '../stores/user.js'

const request = axios.create({
  baseURL: '/api',
  timeout: 10000,
})

request.interceptors.request.use((config) => {
  const store = useUserStore()
  if (!store.ensureCurrentSession()) throw new axios.CanceledError('登录账号已切换')
  const token = store.token
  config.fanSessionToken = token
  if (token) {
    config.headers.Authorization = `Bearer ${token}`
  }
  return config
})

request.interceptors.response.use(
  (response) => {
    if (!isCurrentRequest(response.config)) throw new axios.CanceledError('登录账号已切换')
    const result = response.data
    if (result.code !== 200) {
      return Promise.reject(new Error(result.message || '请求失败'))
    }
    return result
  },
  (error) => {
    if (axios.isCancel(error)) return Promise.reject(error)
    if (error.config && !isCurrentRequest(error.config)) {
      return Promise.reject(new axios.CanceledError('登录账号已切换'))
    }
    if (error.response?.status === 401 && error.config?.fanSessionToken && useUserStore().clearLogin()) {
      window.location.replace('/login')
    }
    const message = error.response?.data?.message || error.message || '网络请求失败'
    const failure = new Error(message)
    failure.status = error.response?.status || 0
    return Promise.reject(failure)
  },
)

function isCurrentRequest(config) {
  const store = useUserStore()
  return store.ensureCurrentSession() && config.fanSessionToken === store.token
}

export default request
