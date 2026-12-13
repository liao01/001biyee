import { flushPromises, mount } from '@vue/test-utils'
import { beforeEach, afterEach, describe, expect, it, vi } from 'vitest'
import RecommendationPanel from './RecommendationPanel.vue'
import store from '../../store/index.js'

const preferences = { destinationTypes: ['杭州'], budgetAmount: null, budgetCurrency: null, pace: null, interests: [] }
const choices = [{ value: 'RELAXED', label: '悠闲' }]
const result = { items: [{ type: 'itinerary', id: '00000000-0000-0000-0000-000000000001', title: '杭州', sourceTitle: '', reasons: ['符合你的目的地偏好'] }], budgetNotice: '公开内容暂未提供可比较的预算' }
const kinds = [{ code: 'itinerary', opensPost: false, hasSource: false }]

describe('个性化推荐', () => {
  beforeEach(() => store.commit('setMember', { id: '1', name: '测试会员' }))
  afterEach(() => store.commit('clearMember'))

  it('说明本人行为的用途，按服务端顺序展示混合推荐理由，退出后不保留理由', async () => {
    const api = { getPreferences: vi.fn().mockResolvedValue(preferences), choices: vi.fn().mockResolvedValue(choices),
      recommend: vi.fn().mockResolvedValue({ ...result, items: [
        { ...result.items[0], title: '西湖', reasons: ['与你记录的到访地点相关', '与你复制的行程目的地相关'] },
        { ...result.items[0], title: '北京', id: '00000000-0000-0000-0000-000000000002' },
      ] }) }
    const wrapper = mount(RecommendationPanel, { props: { api, kinds }, global: { stubs: { RouterLink: true } } })
    await flushPromises()
    expect(wrapper.get('header').text()).toContain('近期行为')
    expect(wrapper.findAll('article h3').map(item => item.text())).toEqual(['西湖', '北京'])
    expect(wrapper.get('article').text()).toContain('与你记录的到访地点相关 · 与你复制的行程目的地相关')
    store.commit('clearMember')
    await flushPromises()
    expect(wrapper.find('article').exists()).toBe(false)
    wrapper.unmount()
  })

  it('登录后自动加载推荐，退出后清除本人偏好', async () => {
    store.commit('clearMember')
    const api = { getPreferences: vi.fn().mockResolvedValue(preferences), choices: vi.fn().mockResolvedValue(choices),
      save: vi.fn().mockResolvedValue(preferences), recommend: vi.fn().mockResolvedValue(result) }
    const wrapper = mount(RecommendationPanel, { props: { api, kinds }, global: { stubs: { RouterLink: true } } })
    await flushPromises()
    expect(wrapper.text()).toContain('请先登录')
    store.commit('setMember', { id: '1', name: '测试会员' })
    await flushPromises()
    expect(wrapper.text()).toContain('符合你的目的地偏好')
    store.commit('clearMember')
    await flushPromises()
    expect(wrapper.text()).toContain('请先登录')
    expect(wrapper.text()).not.toContain('符合你的目的地偏好')
    wrapper.unmount()
  })

  it('退出后迟到的上个会员响应不能重新显示私人偏好', async () => {
    let resolvePreferences
    const api = { getPreferences: vi.fn(() => new Promise((resolve) => { resolvePreferences = resolve })),
      choices: vi.fn().mockResolvedValue(choices), save: vi.fn(), recommend: vi.fn().mockResolvedValue(result) }
    const wrapper = mount(RecommendationPanel, { props: { api, kinds } })
    await flushPromises()
    store.commit('clearMember')
    resolvePreferences(preferences)
    await flushPromises()
    expect(wrapper.text()).toContain('请先登录')
    expect(wrapper.text()).not.toContain('符合你的目的地偏好')
    expect(wrapper.find('#recommend-destinations').exists()).toBe(false)
    wrapper.unmount()
  })

  it('保存本人偏好后刷新公开推荐并展示理由', async () => {
    const api = { getPreferences: vi.fn().mockResolvedValue(preferences), choices: vi.fn().mockResolvedValue(choices),
      save: vi.fn().mockResolvedValue(preferences), recommend: vi.fn().mockResolvedValue(result) }
    const wrapper = mount(RecommendationPanel, { props: { api, kinds }, global: { stubs: { RouterLink: true } } })
    await flushPromises()
    expect(wrapper.text()).toContain('符合你的目的地偏好')
    await wrapper.get('#recommend-destinations').setValue('杭州, 海滨')
    await wrapper.get('form').trigger('submit')
    await flushPromises()
    expect(api.save).toHaveBeenCalledWith(expect.objectContaining({ destinationTypes: ['杭州', '海滨'] }))
    expect(api.recommend).toHaveBeenCalledTimes(2)
    expect(wrapper.text()).toContain('公开内容暂未提供可比较的预算')
  })

  it('登录过期时显示清楚的提示并允许重试', async () => {
    const api = { getPreferences: vi.fn().mockRejectedValue({ response: { status: 401 } }), choices: vi.fn(), recommend: vi.fn(), save: vi.fn() }
    const wrapper = mount(RecommendationPanel, { props: { api, kinds } })
    await flushPromises()
    expect(wrapper.get('[role="alert"]').text()).toContain('请先登录')
    expect(wrapper.find('form').exists()).toBe(false)
  })
})
