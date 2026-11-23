export function canCancelOrder(order) {
  return order.status === 'PENDING_PAYMENT'
    && order.canPay
    && !order.paymentExpired
}

export function canRefundOrder(order, now = Date.now()) {
  if (order.status !== 'PAID' || !order.canRefund) {
    return false
  }

  if (!order.saleStartTime || !order.refundDeadline) {
    return false
  }

  const currentTime = new Date(now).getTime()
  const saleStartTime = new Date(order.saleStartTime).getTime()
  const refundDeadline = new Date(order.refundDeadline).getTime()

  return currentTime >= saleStartTime && currentTime < refundDeadline
}
