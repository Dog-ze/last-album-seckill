import request from './request'

const base = '/admin/fan-support'
const thread = (id) => `${base}/conversations/${id}`

export const getFanSupportUnread = () =>
  request.get(`${base}/unread-count`)

export const getFanSupportConversations = (page = 0) =>
  request.get(`${base}/conversations`, { params: { page, size: 20 } })

export const getFanSupportConversation = (id) =>
  request.get(thread(id))

export const getFanSupportMessages = (id, beforeId) =>
  request.get(`${thread(id)}/messages`, { params: { beforeId, size: 30 } })

export const claimFanSupportConversation = (id) =>
  request.post(`${thread(id)}/claim`)

export const markFanSupportRead = (id, messageId) =>
  request.post(`${thread(id)}/read`, { messageId })

export const sendFanSupportReply = (id, body, clientMessageId) =>
  request.post(`${thread(id)}/messages`, { body, clientMessageId })

export const releaseFanSupportConversation = (id) =>
  request.post(`${thread(id)}/release`)

