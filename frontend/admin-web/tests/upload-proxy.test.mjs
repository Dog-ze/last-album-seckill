import assert from 'node:assert/strict'
import { readFile } from 'node:fs/promises'
import test from 'node:test'

test('admin portal forwards uploaded cover requests to the backend', async () => {
  const config = await readFile(new URL('../vite.config.js', import.meta.url), 'utf8')

  assert.match(config, /'\/uploads':\s*\{[\s\S]*target:\s*'http:\/\/localhost:8080'/)
})
