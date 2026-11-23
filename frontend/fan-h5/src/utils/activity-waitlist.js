/** 我的候补接口按 joinedAt 倒序返回，取当前活动最近的记录。 */
export function findLatestActivityWaitlist(entries, activityId) {
  if (!Array.isArray(entries)) throw new Error('候补记录返回格式异常')
  return entries.find(entry => String(entry.activityId) === String(activityId)) || null
}
