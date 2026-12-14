import test from 'node:test'
import assert from 'node:assert/strict'
import { createModerationQueue } from '../src/utils/moderationQueue.js'

test('requests formal state and cursor, or defaults to first pending page', async () => {
  const calls = []
  const queue = createModerationQueue({ get: async (...args) => { calls.push(args); return { data: { success: true, content: { items: [], nextCursor: null } } } } }, '/review')
  await queue.load('', null)
  await queue.load('APPROVED', 'next')
  assert.deepEqual(calls, [['/review/cases', { params: { limit: 50 } }], ['/review/cases', { params: { limit: 50, state: 'APPROVED', cursor: 'next' } }]])
})

test('ignores late results and rejects malformed responses', async () => {
  let finish
  const queue = createModerationQueue({ get: () => new Promise(resolve => { finish = resolve }) }, '/review')
  const pending = queue.load('PENDING')
  queue.invalidate()
  finish({ data: { success: true, content: { items: [] } } })
  assert.equal(await pending, null)
  const invalid = createModerationQueue({ get: async () => ({ data: { success: true, content: [] } }) }, '/review')
  await assert.rejects(() => invalid.load(''))
})
