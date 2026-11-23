const fallbackMessages = {
  SOLD_OUT: '很抱歉，当前库存不足。',
  DUPLICATE: '你已参与过该活动，不能重复抢购。',
  STOCK_NOT_INITIALIZED: '活动库存尚未准备完成，请稍后再试。',
}

const resultFallbackMessages = {
  PROCESSING: '订单正在生成，请稍后刷新。',
  SUCCESS: '订单创建成功，请在 15 分钟内完成付款。',
  FAILED: '抢购处理失败。',
}

/**
 * 将后端的 Redis 抢购结果转换成活动页可展示的状态。
 */
export function buildSeckillFeedback(result) {
  if (result.result === 'SUCCESS') {
    return {
      state: 'PROCESSING',
      requestId: result.requestId || '',
      orderId: null,
      message: result.message || '抢购请求已提交，正在为你创建订单。',
    }
  }

  return {
    state: result.result || 'IDLE',
    requestId: '',
    orderId: null,
    message: result.message || fallbackMessages[result.result] || '抢购请求处理失败，请稍后再试。',
  }
}

/**
 * 将“查询抢购结果”接口的结果转换成活动页可展示的状态。
 */
export function buildSeckillResultFeedback(result) {
  return {
    state: result.status || 'FAILED',
    requestId: result.requestId || '',
    orderId: result.orderId ?? null,
    message: result.message
      || resultFallbackMessages[result.status]
      || '抢购处理失败。',
  }
}
