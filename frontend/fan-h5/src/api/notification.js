import request from './request'

export const getMyNotifications = ({ unreadOnly = false, page = 0, size = 20 } = {}) =>
  request.get('/fan/notifications', { params: { unreadOnly, page, size } })

export const getUnreadNotificationCount = () => request.get('/fan/notifications/unread-count')

export const markNotificationRead = (id) => request.post(`/fan/notifications/${id}/read`)

export const markAllNotificationsRead = () => request.post('/fan/notifications/read-all')

export const markAllMessagesRead = () => request.post('/fan/messages/read-all')
