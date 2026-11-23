export function getOrderStatusText(order) {
  if (order.status === 'PENDING_PAYMENT') {
    return order.paymentExpired ? '付款已超时' : '待付款'
  }

  if (order.status === 'PAID') return '已付款'
  if (order.status === 'CLOSED') return '已关闭'
  if (order.status === 'REFUNDED') return '已退款'
  return '状态未知'
}

export function getPaymentCountdownText(order, now) {
  if (order.status === 'PAID') return '付款完成'
  if (order.status === 'REFUNDED') return '已退款'
  if (order.status === 'CLOSED') return '订单已关闭'

  const seconds = Math.floor(
    (new Date(order.paymentDeadline).getTime() - now) / 1000,
  )

  if (order.paymentExpired || seconds <= 0) return '付款已超时'

  const hours = Math.floor(seconds / 3600)
  const minutes = Math.floor((seconds % 3600) / 60)
  const remainSeconds = seconds % 60
  const pad = (value) => String(value).padStart(2, '0')

  return hours > 0
    ? `${pad(hours)}:${pad(minutes)}:${pad(remainSeconds)}`
    : `${pad(minutes)}:${pad(remainSeconds)}`
}
