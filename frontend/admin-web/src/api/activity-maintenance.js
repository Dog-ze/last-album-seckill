import request from './request.js'

export const getActivityMaintenance = activityId =>
  request.get(`/admin/activities/${activityId}/maintenance`)

export const updateActivityMaintenance = (activityId, data) =>
  request.post(`/admin/activities/${activityId}/maintenance`, data)
