import test from 'node:test'
import assert from 'node:assert/strict'
import { readFile } from 'node:fs/promises'
import { appPath } from '../src/utils/appPath.js'

test('page paths keep the deployment prefix', () => {
  assert.equal(appPath('/home', '/travel-admin/'), '/travel-admin/home')
  assert.equal(appPath('home', '/travel-admin'), '/travel-admin/home')
  assert.equal(appPath('/home', '/'), '/home')
  assert.equal(appPath('/home', ''), '/home')
})

test('login redirect does not use a root-absolute page path', async () => {
  const source = await readFile(new URL('../src/view/login.vue', import.meta.url), 'utf8')
  assert.doesNotMatch(source, /location\.href\s*=\s*['"`]\//)
  assert.match(source, /location\.href\s*=\s*appPath\('\/home'\)/)
})
