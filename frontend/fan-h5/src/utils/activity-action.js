const actionTexts = {
  NOT_STARTED: '抢购暂未开始',
  ON_SALE: '立即抢购',
  SOLD_OUT: '加入候补',
  STOCK_UNAVAILABLE: '库存暂不可用',
  ENDED: '本场活动已结束',
}

export function getActivityAction({
  saleStatus,
  submittingSeckill = false,
  joiningWaitlist = false,
  waitlistJoined = false,
  waitlistStatus = null,
  waitlistLoading = false,
  waitlistError = '',
  seckillState = 'IDLE',
} = {}) {
  if (joiningWaitlist) {
    return { type: null, enabled: false, text: '正在加入候补…' }
  }

  if (submittingSeckill) {
    return { type: null, enabled: false, text: '正在提交抢购请求…' }
  }

  if (waitlistLoading) {
    return { type: null, enabled: false, text: '正在查询候补状态…' }
  }

  if (waitlistError) {
    return { type: 'WAITLIST_RETRY', enabled: true, text: '重试查询候补状态' }
  }

  if (waitlistStatus === 'OFFERED') {
    return { type: 'ORDERS', enabled: true, text: '已获得购买资格，查看付款订单' }
  }

  if (waitlistStatus === 'FULFILLED') {
    return { type: null, enabled: false, text: '已完成购买' }
  }

  if (saleStatus === 'ENDED') {
    return { type: null, enabled: false, text: actionTexts.ENDED }
  }

  if (waitlistStatus === 'WAITING' || waitlistJoined) {
    return { type: null, enabled: false, text: '已加入候补' }
  }

  if (seckillState === 'PROCESSING') {
    return { type: null, enabled: false, text: '正在为你创建订单' }
  }

  if (seckillState === 'SUCCESS') {
    return { type: null, enabled: false, text: '订单已创建，等待付款' }
  }

  if (seckillState === 'DUPLICATE') {
    return { type: null, enabled: false, text: '你已参与过该活动' }
  }

  if (saleStatus === 'ON_SALE') {
    return { type: 'SECKILL', enabled: true, text: actionTexts.ON_SALE }
  }

  if (saleStatus === 'SOLD_OUT') {
    return { type: 'WAITLIST', enabled: true, text: actionTexts.SOLD_OUT }
  }

  return {
    type: null,
    enabled: false,
    text: actionTexts[saleStatus] || '正在获取活动状态',
  }
}
