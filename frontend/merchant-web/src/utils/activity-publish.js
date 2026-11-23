export function validatePublishSchedule(startValue, endValue, now = Date.now()) {
  const start = new Date(startValue).getTime()
  const end = new Date(endValue).getTime()
  if (!Number.isFinite(start) || !Number.isFinite(end)) return '请填写开售时间和结束时间'
  if (start <= now) return '开售时间必须晚于当前时间'
  if (end <= start) return '结束时间必须晚于开售时间'
  return ''
}
