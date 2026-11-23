import test from 'node:test'
import assert from 'node:assert/strict'
import { createActivityList } from '../src/utils/activity-list.js'

test('searches, paginates and ignores an outdated response', async () => {
  let resolveOld
  const calls = []
  const fetchPage = (params) => {
    calls.push(params)
    if (params.keyword === 'old') return new Promise((resolve) => { resolveOld = resolve })
    return Promise.resolve({ data: { items: [{ activityId: params.page + 1 }], page: params.page, totalPages: 2, totalElements: 2 } })
  }
  const state = { items: [], loading: false, loadingMore: false, error: '', page: 0, totalPages: 0, total: 0, keyword: '' }
  const list = createActivityList(state, fetchPage)
  const old = list.search(' old ')
  await list.search(' new ')
  resolveOld({ data: { items: [{ activityId: 99 }], page: 0, totalPages: 1, totalElements: 1 } })
  await old
  assert.deepEqual(state.items, [{ activityId: 1 }])
  await list.loadMore()
  assert.deepEqual(state.items, [{ activityId: 1 }, { activityId: 2 }])
  assert.deepEqual(calls.at(-1), { keyword: 'new', page: 1, size: 10 })
})

test('retains existing results and supports retry after a next-page failure', async () => {
  let fail = true
  const state = { items: [], loading: false, loadingMore: false, error: '', page: 0, totalPages: 0, total: 0, keyword: '' }
  const list = createActivityList(state, async ({ page }) => {
    if (page === 1 && fail) throw new Error('网络错误')
    return { data: { items: [{ activityId: page + 1 }], page, totalPages: 2, totalElements: 2 } }
  })
  await list.search('')
  await list.loadMore()
  assert.equal(state.error, '网络错误')
  assert.equal(state.items.length, 1)
  fail = false
  await list.loadMore()
  assert.equal(state.items.length, 2)
  assert.equal(state.error, '')
})
