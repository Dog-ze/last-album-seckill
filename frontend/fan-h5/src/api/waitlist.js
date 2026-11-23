import request from './request'

export const joinWaitlist = (activityId) =>
  request.post(`/activities/${activityId}/waitlist`)

export const getMyWaitlist = () => request.get('/waitlist/me')

export const leaveWaitlist = (activityId) =>
  request.delete(`/activities/${activityId}/waitlist`)
