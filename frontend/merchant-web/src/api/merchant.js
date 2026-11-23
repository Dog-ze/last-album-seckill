import request from './request'

export const applyMerchant = (data) => request.post('/merchant-onboarding/apply', data)
export const login = (data) => request.post('/auth/login', data)
export const logout = () => request.post('/auth/logout')
export const getApplication = () => request.get('/merchant-applications/me')
export const resubmitApplication = (data) => request.put('/merchant-applications/me', data)
export const getActivationNotice = () => request.get('/merchant-applications/activation-notice')
export const activateMerchant = () => request.post('/merchant-applications/activate')
export const getMerchantProfile = () => request.get('/merchant/me')

// ===== 阶段 2：专辑管理 =====

// 创建专辑草稿
export const createAlbum = (data) => request.post('/merchant/albums', data)

// 修改草稿或已驳回的专辑
export const updateAlbum = (albumId, data) =>
  request.put(`/merchant/albums/${albumId}`, data)

// 上传本地选择的专辑封面图片
export const uploadAlbumCover = (file) => {
  const formData = new FormData()
  formData.append('file', file)
  return request.post('/merchant/uploads/covers', formData)
}

// 查询当前商家的专辑列表
export const getMyAlbums = (page = 0) => request.get('/merchant/albums', { params: { page, size: 50 } })

// 提交专辑审核
export const submitAlbumReview = (albumId) =>
  request.post(`/merchant/albums/${albumId}/submit-review`)

// 下架审核通过且没有关联活动的专辑
export const offShelfAlbum = (albumId) =>
  request.post(`/merchant/albums/${albumId}/off-shelf`)

// ===== 阶段 2：抢购活动管理 =====

// 创建活动草稿
export const createActivity = (data) => request.post('/merchant/activities', data)

// 查询当前商家的活动列表
export const getMyActivities = (page = 0) => request.get('/merchant/activities', { params: { page, size: 50 } })

// 修改草稿或已驳回的活动
export const updateActivity = (activityId, data) =>
  request.put(`/merchant/activities/${activityId}`, data)

// 提交活动审核
export const submitActivityReview = (activityId) =>
  request.post(`/merchant/activities/${activityId}/submit-review`)

// 发布审核通过的活动，并初始化 Redis 库存
export const publishActivity = (activityId, data) =>
  request.post(`/merchant/activities/${activityId}/publish`, data)
