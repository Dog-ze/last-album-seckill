import request from './request'

export const getMyOrders = (page = 0, status = '') => request.get('/fan/orders', { params: { page, size: 50, status } })

export const payOrder = (orderId) =>
  request.post(`/fan/orders/${orderId}/pay`)

export const cancelOrder = (orderId) =>
  request.post(`/fan/orders/${orderId}/cancel`)

export const refundOrder = (orderId, reason) =>
  request.post(`/fan/orders/${orderId}/refund`, { reason })
