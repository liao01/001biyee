import { mount } from '@vue/test-utils'
import { describe, expect, it, vi } from 'vitest'

const mocks = vi.hoisted(() => ({
  routerPush: vi.fn(),
  loginShow: vi.fn(),
  member: {},
}))

vi.mock('vue-router', () => ({
  useRoute: () => ({ path: '/itineraries/10' }),
  useRouter: () => ({ push: mocks.routerPush }),
}))
vi.mock('../store/index.js', () => ({
  default: { state: { member: mocks.member }, commit: vi.fn() },
}))
vi.mock('axios', async (importOriginal) => {
  const actual = await importOriginal()
  return { ...actual, default: { ...actual.default, get: vi.fn(() => Promise.resolve({ data: {} })) } }
})
vi.mock('./the-login.vue', () => ({
  default: {
    template: '<div />',
    setup(_, { expose }) {
      expose({ showModal: mocks.loginShow })
    },
  },
}))

import TheHeader from './the-header.vue'

const render = () => mount(TheHeader, {
  global: {
    stubs: {
      'a-dropdown': { template: '<div><slot /><slot name="overlay" /></div>' },
      'a-menu': { template: '<div><slot /></div>' },
      'a-menu-item': { template: '<button><slot /></button>' },
      'a-menu-divider': true,
      'a-avatar': { template: '<div><slot /></div>' },
    },
  },
})

describe('主导航', () => {
  it('游客可以发现内容，受限入口打开登录框', async () => {
    const wrapper = render()
    const nav = wrapper.findAll('nav button')
    expect(nav.map(b => b.text())).toEqual(['发现', '行程', '地图', '旅游助手'])
    await nav[0].trigger('click')
    expect(mocks.routerPush).toHaveBeenCalledWith('/CardList')
    await wrapper.get('.publish').trigger('click')
    expect(mocks.loginShow).toHaveBeenCalledOnce()
    wrapper.unmount()
  })

  it('行程深链保持选中，账户菜单能进入收藏', async () => {
    mocks.member.id = '42'
    const wrapper = render()
    expect(wrapper.get('[aria-current="page"]').text()).toBe('行程')
    await wrapper.findAll('button').find(b => b.text() === '我的收藏').trigger('click')
    expect(mocks.routerPush).toHaveBeenCalledWith('/FavoriteList')
    wrapper.unmount()
    delete mocks.member.id
  })
})
