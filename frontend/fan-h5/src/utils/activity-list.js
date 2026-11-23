export function createActivityList(state, fetchPage) {
  let version = 0

  async function search(keyword) {
    const requestVersion = ++version
    state.keyword = keyword.trim()
    state.items = []
    state.page = 0
    state.totalPages = 0
    state.total = 0
    state.error = ''
    state.loading = true
    state.loadingMore = false
    try {
      const { data } = await fetchPage({ keyword: state.keyword, page: 0, size: 10 })
      if (requestVersion !== version) return
      state.items = data.items || []
      state.page = data.page
      state.totalPages = data.totalPages
      state.total = data.totalElements
    } catch (error) {
      if (requestVersion === version) state.error = error.message || '活动加载失败，请稍后重试'
    } finally {
      if (requestVersion === version) state.loading = false
    }
  }

  async function loadMore() {
    if (state.loading || state.loadingMore || state.page + 1 >= state.totalPages) return
    const requestVersion = version
    state.loadingMore = true
    state.error = ''
    try {
      const { data } = await fetchPage({ keyword: state.keyword, page: state.page + 1, size: 10 })
      if (requestVersion !== version) return
      state.items = [...state.items, ...(data.items || [])]
      state.page = data.page
      state.totalPages = data.totalPages
      state.total = data.totalElements
    } catch (error) {
      if (requestVersion === version) state.error = error.message || '加载更多失败，请稍后重试'
    } finally {
      if (requestVersion === version) state.loadingMore = false
    }
  }
  return { search, loadMore }
}
