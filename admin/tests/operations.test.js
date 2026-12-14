import test from 'node:test'
import assert from 'node:assert/strict'
import { createOperations } from '../src/utils/operations.js'

test('dashboard requires a valid authenticated response and uses the supplied root', async () => {
  const snapshot = { tasks: [], calls: [], risks: [], actions: {} }
  let success = true
  const client = createOperations({ get: async url => {
    assert.equal(url, '/lyw/admin/operations')
    return { data: { success, content: snapshot } }
  } }, '/lyw/admin/operations')
  assert.deepEqual(await client.read(), snapshot)
  success = false
  await assert.rejects(() => client.read())
})

test('ambiguous response preserves command ID, new version requires a fresh command', async () => {
  const calls = []
  const client = createOperations({ post: async (url, body) => {
    calls.push({ url, body })
    if (calls.length === 1) throw new Error('lost response')
    return { status: 204 }
  } }, '/ops')
  const task = { id: 'job', version: 6, actions: ['RETRY'] }
  await assert.rejects(() => client.decide(task, 'TERMINATE'))
  await assert.rejects(() => client.decide(task, 'RETRY'))
  await client.decide(task, 'RETRY')
  assert.equal(calls[0].url, '/ops/tasks/job/decisions')
  assert.equal(calls[0].body.expectedVersion, 6)
  assert.equal(calls[0].body.action, 'RETRY')
  assert.ok(calls[0].body.commandId)
  assert.deepEqual(calls[0], calls[1])
  await client.decide({ ...task, version: 8 }, 'RETRY')
  assert.notEqual(calls[2].body.commandId, calls[1].body.commandId)
})
