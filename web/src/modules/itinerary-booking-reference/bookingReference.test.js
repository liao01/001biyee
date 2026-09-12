import { describe, expect, it, vi } from 'vitest'

import { createBookingReference } from './bookingReference.js'

const itinerary = () => ({
  id: '10', version: 3, startDate: '2026-09-01', endDate: '2026-09-02', baseCurrency: 'CNY',
  destinations: [{ name: '杭州' }], days: [{ id: '30', date: '2026-09-01' }],
})

describe('预订参考状态逻辑', () => {
  it('按类别验证查询条件，并将行程日期和目的地作为安全默认值', () => {
    const booking = createBookingReference({ itinerary: itinerary(), api: {}, uuid: vi.fn() })

    expect(booking.state.query).toMatchObject({
      type: 'HOTEL', dayId: '30', destination: '杭州', startDate: '2026-09-01', endDate: '2026-09-02', limit: 10,
    })
    booking.state.query.type = 'FLIGHT'
    expect(booking.validateSearch()).toContain('出发地')
    booking.state.query.origin = '上海'
    expect(booking.validateSearch()).toBe('')
  })

  it('外部候选失败重试复用同一幂等命令，成功后只通知父组件重读', async () => {
    const confirmation = vi.fn()
      .mockRejectedValueOnce(new Error('网络暂不可用'))
      .mockResolvedValueOnce({ referenceId: '90', itemId: '91', version: 4, replayed: true })
    const uuid = vi.fn(() => '00000000-0000-0000-0000-000000002060')
    const booking = createBookingReference({ itinerary: itinerary(), api: { confirm: confirmation }, uuid })
    const candidate = { candidateToken: 'signed', title: '杭州酒店' }

    await expect(booking.confirmExternal(candidate)).rejects.toThrow('网络暂不可用')
    await expect(booking.confirmExternal(candidate)).resolves.toMatchObject({ referenceId: '90', replayed: true })
    expect(confirmation).toHaveBeenCalledTimes(2)
    expect(confirmation.mock.calls.map((call) => call[1].commandId)).toEqual([uuid(), uuid()])
    expect(booking.state.confirmation).toBeNull()
  })

  it('手工输入只在无可用来源时生成供应商无关的确认载荷', async () => {
    const confirmManual = vi.fn().mockResolvedValue({ referenceId: '90', itemId: '91', version: 4, replayed: false })
    const booking = createBookingReference({ itinerary: itinerary(), api: { confirmManual }, uuid: () => 'manual-command' })
    booking.state.response = { status: 'MANUAL_REQUIRED', items: [], stale: false }
    Object.assign(booking.state.manual, {
      type: 'HOTEL', title: '西湖边酒店', placeName: '杭州', referencePrice: '688.00', currency: 'cny',
    })

    await booking.confirmManual()

    expect(confirmManual).toHaveBeenCalledWith('10', {
      commandId: 'manual-command', expectedVersion: 3, dayId: '30',
      reference: expect.objectContaining({ type: 'HOTEL', title: '西湖边酒店', referencePrice: 688, currency: 'CNY' }),
    })
  })
})
