import request from './request.js'

export const getActivityRepairPlan = activityId =>
  request.get(`/admin/activities/${activityId}/repair-plan`)
