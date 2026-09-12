import { describe, expect, it } from 'vitest'

import { createBookingReferenceHttp } from './bookingReferenceHttp.js'

describe('预订参考 HTTP 适配器', () => {
  it('只调用正式端点、保留共享身份客户端并规范化内部 ID', async () => {
    const calls = []
    const http = { request: async (config) => {
      calls.push(config)
      return { data: { success: true, content: { referenceId: 9007199254740991n, itemId: 8, version: 2 } } }
    } }
    const api = createBookingReferenceHttp(http)
    const query = { type: 'HOTEL', destination: '杭州', startDate: '2026-09-01', dayId: '30' }
    const external = { commandId: 'cmd-1', expectedVersion: 1, dayId: '30', candidateToken: 'signed' }
    const manual = { commandId: 'cmd-2', expectedVersion: 1, dayId: '30', reference: { type: 'HOTEL', title: '手工酒店' } }

    await api.search('10', query)
    await api.list('10')
    expect(await api.confirm('10', external)).toEqual({ referenceId: '9007199254740991', itemId: '8', version: 2 })
    await api.confirmManual('10', manual)

    expect(calls).toEqual([
      { method: 'get', url: '/lyw/web/itineraries/10/booking-references/search', params: query },
      { method: 'get', url: '/lyw/web/itineraries/10/booking-references' },
      { method: 'post', url: '/lyw/web/itineraries/10/booking-references/confirm', data: external },
      { method: 'post', url: '/lyw/web/itineraries/10/booking-references/manual', data: manual },
    ])
  })

  it('把服务端稳定错误转换为无秘密的前端错误', async () => {
    const error = new Error('provider details must not leak')
    error.response = {
      status: 409,
      data: { success: false, message: '行程已被更新，请重新加载', content: { errorCode: 'IDEMPOTENCY_CONFLICT' } },
    }
    const api = createBookingReferenceHttp({ request: async () => { throw error } })

    await expect(api.confirm('10', {})).rejects.toMatchObject({
      name: 'BookingReferenceHttpError', status: 409, errorCode: 'IDEMPOTENCY_CONFLICT',
    })
  })
})
