import request from './request'

export const getMerchantConversations = (page = 0, size = 20) => (
  request.get('/support/conversations/merchant', { params: { page, size } })
)

export const getConversationMessages = (conversationId, page = 0, size = 20) => (
  request.get(`/support/conversations/${conversationId}/messages`, { params: { page, size } })
)

export const sendConversationMessage = (conversationId, content) => (
  request.post(`/support/conversations/${conversationId}/messages`, { content })
)

export const getSupportUnreadCount = () => request.get('/support/unread-count')

export const markSupportMessagesRead = (conversationId, lastMessageId) => (
  request.post(`/support/conversations/${conversationId}/read`, { lastMessageId })
)

export const getSupportOrder = (conversationId) => (
  request.get(`/merchant/support/conversations/${conversationId}/order`)
)
