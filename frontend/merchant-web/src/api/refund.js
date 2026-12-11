import request from './request'

export function getPendingRefundReminder() {
  return request.get('/merchant/refund-requests/pending-reminder')
}

export function getRefundRequests({ page, size, status }) {
  return request.get('/merchant/refund-requests', {
    params: { page, size, status: status || undefined },
  })
}

export function decideRefundRequest(id, decision, reason) {
  return request.post(`/merchant/refund-requests/${id}/decision`, { decision, reason })
}
