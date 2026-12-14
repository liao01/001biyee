import { afterEach, describe, expect, it, vi } from 'vitest'
import axios from 'axios'
import { buildApiUrl, configureGlobalAxios, normalizeBaseUrl } from './baseUrl.js'

describe('deployment API base', () => {
  afterEach(() => {
    vi.unstubAllEnvs()
    vi.resetModules()
  })

  it.each(['  /business///  ', '/', ''])('账号请求与资源地址使用相同的前缀 %j', async (base) => {
    vi.stubEnv('VITE_BASE_URL', base)
    vi.resetModules()
    const { default: request } = await import('./request.js')
    const path = '/lyw/web/member/login'
    expect(request.getUri({ url: path })).toBe(buildApiUrl(path, base))
  })

  it('normalizes the configured prefix and joins legacy routes', () => {
    expect(normalizeBaseUrl('/business/')).toBe('/business')
    expect(buildApiUrl('/lyw/web/post/categories', '/business/'))
      .toBe('/business/lyw/web/post/categories')
  })

  it('keeps an explicitly built API URL from receiving the prefix twice', () => {
    const client = axios.create({ baseURL: '/business' })

    configureGlobalAxios(client)

    expect(client.getUri({ url: buildApiUrl('/lyw/web/post/categories', '/business') }))
      .toBe('/business/lyw/web/post/categories')
  })
})
