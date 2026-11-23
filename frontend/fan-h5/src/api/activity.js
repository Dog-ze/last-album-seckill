import request from './request'

export const getActivityList = (params = {}) => request.get('/activities', { params })

export const getActivityDetail = (activityId) => request.get(`/activities/${activityId}`)

export const getCurrentActivity = () => request.get('/activities/current')

export const getActivityStatus = (activityId) =>
  request.get(`/activities/${activityId}/status`)

export const seckill = (activityId) =>
  request.post(`/activities/${activityId}/seckill`)

export const getSeckillResult = (requestId) =>
  request.get(`/seckill/results/${requestId}`)
