import { ref } from 'vue'

export function createSupportOrderLoader(fetchOrder) {
  const order = ref(null)
  const loading = ref(false)
  const error = ref('')
  let version = 0
  async function load(conversationId) {
    const current = ++version
    order.value = null
    loading.value = true
    error.value = ''
    try {
      const response = await fetchOrder(conversationId)
      if (version === current) order.value = response.data
    } catch (failure) {
      if (version === current) error.value = failure.message || '订单信息加载失败'
    } finally {
      if (version === current) loading.value = false
    }
  }
  function dispose() { version += 1 }
  return { order, loading, error, load, dispose }
}
