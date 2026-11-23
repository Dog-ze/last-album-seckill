import assert from 'node:assert/strict'
import { readFile } from 'node:fs/promises'
import test from 'node:test'

test('merchant API exports album and activity management methods', async () => {
  const source = await readFile(
    new URL('../src/api/merchant.js', import.meta.url),
    'utf8',
  )

  for (const methodName of [
    'createAlbum',
    'uploadAlbumCover',
    'getMyAlbums',
    'offShelfAlbum',
    'submitAlbumReview',
    'createActivity',
    'getMyActivities',
    'updateActivity',
    'submitActivityReview',
    'publishActivity',
  ]) {
    assert.match(source, new RegExp(`export const ${methodName}\\s*=`))
  }
})
