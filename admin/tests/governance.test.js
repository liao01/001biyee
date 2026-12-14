import test from 'node:test'
import assert from 'node:assert/strict'
import { createGovernanceClient } from '../src/utils/governance.js'

test('忽略过期的证据响应，重试同一处置保留命令编号', async () => {
  const sent=[]
  let release
  const client=createGovernanceClient({
    get: path=>path.endsWith('/first') ? new Promise(resolve=>{ release=resolve })
      : Promise.resolve({data:{success:true,content:{title:'second'}}}),
    post:async (path,body)=>{ sent.push([path,body]); if (sent.length===1) throw new Error('lost'); return {status:204} },
  }, '/review')
  const first=client.read('first')
  assert.deepEqual(await client.read('second'),{title:'second'})
  release({data:{success:true,content:{title:'first'}}})
  assert.equal(await first,null)
  await assert.rejects(client.resolve('second','UPHOLD','理由'))
  await client.resolve('second','UPHOLD','理由')
  assert.deepEqual(sent[0],sent[1])
  assert.equal(sent[1][0],'/review/second/resolution')
  assert.equal(sent[1][1].reason,'理由')
  assert.ok(sent[1][1].commandId)
})
