import axios from 'axios'
import { handleSessionExpiry } from '../../../shared/session-expiry.mjs'

const request = axios.create({
  baseURL: '/api',
  timeout: 10000,
})

request.interceptors.request.use((config) => {
  const token = localStorage.getItem('fan_token')
  if (token) {
    config.headers.Authorization = `Bearer ${token}`
  }
  return config
})

request.interceptors.response.use(
  (response) => {
    const result = response.data
    if (result.code !== 200) {
      return Promise.reject(new Error(result.message || '请求失败'))
    }
    return result
  },
  (error) => {
    handleSessionExpiry(error, 'fan', localStorage, (path) => window.location.assign(path))
    const message = error.response?.data?.message || error.message || '网络请求失败'
    const failure = new Error(message)
    failure.status = error.response?.status || 0
    return Promise.reject(failure)
  },
)

export default request
