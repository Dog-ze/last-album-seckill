import assert from 'node:assert/strict'
import { readFile } from 'node:fs/promises'
import test from 'node:test'

test('merchant portal provides an album management page and protected route', async () => {
  const [routerSource, pageSource] = await Promise.all([
    readFile(new URL('../src/router/index.js', import.meta.url), 'utf8'),
    readFile(new URL('../src/views/AlbumManagementView.vue', import.meta.url), 'utf8'),
  ])

  assert.match(routerSource, /path:\s*'\/albums'/)
  assert.match(routerSource, /requiresMerchant:\s*true/)
  assert.match(pageSource, /createAlbum/)
  assert.match(pageSource, /getMyAlbums/)
  assert.match(pageSource, /updateAlbum/)
  assert.match(pageSource, /uploadAlbumCover/)
  assert.match(pageSource, /submitAlbumReview/)
  assert.match(pageSource, /offShelfAlbum/)
  assert.match(pageSource, /创建专辑草稿/)
  assert.match(pageSource, /保存修改/)
  assert.match(pageSource, /选择图片/)
  assert.match(pageSource, /设置专辑曲目/)
  assert.match(pageSource, /trackDrawerOpen/)
  assert.match(pageSource, /保存曲目设置/)
  assert.match(pageSource, /下架专辑/)
  assert.match(pageSource, /保存修改并提交审核/)
  assert.match(pageSource, /不保存，提交原版本/)
  assert.match(pageSource, /reviewDialogOpen/)
  assert.match(pageSource, /reviewDialogError/)
  assert.match(pageSource, /class="review-dialog-error"/)
})
