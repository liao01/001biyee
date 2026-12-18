import { flushPromises, mount } from '@vue/test-utils'
import axios from 'axios'
import { beforeEach, expect, it, vi } from 'vitest'
import Assistant from './ai2.vue'

vi.mock('axios', () => ({ default: { get: vi.fn(), post: vi.fn() } }))

const replyWith = (...chunks) => axios.post.mockImplementationOnce(async (url, body, config) => {
  chunks.forEach((responseText) => config.onDownloadProgress({ event: { target: { responseText } } }))
  return { data: chunks.at(-1) }
})

const mountPage = async () => {
  const wrapper = mount(Assistant, {
    global: { stubs: { 'a-textarea': true, 'a-button': true } },
  })
  await flushPromises()
  return wrapper
}

beforeEach(() => {
  localStorage.clear()
  axios.get.mockResolvedValue({ data: { success: true, content: null } })
})

it('streams a reply once and renders bold text', async () => {
  replyWith('共 **1', '共 **1 篇**')
  const wrapper = await mountPage()
  expect(wrapper.find('.content-text').text()).toBe('共 1 篇')
  expect(wrapper.find('.content-text strong').text()).toBe('1 篇')
})

it('never renders reply content as HTML', async () => {
  replyWith('<img src=x onerror="alert(1)">')
  const wrapper = await mountPage()
  expect(wrapper.find('.content-text img').exists()).toBe(false)
  expect(wrapper.find('.content-text').text()).toContain('<img src=x')
})

it('shows a friendly message for a backend failure payload', async () => {
  replyWith('{"success":false,"message":"系统出现异常，请联系管理员","content":null}')
  const wrapper = await mountPage()
  expect(wrapper.find('.content-text').text()).toBe('旅游助手暂时不可用，请稍后再试')
})

it('shows a friendly message when the request fails', async () => {
  axios.post.mockRejectedValueOnce(new Error('offline'))
  const wrapper = await mountPage()
  expect(wrapper.find('.content-text').text()).toBe('旅游助手暂时不可用，请稍后再试')
  expect(wrapper.find('.typing').exists()).toBe(false)
})

it('uses the deploy base for the robot and an icon when no member avatar exists', async () => {
  replyWith('你好')
  const wrapper = await mountPage()
  expect(wrapper.find('.msg-bot img').attributes('src')).toBe(`${import.meta.env.BASE_URL}img/Robot.png`)

  replyWith('杭州')
  wrapper.vm.$.setupState.inputMessage = '去哪里'
  wrapper.vm.$.setupState.sendMessage()
  await flushPromises()
  expect(wrapper.find('.msg-user img').exists()).toBe(false)
  expect(wrapper.find('.msg-user .avatar-icon').exists()).toBe(true)
})
