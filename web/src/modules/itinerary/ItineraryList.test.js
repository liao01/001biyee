import { flushPromises, mount } from '@vue/test-utils'
import { describe, expect, it } from 'vitest'

import ItineraryList from './ItineraryList.vue'
import { itineraryHttpKey } from './itineraryHttp.js'

describe('行程列表页', () => {
  it('展示标题、日期、主要目的地、状态和更新时间，并提供创建与编辑深链', async () => {
    const api = { list: async () => ({ items: [{
      id: '101', title: '杭州周末', startDate: '2026-09-01', endDate: '2026-09-02',
      primaryDestination: '杭州', status: 'DRAFT', version: 1,
      updatedAt: '2026-09-01T08:00:00Z',
    }], nextCursor: null }), listShared: async () => ({ items: [], nextCursor: null }) }
    const wrapper = mount(ItineraryList, {
      global: {
        provide: { [itineraryHttpKey]: api },
        stubs: { RouterLink: { props: ['to'], template: '<a :href="to"><slot /></a>' } },
      },
    })
    await flushPromises()

    expect(wrapper.get('h1').text()).toBe('我的行程')
    expect(wrapper.text()).toContain('杭州周末')
    expect(wrapper.text()).toContain('杭州')
    expect(wrapper.text()).toContain('草稿')
    expect(wrapper.text()).toContain('2026年9月1日—2026年9月2日')
    expect(wrapper.get('a[href="/itineraries/new"]').text()).toContain('创建行程')
    expect(wrapper.get('a[href="/itineraries/101"]').exists()).toBe(true)
    expect(wrapper.text()).not.toContain('共享给我的行程')
  })

  it('请求失败时提供可操作的重试入口', async () => {
    let attempts = 0
    const api = { list: async () => { attempts++; throw new Error('网络暂不可用') }, listShared: async () => ({ items: [] }) }
    const wrapper = mount(ItineraryList, {
      global: {
        provide: { [itineraryHttpKey]: api },
        stubs: { RouterLink: { template: '<a><slot /></a>' } },
      },
    })
    await flushPromises()
    expect(wrapper.get('[role="alert"]').text()).toContain('网络暂不可用')
    await wrapper.get('button[aria-label="重试加载行程"]').trigger('click')
    expect(attempts).toBe(2)
  })

  const stubs = { RouterLink: { props: ['to'], template: '<a :href="to"><slot /></a>' } }
  const sharedTrip = {
    id: '202', title: '苏州同行', startDate: '2026-10-01', endDate: '2026-10-03',
    primaryDestination: '苏州', status: 'IN_PROGRESS', version: 3,
    updatedAt: '2026-09-20T08:00:00Z', access: 'READER',
  }

  it('把共享给我的行程单独分组展示，并标出我的权限', async () => {
    const api = { list: async () => ({ items: [] }), listShared: async () => ({ items: [sharedTrip] }) }
    const wrapper = mount(ItineraryList, { global: { provide: { [itineraryHttpKey]: api }, stubs } })
    await flushPromises()

    const shared = wrapper.get('section[aria-labelledby="shared-itineraries-title"]')
    expect(shared.get('h2').text()).toBe('共享给我的行程')
    expect(shared.text()).toContain('苏州同行')
    expect(shared.text()).toContain('只读')
    expect(shared.text()).toContain('进行中')
    expect(shared.get('a[href="/itineraries/202"]').exists()).toBe(true)
    // 自己负责的列表为空时仍提示创建，共享行程不混入。
    expect(wrapper.text()).toContain('还没有行程')
  })

  it('筛选条件同时作用于自己负责的和共享的行程', async () => {
    const calls = []
    const api = {
      list: async (params) => { calls.push(['own', params.status]); return { items: [] } },
      listShared: async (params) => { calls.push(['shared', params.status]); return { items: [] } },
    }
    const wrapper = mount(ItineraryList, { global: { provide: { [itineraryHttpKey]: api }, stubs } })
    await flushPromises()
    await wrapper.findAll('button').find((button) => button.text() === '草稿').trigger('click')
    await flushPromises()

    expect(calls).toContainEqual(['own', ['DRAFT']])
    expect(calls).toContainEqual(['shared', ['DRAFT']])
  })

  it('共享行程读取失败时不影响自己负责的行程，并可单独重试', async () => {
    let sharedAttempts = 0
    const api = {
      list: async () => ({ items: [{ ...sharedTrip, id: '101', title: '我的杭州', access: undefined }] }),
      listShared: async () => {
        sharedAttempts++
        if (sharedAttempts === 1) throw new Error('共享行程暂不可用')
        return { items: [sharedTrip] }
      },
    }
    const wrapper = mount(ItineraryList, { global: { provide: { [itineraryHttpKey]: api }, stubs } })
    await flushPromises()

    expect(wrapper.text()).toContain('我的杭州')
    expect(wrapper.get('[role="alert"]').text()).toContain('共享行程暂不可用')
    await wrapper.get('button[aria-label="重试加载共享行程"]').trigger('click')
    await flushPromises()
    expect(wrapper.text()).toContain('苏州同行')
    expect(wrapper.find('[role="alert"]').exists()).toBe(false)
  })
})
