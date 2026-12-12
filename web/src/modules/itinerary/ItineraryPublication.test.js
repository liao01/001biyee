import { flushPromises, mount } from '@vue/test-utils'
import { createMemoryHistory, createRouter } from 'vue-router'
import { afterEach, describe, expect, it, vi } from 'vitest'

import ItineraryPublicationPanel from './ItineraryPublicationPanel.vue'
import PublicItineraryDetail from './PublicItineraryDetail.vue'
import { itineraryHttpKey } from './itineraryHttp.js'
import store from '../../store/index.js'

const publicId = '5bd3e458-b814-4b31-81ec-50c3231e7537'
const plan = {
  id: '43', version: 7, title: '杭州周末', startDate: '2026-09-01', endDate: '2026-09-02',
  timeZone: 'Asia/Shanghai',
  destinations: [{ name: '杭州' }],
  days: [{ date: '2026-09-01', items: [{
    title: '散步', startTime: '09:00:00', endTime: '10:00:00', notes: 'IT-TEST-#24 不应公开的内容', estimatedCost: 42,
  }] }],
}

const empty = { template: '<div />' }
const createTestRouter = async () => {
  const router = createRouter({ history: createMemoryHistory(), routes: [
    { path: '/CardList', component: empty },
    { path: '/public-itineraries/:publicId', name: 'public-itinerary', component: PublicItineraryDetail },
    { path: '/itineraries/:itineraryId', name: 'itinerary-editor', component: empty },
  ] })
  await router.push({ name: 'public-itinerary', params: { publicId } })
  return router
}
const button = (wrapper, label) => wrapper.findAll('button').find((entry) => entry.text() === label)

afterEach(() => {
  store.commit('clearMember')
  vi.unstubAllGlobals()
})

describe('公开行程', () => {
  it('待人工审核时提示尚未更新公开内容', async () => {
    const router = await createTestRouter()
    const api = {
      publicationStatus: vi.fn().mockResolvedValue({ publicId: null }),
      setPublication: vi.fn().mockResolvedValue({ reviewId: 'test-review', pendingReview: true }),
    }
    const wrapper = mount(ItineraryPublicationPanel, {
      props: { itinerary: plan },
      global: { plugins: [router], provide: { [itineraryHttpKey]: api } },
    })
    await flushPromises()
    await button(wrapper, '预览并公开').trigger('click')
    await wrapper.get('input[type="checkbox"]').setValue(true)
    await wrapper.get('form').trigger('submit')
    await flushPromises()
    expect(wrapper.text()).toContain('已提交人工审核')
    expect(wrapper.text()).toContain('审核通过前不会更新公开内容')
    expect(wrapper.emitted('changed')).toBeUndefined()
    wrapper.unmount()
  })
  it('编辑并确认公开预览后才发送公开字段', async () => {
    const router = await createTestRouter()
    const api = {
      publicationStatus: vi.fn().mockResolvedValueOnce({ publicId: null }).mockResolvedValueOnce({ publicId }),
      setPublication: vi.fn().mockResolvedValue(),
    }
    const wrapper = mount(ItineraryPublicationPanel, {
      props: { itinerary: plan },
      global: { plugins: [router], provide: { [itineraryHttpKey]: api } },
    })
    await flushPromises()
    await button(wrapper, '预览并公开').trigger('click')
    expect(button(wrapper, '确认公开').element.disabled).toBe(true)
    expect(wrapper.text()).not.toContain('IT-TEST-#24 不应公开的内容')
    await wrapper.get('#publication-plan-title').setValue('杭州公开线路')
    await wrapper.get('input[type="checkbox"]').setValue(true)
    await wrapper.get('form').trigger('submit')
    await flushPromises()
    expect(api.setPublication).toHaveBeenCalledExactlyOnceWith('43', {
      commandId: expect.any(String), expectedVersion: 7,
      payload: { published: true, labels: { title: '杭州公开线路', destinationNames: ['杭州'], itemTitles: ['散步'] } },
    })
    expect(wrapper.get('a').attributes('href')).toBe(`/public-itineraries/${publicId}`)
    wrapper.unmount()
  })

  it('匿名能查看公开页，登录后失败重试只使用同一个复制命令', async () => {
    const router = await createTestRouter()
    const openLogin = vi.fn()
    vi.stubGlobal('showLogin', openLogin)
    const api = {
      getPublic: vi.fn().mockResolvedValue({ plan }),
      copyPublic: vi.fn().mockRejectedValueOnce(new Error('test timeout')).mockResolvedValueOnce({ itineraryId: '84' }),
    }
    const wrapper = mount(PublicItineraryDetail, { global: { plugins: [router], provide: { [itineraryHttpKey]: api } } })
    await flushPromises()
    expect(wrapper.get('h1').text()).toBe('杭州周末')
    await button(wrapper, '登录后复制').trigger('click')
    expect(openLogin).toHaveBeenCalledOnce()
    expect(api.copyPublic).not.toHaveBeenCalled()
    store.commit('setMember', { id: '22' })
    await flushPromises()
    await button(wrapper, '复制为独立草稿').trigger('click')
    await flushPromises()
    expect(wrapper.get('[role="alert"]').text()).toContain('重试')
    await button(wrapper, '复制为独立草稿').trigger('click')
    await flushPromises()
    expect(api.copyPublic.mock.calls).toEqual([[publicId, expect.any(String)], api.copyPublic.mock.calls[0]])
    expect(router.currentRoute.value.params.itineraryId).toBe('84')
    wrapper.unmount()
  })
})
