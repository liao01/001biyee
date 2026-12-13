import { describe, expect, it, vi } from 'vitest'
import { startApp } from './appStartup.js'

const fakeApp = (events) => ({
  use: vi.fn(() => { events.push('router-installed') }),
  mount: vi.fn(() => { events.push('mounted') }),
})

describe('startApp', () => {
  it('installs the router only after the session is restored so the first guard sees the member', async () => {
    const events = []
    let resolveRestore
    const session = { restore: vi.fn(() => new Promise((resolve) => { resolveRestore = resolve })) }
    const app = fakeApp(events)
    const started = startApp({ app, router: {}, session })
    await Promise.resolve()
    expect(events).toEqual([])
    events.push('restored')
    resolveRestore(true)
    await started
    expect(events).toEqual(['restored', 'router-installed', 'mounted'])
  })

  it('still starts the app when restoring the session fails', async () => {
    const events = []
    const app = fakeApp(events)
    await expect(startApp({ app, router: {}, session: { restore: () => Promise.reject(new Error('offline')) } }))
      .rejects.toThrow('offline')
    expect(events).toEqual(['router-installed', 'mounted'])
  })
})
