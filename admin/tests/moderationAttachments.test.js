import test from 'node:test'
import assert from 'node:assert/strict'
import { createAttachmentLoader } from '../src/utils/moderationAttachments.js'

test('requests authenticated-client blobs and releases previews on replacement and close', async () => {
  const calls = [], revoked = []
  const client = { get: async (...args) => { calls.push(args); return { data: new Blob(['image'], { type: 'image/png' }) } } }
  let next = 0
  const loader = createAttachmentLoader(client, '/review', { createObjectURL: () => `blob:${++next}`, revokeObjectURL: url => revoked.push(url) })
  assert.deepEqual(await loader.load('a/b', 1), [{ index: 0, url: 'blob:1' }])
  assert.deepEqual(calls[0], ['/review/cases/a%2Fb/attachments/0', { responseType: 'blob' }])
  await loader.load('b', 1)
  loader.clear()
  assert.deepEqual(revoked, ['blob:1', 'blob:2'])
})

test('reports failures and ignores responses arriving after selection changes', async () => {
  let finish
  const client = { get: () => new Promise(resolve => { finish = resolve }) }
  const created = []
  const loader = createAttachmentLoader(client, '/review', { createObjectURL: () => created.push('created'), revokeObjectURL: () => {} })
  const pending = loader.load('old', 1)
  loader.clear()
  finish({ data: new Blob(['image'], { type: 'image/png' }) })
  assert.equal(await pending, null)
  assert.deepEqual(created, [])
  const failing = createAttachmentLoader({ get: async () => { throw new Error('denied') } }, '/review')
  assert.deepEqual(await failing.load('new', 1), [{ index: 0, error: true }])
})

test('honors server preview capability while preserving actual attachment count', async () => {
  let requests = 0
  const loader = createAttachmentLoader({ get: async () => { requests++; return { data: new Blob(['x'], { type: 'image/png' }) } } }, '/review', { createObjectURL: () => 'blob:1', revokeObjectURL: () => {} })
  const unavailable = { id: 'a', attachmentCount: 2, attachmentsAvailable: false }
  assert.deepEqual(await loader.loadCase(unavailable), [])
  assert.equal(unavailable.attachmentCount, 2)
  assert.equal(requests, 0)
  assert.deepEqual(await loader.loadCase({ id: 'b', attachmentCount: 1, attachmentsAvailable: true }), [{ index: 0, url: 'blob:1' }])
  assert.equal(requests, 1)
  loader.clear()
})
