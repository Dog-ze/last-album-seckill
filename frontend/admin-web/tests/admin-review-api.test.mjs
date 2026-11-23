import assert from 'node:assert/strict'
import { readFile } from 'node:fs/promises'
import test from 'node:test'

test('admin API exports album and activity review methods', async () => {
  const source = await readFile(
    new URL('../src/api/admin.js', import.meta.url),
    'utf8',
  )

  for (const methodName of [
    'getPendingAlbums',
    'approveAlbum',
    'rejectAlbum',
    'getPendingActivities',
    'approveActivity',
    'rejectActivity',
  ]) {
    assert.match(source, new RegExp(`export const ${methodName}\\s*=`))
  }
})
