import { flushPromises, mount } from '@vue/test-utils'
import { describe, expect, it, vi } from 'vitest'

const mocks = vi.hoisted(() => ({
  get: vi.fn(),
  post: vi.fn(),
  success: vi.fn(),
  warning: vi.fn(),
}))

vi.mock('axios', () => ({ default: { get: mocks.get, post: mocks.post } }))
vi.mock('ant-design-vue', () => ({ message: { success: mocks.success, warning: mocks.warning, error: vi.fn() } }))
vi.mock('../../utils/baseUrl', () => ({ BASE_URL: 'http://example.test' }))

import UploadPost from './upload-post.vue'

describe('发布页布局', () => {
  it('重试返回未公开时保留草稿，不提示发布成功', async () => {
    mocks.get.mockResolvedValue({ data: { success: true, content: [{ code: 'FOOD', name: '美食' }] } })
    mocks.post.mockResolvedValue({ data: { success: true, content: { pendingReview: false, publiclyVisible: false } } })
    const input = { props: ['value'], template: `<input :value="value" @input="$emit('update:value', $event.target.value)">` }
    const wrapper = mount(UploadPost, { global: { stubs: {
      'a-input': input, 'a-textarea': input, 'a-modal': true,
      'a-upload': { template: `<button class="add" @click="$emit('update:fileList', [{url:'test.png'}])">添加</button>` },
    } } })
    await flushPromises()
    await wrapper.get('#post-title').setValue('测试数据标题')
    await wrapper.get('#post-content').setValue('测试数据正文')
    await wrapper.get('input[type=radio]').setValue()
    await wrapper.get('.add').trigger('click')
    const preview = wrapper.get('[aria-label="帖子预览"]')
    expect(preview.text()).toContain('测试数据标题')
    expect(preview.text()).toContain('测试数据正文')
    expect(preview.text()).toContain('美食')
    expect(preview.get('img').attributes('src')).toBe('test.png')
    expect(mocks.post).not.toHaveBeenCalled()
    await wrapper.get('.publish-page__submit').trigger('click')
    await flushPromises()
    expect(mocks.post).toHaveBeenCalledOnce()
    expect(mocks.success).not.toHaveBeenCalled()
    expect(mocks.warning).toHaveBeenCalledWith(expect.stringContaining('未公开'))
    expect(wrapper.get('#post-title').element.value).toBe('测试数据标题')
  })

  it('采用写作与实时预览双栏，并只保留一个发布动作', async () => {
    mocks.get.mockResolvedValue({
      data: {
        success: true,
        content: [
          { code: 'CITY_WALK', name: '城市漫游' },
          { code: 'FOOD', name: '美食' },
        ],
      },
    })
    const wrapper = mount(UploadPost, {
      global: {
        stubs: {
          'a-input': true,
          'a-textarea': true,
          'a-upload': { template: '<div><slot /></div>' },
          'a-modal': { template: '<div><slot /></div>' },
        },
      },
    })
    await flushPromises()

    expect(wrapper.find('.publish-editor__main').exists()).toBe(true)
    expect(wrapper.find('.publish-editor__settings').exists()).toBe(true)
    expect(mocks.get).toHaveBeenCalledWith('http://example.test/lyw/web/post/categories')
    await vi.waitFor(() => {
      expect(wrapper.text()).toContain('城市漫游')
      expect(wrapper.text()).toContain('美食')
    })
    expect(wrapper.findAll('button').filter(button => button.text() === '发布旅行')).toHaveLength(1)
  })
})
