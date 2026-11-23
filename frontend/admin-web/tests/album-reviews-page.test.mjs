import assert from 'node:assert/strict'
import { readFile } from 'node:fs/promises'
import test from 'node:test'

test('admin portal provides an album review page and protected route', async () => {
  const [routerSource, layoutSource, pageSource, styleSource] = await Promise.all([
    readFile(new URL('../src/router/index.js', import.meta.url), 'utf8'),
    readFile(new URL('../src/components/AdminLayout.vue', import.meta.url), 'utf8'),
    readFile(new URL('../src/views/AlbumReviewsView.vue', import.meta.url), 'utf8'),
    readFile(new URL('../src/style.css', import.meta.url), 'utf8'),
  ])

  assert.match(routerSource, /path:\s*'\/album-reviews'/)
  assert.match(routerSource, /requiresAdmin:\s*true/)
  assert.match(layoutSource, /to="\/album-reviews"/)
  assert.match(pageSource, /getPendingAlbums/)
  assert.match(pageSource, /approveAlbum/)
  assert.match(pageSource, /rejectAlbum/)
  assert.match(pageSource, /album-review-actions/)
  assert.match(pageSource, /approve-button/)
  assert.match(pageSource, /reject-button/)
  assert.match(styleSource, /\.album-review-actions/)
  assert.match(pageSource, /查看曲目/)
  assert.match(pageSource, /trackDrawerOpen/)
  assert.match(pageSource, /admin-track-drawer/)
  assert.match(styleSource, /\.track-review-link/)
})
