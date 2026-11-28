import { mount, flushPromises } from '@vue/test-utils'
import { describe, expect, it, vi } from 'vitest'
import ItineraryExecutionPanel from './ItineraryExecutionPanel.vue'

describe('ItineraryExecutionPanel', () => {
  it('shows today’s plan and records an actual visit without changing the plan', async () => {
    const api = {
      overview: vi.fn().mockResolvedValue({
        today: '2026-10-01', timeZone: 'Asia/Shanghai', inProgress: true,
        planned: [{ itemId: '300', title: '计划西湖', placeName: '确认地点：西湖东', date: '2026-10-01' }],
        visits: [],
      }),
      create: vi.fn().mockResolvedValue({ id: '400', replayed: false }),
    }
    const wrapper = mount(ItineraryExecutionPanel, {
      props: { itineraryId: '100', api, disabled: false, status: 'IN_PROGRESS',
        expenseApi: { overview: vi.fn().mockResolvedValue({ baseCurrency: 'CNY', categories: [{ value: 'FOOD', label: '餐饮' }] }) } },
    })
    await flushPromises()
    expect(wrapper.text()).toContain('计划西湖')
    expect(wrapper.text()).toContain('确认地点：西湖东')
    await wrapper.get('#execution-plan').setValue('300')
    await wrapper.get('#execution-place').setValue('西湖东')
    await wrapper.get('#execution-visited').setValue('2026-10-01T10:00')
    await wrapper.get('#execution-experience').setValue('湖边散步')
    await wrapper.get('form').trigger('submit')
    await flushPromises()
    expect(api.create).toHaveBeenCalledOnce()
    expect(api.create.mock.calls[0][1]).toMatchObject({
      plannedItemId: '300', placeName: '西湖东', experience: '湖边散步',
      visitedAt: expect.any(String),
    })
    expect(api.overview).toHaveBeenCalledTimes(2)
  })

  it('sends a personal actual expense with the same idempotency key as the visit', async () => {
    const api = { overview: vi.fn().mockResolvedValue({ planned: [], visits: [], inProgress: true }), create: vi.fn().mockResolvedValue({}) }
    const expenseApi = { overview: vi.fn().mockResolvedValue({ baseCurrency: 'CNY', categories: [{ value: 'FOOD', label: '餐饮' }] }) }
    const wrapper = mount(ItineraryExecutionPanel, { props: { itineraryId: '100', api, expenseApi, status: 'IN_PROGRESS' } })
    await flushPromises()
    await wrapper.get('#execution-place').setValue('西湖')
    await wrapper.get('#execution-visited').setValue('2026-10-01T10:00')
    await wrapper.get('input[type="checkbox"]').setValue(true)
    await wrapper.get('#execution-cost').setValue('24.50')
    await wrapper.get('form').trigger('submit')
    await flushPromises()
    const command = api.create.mock.calls[0][1]
    expect(command.expense).toMatchObject({ commandId: command.commandId, type: 'ACTUAL', visibility: 'PERSONAL', amount: '24.50' })
  })

  it('shows plan versus actual after completion', async () => {
    const api = {
      comparison: vi.fn().mockResolvedValue({
        planned: [{ itemId: '300', title: '计划西湖', placeName: '杭州', date: '2026-10-01' }],
        actual: [{ id: '400', plannedItemId: '300', placeName: '西湖东', localDate: '2026-10-01', localTime: '10:00:00' }],
        plannedCost: '20.00', actualCosts: { CNY: '24.00' },
      }),
    }
    const wrapper = mount(ItineraryExecutionPanel, {
      props: { itineraryId: '100', api, disabled: false, status: 'COMPLETED' },
    })
    await flushPromises()
    expect(wrapper.text()).toContain('计划西湖')
    expect(wrapper.text()).toContain('西湖东')
    expect(wrapper.text()).toContain('24.00')
    expect(wrapper.find('form').exists()).toBe(false)
  })

  it('reloads on status and itinerary changes and ignores stale requests', async () => {
    let resolveOld
    const api = {
      overview: vi.fn().mockImplementation(() => new Promise(resolve => { resolveOld = resolve })),
      comparison: vi.fn().mockResolvedValue({ planned: [{ itemId: '301', title: '新行程', date: '2026-10-02' }], actual: [], plannedCost: '0.00', actualCosts: {} }),
    }
    const wrapper = mount(ItineraryExecutionPanel, { props: { itineraryId: '100', api, status: 'IN_PROGRESS' } })
    await wrapper.setProps({ itineraryId: '101', status: 'COMPLETED' })
    await flushPromises()
    expect(api.comparison).toHaveBeenCalledWith('101')
    expect(wrapper.text()).toContain('新行程')
    resolveOld({ planned: [{ itemId: '300', title: '旧行程' }], visits: [], inProgress: true })
    await flushPromises()
    expect(wrapper.text()).toContain('新行程')
    expect(wrapper.text()).not.toContain('旧行程')
    wrapper.unmount()
  })

  it('recovers from an old load error after changing status and ignores errors after unmount', async () => {
    let rejectPending
    const api = {
      overview: vi.fn().mockRejectedValueOnce(new Error('旧加载失败'))
        .mockImplementationOnce(() => new Promise((_, reject) => { rejectPending = reject })),
      comparison: vi.fn().mockResolvedValue({ planned: [], actual: [], plannedCost: '0.00', actualCosts: {} }),
    }
    const wrapper = mount(ItineraryExecutionPanel, { props: { itineraryId: '100', api, status: 'IN_PROGRESS' } })
    await flushPromises()
    expect(wrapper.text()).toContain('旧加载失败')
    await wrapper.setProps({ status: 'COMPLETED' })
    await flushPromises()
    expect(wrapper.text()).not.toContain('旧加载失败')
    expect(wrapper.text()).toContain('计划路线')
    await wrapper.setProps({ status: 'IN_PROGRESS' })
    wrapper.unmount()
    rejectPending(new Error('卸载后的失败'))
    await flushPromises()
  })
})
