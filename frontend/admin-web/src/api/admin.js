import request from './request'

export const login = (data) => request.post('/auth/login', data)
export const logout = () => request.post('/auth/logout')
export const getPendingMerchants = (page = 0) => request.get('/admin/merchant-applications', { params: { status: 'PENDING_REVIEW', page, size: 50 } })
export const getPendingMerchantCount = () => request.get('/admin/merchant-applications/count')
export const getDashboardRegistrations = () => request.get('/admin/dashboard/registrations')
export const approveMerchant = (merchantId) => request.post(`/admin/merchant-applications/${merchantId}/approve`)
export const rejectMerchant = (merchantId, reason) => request.post(`/admin/merchant-applications/${merchantId}/reject`, { reason })

// ===== 阶段 2：专辑审核 =====

export const getPendingAlbums = (page = 0) =>
  request.get('/admin/albums', { params: { status: 'PENDING_REVIEW', page, size: 50 } })

export const approveAlbum = (albumId) =>
  request.post(`/admin/albums/${albumId}/approve`)

export const rejectAlbum = (albumId, reason) =>
  request.post(`/admin/albums/${albumId}/reject`, { reason })

// ===== 阶段 2：活动审核 =====

export const getPendingActivities = (page = 0) =>
  request.get('/admin/activities', { params: { status: 'PENDING_REVIEW', page, size: 50 } })

export const approveActivity = (activityId) =>
  request.post(`/admin/activities/${activityId}/approve`)

export const rejectActivity = (activityId, reason) =>
  request.post(`/admin/activities/${activityId}/reject`, { reason })
