import assert from 'node:assert/strict'
import { readFile } from 'node:fs/promises'
import test from 'node:test'

test('merchant portal uses the community color palette', async () => {
  const styles = await readFile(new URL('../src/style.css', import.meta.url), 'utf8')
  assert.match(styles, /background:\s*#f1f2f5/)
  assert.match(styles, /background:\s*#40516e/)
  assert.match(styles, /color:\s*#e5665c/)
})

test('merchant workspace provides a layered operations layout', async () => {
  const styles = await readFile(new URL('../src/style.css', import.meta.url), 'utf8')
  const albumView = await readFile(new URL('../src/views/AlbumManagementView.vue', import.meta.url), 'utf8')

  assert.match(styles, /\.workspace-banner/)
  assert.match(styles, /\.form-step/)
  assert.match(styles, /\.album-cover-placeholder/)
  assert.match(albumView, /workspace-banner/)
  assert.match(albumView, /album-cover-placeholder/)
})

test('merchant workspace prevents horizontal overflow and adapts to narrow windows', async () => {
  const styles = await readFile(new URL('../src/style.css', import.meta.url), 'utf8')

  assert.doesNotMatch(styles, /body\s*\{\s*min-width:\s*900px/)
  assert.match(styles, /html, body, #app\s*\{[^}]*overflow-x:\s*hidden/)
  assert.match(styles, /@media \(max-width:\s*760px\)/)
})
