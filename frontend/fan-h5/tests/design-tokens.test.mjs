import assert from 'node:assert/strict'
import { readFile } from 'node:fs/promises'
import test from 'node:test'

test('fan theme keeps the music-community visual language', async () => {
  const styles = await readFile(new URL('../src/style.css', import.meta.url), 'utf8')

  assert.match(styles, /--fan-base:\s*#f1f2f5/)
  assert.match(styles, /--fan-ink:\s*#1e2430/)
  assert.match(styles, /background-image:\s*url\(['"]\.\/assets\/community-albums\.png/)
  assert.match(styles, /--fan-accent:\s*#e5665c/)
  assert.match(styles, /border-radius:\s*16px/)
})

test('activity page uses a compact layout on 430px-wide phones', async () => {
  const styles = await readFile(new URL('../src/style.css', import.meta.url), 'utf8')

  assert.match(styles, /@media \(max-width: 430px\)/)
  assert.match(styles, /\.fan-activity-cover\s*\{[^}]*width:\s*76px/)
  assert.match(styles, /\.fan-countdown-card strong\s*\{[^}]*font-size:\s*24px/)
})

test('fan page keeps button decoration within its bounds instead of masking overflow', async () => {
  const styles = await readFile(new URL('../src/style.css', import.meta.url), 'utf8')

  assert.doesNotMatch(styles, /\.primary-button::after\s*\{[^}]*right:\s*-4px/)
  assert.doesNotMatch(styles, /overflow-x:\s*hidden/)
})

test('fan pages do not disable horizontal gestures as a substitute for width fixes', async () => {
  const styles = await readFile(new URL('../src/style.css', import.meta.url), 'utf8')

  assert.doesNotMatch(styles, /overscroll-behavior-x:\s*none/)
  assert.doesNotMatch(styles, /touch-action:\s*pan-y/)
})
