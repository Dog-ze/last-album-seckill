/** 管理维护操作的异步状态；旧活动请求不能覆盖当前活动。 */
export function createActivityMaintenanceController({ state, getMaintenance, updateMaintenance }) {
  Object.assign(state, {
    activityId: null, data: null, loading: false, submitting: false, error: '', success: '',
  })
  let version = 0
  let disposed = false
  const current = token => !disposed && token === version
  function readResponse(response, id) {
    const data = response?.data
    if (!data || String(data.activityId) !== String(id)
      || typeof data.maintenanceEnabled !== 'boolean') {
      throw new Error('维护状态返回异常，请重新读取')
    }
    return data
  }

  async function load(id) {
    if (disposed) return
    const token = ++version
    Object.assign(state, {
      activityId: id, data: null, loading: false, submitting: false, error: '', success: '',
    })
    if (id == null) return
    if (!/^[1-9]\d*$/.test(String(id))) {
      state.error = '活动编号无效'
      return
    }
    state.loading = true
    try {
      const response = await getMaintenance(id)
      if (current(token)) state.data = readResponse(response, id)
    } catch (error) {
      if (current(token)) state.error = error.message || '读取维护状态失败'
    } finally {
      if (current(token)) state.loading = false
    }
  }

  async function submit(enabled, reason = '') {
    if (disposed || state.loading || state.submitting || !state.data) return false
    state.error = ''
    state.success = ''
    const trimmed = String(reason).trim()
    if (typeof enabled !== 'boolean') {
      state.error = '请选择维护操作'
      return false
    }
    if (enabled && (!trimmed || trimmed.length > 500)) {
      state.error = !trimmed ? '请填写维护原因' : '维护原因不能超过500字'
      return false
    }

    const token = version
    const id = state.activityId
    state.submitting = true
    let submitted = false
    try {
      await updateMaintenance(id, enabled ? { enabled, reason: trimmed } : { enabled })
      if (!current(token)) return false
      submitted = true
      state.data = null
      state.success = '操作已提交，请刷新维护状态确认结果'
      const response = await getMaintenance(id)
      if (!current(token)) return false
      state.data = readResponse(response, id)
      if (state.data.maintenanceEnabled !== enabled) {
        state.success = ''
        state.error = '最新维护状态与本次操作不同，请核对后再操作'
        return false
      }
      state.success = enabled ? '已开启维护，新抢购和加入候补已暂停' : '已关闭维护，继续按活动原有规则参与'
      return true
    } catch (error) {
      if (current(token)) {
        state.data = null
        state.error = submitted
          ? `最新维护状态读取失败：${error.message || '请重试'}`
          : `操作结果尚未确认，请刷新维护状态后再操作：${error.message || '请求失败'}`
      }
      return false
    } finally {
      if (current(token)) state.submitting = false
    }
  }

  function dispose() { disposed = true; version++ }
  return { load, submit, dispose }
}
