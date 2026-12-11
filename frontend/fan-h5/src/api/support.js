import request from './request'

export const getOrCreateConversation = (orderId) => (
  request.post(`/support/orders/${orderId}/conversation`)
)

export const getConversationMessages = (conversationId, page = 0, size = 20) => (
  request.get(`/support/conversations/${conversationId}/messages`, { params: { page, size } })
)

export const sendConversationMessage = (conversationId, content) => (
  request.post(`/support/conversations/${conversationId}/messages`, { content })
)

export const getMyConversations = (page = 0, size = 100) => (
  request.get('/support/conversations/mine', { params: { page, size } })
)

export const markSupportMessagesRead = (conversationId, lastMessageId) => (
  request.post(`/support/conversations/${conversationId}/read`, { lastMessageId })
)

export const getSupportUnreadCount = () => request.get('/support/unread-count')

export const getOrderUnreadCounts = (orderIds) =>
  request.post('/support/orders/unread-counts', { orderIds })

export const getMerchantMessages = (unreadOnly = false, page = 0, size = 20) => (
  request.get('/support/merchant-messages', { params: { unreadOnly, page, size } })
)
