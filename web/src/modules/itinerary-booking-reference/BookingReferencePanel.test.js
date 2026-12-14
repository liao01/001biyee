import { flushPromises, mount } from '@vue/test-utils'
import { describe, expect, it, vi } from 'vitest'

import BookingReferencePanel from './BookingReferencePanel.vue'

const itinerary = () => ({
  id: '10', version: 3, startDate: '2026-09-01', endDate: '2026-09-02', baseCurrency: 'CNY',
  destinations: [{ name: '杭州' }], days: [{ id: '30', date: '2026-09-01' }],
})
const candidate = () => ({
  candidateToken: 'signed', type: 'HOTEL', title: '测试酒店', summary: '临近西湖', placeName: '杭州西湖区',
  sourceKind: 'EXTERNAL', sourceName: '测试供应商', sourceUpdatedAt: '2026-09-01T08:00:00Z',
  referencePrice: 688, currency: 'CNY', externalUrl: 'https://provider.example.test/hotel/1',
})

const mountPanel = async (api, props = {}) => {
  const wrapper = mount(BookingReferencePanel, {
    props: { itinerary: itinerary(), api, disabled: false, ...props }, attachTo: document.body,
  })
  await flushPromises()
  return wrapper
}

describe('预订参考面板', () => {
  it('显示候选的来源、更新时间和参考价，并在确认后请求父组件重读', async () => {
    const api = {
      list: vi.fn().mockResolvedValue([]),
      search: vi.fn().mockResolvedValue({ status: 'LIVE', items: [candidate()], stale: false }),
      confirm: vi.fn().mockResolvedValue({ referenceId: '90', itemId: '91', version: 4, replayed: false }),
    }
    const wrapper = await mountPanel(api)

    await wrapper.get('form[aria-label="检索预订参考"]').trigger('submit')
    await flushPromises()
    expect(wrapper.text()).toContain('来源：测试供应商')
    expect(wrapper.text()).toContain('参考价')
    expect(wrapper.get('a[href="https://provider.example.test/hotel/1"]')).toBeTruthy()
    await wrapper.get('button[aria-label="加入第 1 天：测试酒店"]').trigger('click')
    await flushPromises()
    expect(api.confirm).toHaveBeenCalledWith('10', expect.objectContaining({ candidateToken: 'signed' }))
    expect(wrapper.emitted('confirmed')).toHaveLength(1)
  })

  it('明确展示缓存提示，并在没有可用来源时提供可访问的手工录入', async () => {
    const api = {
      list: vi.fn().mockResolvedValue([]),
      search: vi.fn()
        .mockResolvedValueOnce({ status: 'CACHED', items: [candidate()], stale: true })
        .mockResolvedValueOnce({ status: 'MANUAL_REQUIRED', items: [], stale: false }),
      confirmManual: vi.fn().mockResolvedValue({ referenceId: '90', itemId: '91', version: 4, replayed: false }),
    }
    const wrapper = await mountPanel(api)

    await wrapper.get('form[aria-label="检索预订参考"]').trigger('submit')
    await flushPromises()
    expect(wrapper.get('[role="status"]').text()).toContain('缓存结果')
    await wrapper.get('form[aria-label="检索预订参考"]').trigger('submit')
    await flushPromises()
    expect(wrapper.get('form[aria-label="手工录入预订参考"]')).toBeTruthy()
    await wrapper.get('#booking-reference-manual-title').setValue('西湖边酒店')
    await wrapper.get('form[aria-label="手工录入预订参考"]').trigger('submit')
    await flushPromises()
    expect(api.confirmManual).toHaveBeenCalled()
  })
})
