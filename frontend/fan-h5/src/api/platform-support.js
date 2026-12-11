import request from './request'

const conversations = '/fan/platform-conversations'

export const getPlatformUnreadCount = () =>
  request.get(`${conversations}/unread-count`)

export const openPlatformConversation = (orderId) =>
  request.post(conversations, { orderId })

export const getPlatformConversations = (page = 0) =>
  request.get(conversations, { params: { page, size: 20 } })

export const getPlatformConversation = (id) =>
  request.get(`${conversations}/${id}`)

export const getPlatformMessages = (id, beforeId) =>
  request.get(`${conversations}/${id}/messages`, { params: { beforeId, size: 30 } })

export const sendPlatformMessage = (id, body, clientMessageId) =>
  request.post(`${conversations}/${id}/messages`, { body, clientMessageId })

export const markPlatformMessagesRead = (id, messageId) =>
  request.post(`${conversations}/${id}/read`, { messageId })

export const handoffPlatformConversation = (id) =>
  request.post(`${conversations}/${id}/handoff`)

export const applyForRefundIntervention = (id, requestId) =>
  request.post(`${conversations}/${id}/refund-intervention`, null, { params: { requestId } })
