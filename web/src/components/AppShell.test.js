import { mount } from '@vue/test-utils'
import { expect, test, vi } from 'vitest'

vi.mock('./the-header.vue', () => ({
  default: { name: 'TheHeader', template: '<header data-testid="travel-header" />' },
}))

import AppShell from './AppShell.vue'

test('所有页面共用一个顶栏并显示当前页面', () => {
  const wrapper = mount(AppShell, { slots: { default: '<main>行程</main>' } })
  expect(wrapper.findAll('header')).toHaveLength(1)
  expect(wrapper.get('.travel-shell__content main').text()).toBe('行程')
})
