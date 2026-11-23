import assert from 'node:assert/strict'
import { readFile } from 'node:fs/promises'
import test from 'node:test'

test('admin portal uses the community color palette', async () => {
  const styles = await readFile(new URL('../src/style.css', import.meta.url), 'utf8')
  assert.match(styles, /background:\s*#f1f2f5/)
  assert.match(styles, /background:\s*#40516e/)
  assert.match(styles, /color:\s*#e5665c/)
})
