import { flushPromises, mount } from '@vue/test-utils'
import { describe, expect, it, vi } from 'vitest'
import ItineraryExpensePanel from './ItineraryExpensePanel.vue'

const active = {
  baseCurrency: 'CNY',
  writableTypes: ['ACTUAL'],
  categories: [{ value: 'FOOD', label: '餐饮' }],
  types: [{ value: 'ACTUAL', label: '实际' }],
  visibilities: [{ value: 'PERSONAL', label: '个人' }, { value: 'SHARED', label: '共同' }],
  participants: [{ memberId: '2', displayName: '小旅' }, { memberId: '7', displayName: '同伴' }],
  entries: [{
    id: '3', paidByMemberId: '2', type: 'ACTUAL', category: 'FOOD', visibility: 'SHARED',
    description: '晚餐', amount: '10.01', currency: 'CNY',
    shares: [{ memberId: '2', amount: '5.01' }, { memberId: '7', amount: '5.00' }],
  }],
  totals: [{ type: 'ACTUAL', category: 'FOOD', visibility: 'SHARED', amount: '10.01', currency: 'CNY' }],
  settlements: [{ fromMemberId: '7', toMemberId: '2', amount: '5.00', currency: 'CNY' }],
}

const mountPanel = async (overview = active, overrides = {}) => {
  const api = { overview: vi.fn().mockResolvedValue(overview), create: vi.fn().mockResolvedValue({}),
    correct: vi.fn().mockResolvedValue({}), history: vi.fn().mockResolvedValue([]), ...overrides }
  const wrapper = mount(ItineraryExpensePanel, { props: { itineraryId: '10', memberId: '2', api } })
  await flushPromises()
  return { wrapper, api }
}

describe('行程预算与费用面板', () => {
  it('显示服务端分摊金额和结算建议，写入后重新读取总览', async () => {
    const { wrapper, api } = await mountPanel()
    expect(wrapper.text()).toContain('仅计算结算建议，不会发起付款')
    expect(wrapper.text()).toContain('5.01 CNY')
    await wrapper.get('#expense-amount').setValue('12.03')
    await wrapper.get('#expense-visibility').setValue('SHARED')
    await wrapper.get('input[type="checkbox"][value="7"]').setValue(true)
    await wrapper.get('form').trigger('submit')
    await flushPromises()
    expect(api.create).toHaveBeenCalledWith('10', expect.objectContaining({
      visibility: 'SHARED', participantMemberIds: ['7'], amount: '12.03', currency: 'CNY',
    }))
    expect(api.overview).toHaveBeenCalledTimes(2)
  })

  it('只读状态保留分摊视图并隐藏写入控制', async () => {
    const { wrapper } = await mountPanel({ ...active, writableTypes: [] })
    expect(wrapper.text()).toContain('5.01 CNY')
    expect(wrapper.find('form').exists()).toBe(false)
    expect(wrapper.find('[data-expense-correct]').exists()).toBe(false)
  })

  it('更正失败后相同内容使用同一操作编号重试', async () => {
    const correct = vi.fn().mockRejectedValueOnce(new Error('请重试')).mockResolvedValue({})
    const { wrapper } = await mountPanel(active, { correct })
    await wrapper.get('[data-expense-correct]').trigger('click')
    await wrapper.get('#expense-amount').setValue('12.03')
    await wrapper.get('form').trigger('submit')
    await flushPromises()
    expect(wrapper.get('[role="alert"]').text()).toContain('请重试')
    await wrapper.get('form').trigger('submit')
    await flushPromises()
    expect(correct).toHaveBeenCalledTimes(2)
    expect(correct.mock.calls[1]).toEqual(correct.mock.calls[0])
  })
})
