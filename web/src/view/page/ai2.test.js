import { flushPromises, mount } from '@vue/test-utils'
import axios from 'axios'
import { beforeEach, expect, it, vi } from 'vitest'
import Assistant from './ai2.vue'
import store from '../../store/index.js'

vi.mock('axios', () => ({ default: { get: vi.fn(), post: vi.fn() } }))

const replyWith = (...chunks) => axios.post.mockImplementationOnce(async (url, body, config) => {
  chunks.forEach((responseText) => config.onDownloadProgress({ event: { target: { responseText } } }))
  return { data: chunks.at(-1) }
})

const mountPage = async () => {
  const wrapper = mount(Assistant)
  await wrapper.get('textarea').setValue('去哪里')
  await wrapper.get('form').trigger('submit')
  await flushPromises()
  return wrapper
}

beforeEach(() => {
  vi.clearAllMocks()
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

it('waits for an explicit question and allows retry without duplicating it', async () => {
  const wrapper = mount(Assistant)
  expect(wrapper.get('.intro svg').attributes('aria-label')).toContain('小旅')
  expect(axios.post).not.toHaveBeenCalled()
  axios.post.mockRejectedValueOnce(new Error('offline'))
  const prompt = wrapper.get('.prompts button')
  const question = prompt.text()
  await prompt.trigger('click')
  await flushPromises()
  replyWith('杭州')
  await wrapper.get('.retry').trigger('click')
  await flushPromises()
  expect(wrapper.findAll('.question')).toHaveLength(1)
  expect(wrapper.get('.question').text()).toBe(question)
  expect(wrapper.get('.answer').text()).toBe('杭州')
})

it('allows line breaks and cancels the old stream when starting over', async () => {
  const wrapper = mount(Assistant)
  const field = wrapper.get('textarea')
  await field.setValue('杭州')
  await field.trigger('keydown.enter', { shiftKey: true })
  expect(axios.post).not.toHaveBeenCalled()
  axios.post.mockReturnValueOnce(new Promise(() => {}))
  await field.trigger('keydown.enter')
  const [, body, config] = axios.post.mock.calls[0]
  await wrapper.get('.new-chat').trigger('click')
  expect(config.signal.aborted).toBe(true)
  expect(wrapper.find('.intro').exists()).toBe(true)
  replyWith('苏州')
  await wrapper.get('.prompts button').trigger('click')
  expect(axios.post.mock.calls[1][1].memoryId).not.toBe(body.memoryId)
  wrapper.unmount()
})

it('clears the visible thread and changes context when accounts switch', async () => {
  store.commit('setMember', { id: '42' })
  replyWith('杭州')
  const wrapper = await mountPage()
  store.commit('setMember', { id: '43' })
  await flushPromises()
  expect(wrapper.find('.answer').exists()).toBe(false)
  replyWith('苏州')
  await wrapper.get('.prompts button').trigger('click')
  expect(axios.post.mock.calls[1][1].memoryId).not.toBe(axios.post.mock.calls[0][1].memoryId)
  wrapper.unmount()
  store.commit('clearMember')
})
