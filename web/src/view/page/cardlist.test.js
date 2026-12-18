import { flushPromises, mount } from '@vue/test-utils'
import { beforeEach, describe, expect, it, vi } from 'vitest'

const mocks = vi.hoisted(() => ({
  get: vi.fn(),
  delete: vi.fn().mockResolvedValue({}),
  keyword: '',
  kinds: [
    { code: 'destination', label: '目的地', hasSource: true, opensPost: false },
    { code: 'itinerary', label: '公开行程', hasSource: false, opensPost: false },
    { code: 'travelogue', label: '游记', hasSource: false, opensPost: true },
  ],
}))

vi.mock('axios', () => ({ default: { get: mocks.get, delete: mocks.delete } }))
vi.mock('../../store/search.js', () => ({
  useSearchStore: () => ({ keyword: mocks.keyword, setKeyword(value) { this.keyword = value } }),
}))
vi.mock('../../utils/baseUrl', () => ({ BASE_URL: 'http://example.test' }))

import CardList from './cardlist.vue'

const findButton = (wrapper, text) => wrapper.findAll('button').find((button) => button.text() === text)

describe('发现页分类视图', () => {
  beforeEach(() => {
    mocks.delete.mockClear()
    mocks.get.mockImplementation((url) => {
      if (url.endsWith('/web/discovery/types')) return Promise.resolve({ data: { success: true, content: mocks.kinds } })
      if (url.endsWith('/web/post/categories')) {
        return Promise.resolve({
          data: {
            success: true,
            content: [
              { code: 'CITY_WALK', name: '城市漫游' },
              { code: 'NATURAL_SCENERY', name: '自然风光' },
              { code: 'FOOD', name: '美食' },
            ],
          },
        })
      }
      return Promise.resolve({ data: { success: true, content: [] } })
    })
  })

  it('从推荐页提交搜索后返回帖子，切换分类会清空关键词', async () => {
    const wrapper = mount(CardList, { global: { stubs: { PostDetail: true, RecommendationPanel: true } } })
    await flushPromises()
    await findButton(wrapper, '为你推荐').trigger('click')
    await wrapper.get('input').setValue(' 杭州 ')
    await wrapper.get('form').trigger('submit')
    expect(mocks.get).toHaveBeenLastCalledWith(expect.stringContaining('/post-search'), { params: { keyword: '杭州' } })
    await findButton(wrapper, '城市漫游').trigger('click')
    expect(wrapper.get('input').element.value).toBe('')
    expect(mocks.get).toHaveBeenLastCalledWith(expect.stringContaining('/post-findAll'), expect.anything())
    wrapper.unmount()
  })

  it('可以进入个性化推荐并返回社区帖子', async () => {
    const wrapper = mount(CardList, { global: { stubs: { PostDetail: true, PostPreview: true, CompassOutlined: true, RouterLink: true, RecommendationPanel: { template: '<p>测试推荐面板</p>' } } } })
    await flushPromises()
    await findButton(wrapper, '为你推荐').trigger('click')
    expect(wrapper.text()).toContain('测试推荐面板')
    await findButton(wrapper, '社区帖子').trigger('click')
    expect(wrapper.text()).not.toContain('测试推荐面板')
    wrapper.unmount()
  })

  it('帖子加载失败时显示可重试错误，成功后显示真实空态', async () => {
    let unavailable = true
    mocks.get.mockImplementation((url) => {
      if (url.endsWith('/web/discovery/types')) return Promise.resolve({ data: { success: true, content: mocks.kinds } })
      if (url.endsWith('/web/post/post-findAll') && unavailable) return Promise.reject(new Error('offline'))
      return Promise.resolve({ data: { success: true, content: [] } })
    })
    const wrapper = mount(CardList, { global: { stubs: { PostDetail: true, PostPreview: true, CompassOutlined: true, RouterLink: true } } })
    await flushPromises()
    expect(wrapper.find('[role="alert"]').text()).toContain('帖子加载失败')
    expect(wrapper.text()).not.toContain('暂时没有找到相关旅行记录')
    unavailable = false
    await findButton(wrapper, '重试加载帖子').trigger('click')
    await flushPromises()
    expect(wrapper.find('[role="alert"]').exists()).toBe(false)
    expect(wrapper.text()).toContain('暂时没有找到相关旅行记录')
    wrapper.unmount()
  })

  it('类型请求挂起时仍加载帖子，卸载后不会继续发起请求', async () => {
    let resolveKinds
    mocks.get.mockImplementation((url) => {
      if (url.endsWith('/web/discovery/types')) return new Promise((resolve) => { resolveKinds = resolve })
      return Promise.resolve({ data: { success: true, content: [] } })
    })
    const wrapper = mount(CardList, { global: { stubs: { PostDetail: true, PostPreview: true, CompassOutlined: true, RouterLink: true } } })
    await flushPromises()
    expect(mocks.get).toHaveBeenCalledWith('http://example.test/lyw/web/post/post-findAll', { params: {} })
    wrapper.unmount()
    const calls = mocks.get.mock.calls.length
    resolveKinds({ data: { success: true, content: mocks.kinds } })
    await flushPromises()
    expect(mocks.get.mock.calls.length).toBe(calls)
  })

  it('较早的帖子请求失败不会覆盖较新的成功结果', async () => {
    let rejectFirst
    let postCalls = 0
    mocks.get.mockImplementation((url) => {
      if (url.endsWith('/web/discovery/types')) return Promise.resolve({ data: { success: true, content: mocks.kinds } })
      if (url.endsWith('/web/post/post-findAll') && ++postCalls === 1) return new Promise((resolve, reject) => { rejectFirst = reject })
      return Promise.resolve({ data: { success: true, content: [] } })
    })
    const wrapper = mount(CardList, { global: { stubs: { PostDetail: true, PostPreview: true, CompassOutlined: true, RouterLink: true } } })
    await flushPromises()
    await findButton(wrapper, '最新').trigger('click')
    await flushPromises()
    rejectFirst(new Error('late failure'))
    await flushPromises()
    expect(wrapper.find('[role="alert"]').exists()).toBe(false)
    expect(wrapper.text()).toContain('暂时没有找到相关旅行记录')
    wrapper.unmount()
  })

  it('发现类型加载失败时保留重试入口，恢复后显示类型', async () => {
    let unavailable = true
    mocks.get.mockImplementation((url) => {
      if (url.endsWith('/web/discovery/types')) return unavailable
        ? Promise.reject(new Error('offline'))
        : Promise.resolve({ data: { success: true, content: mocks.kinds } })
      return Promise.resolve({ data: { success: true, content: [] } })
    })
    const wrapper = mount(CardList, { global: { stubs: { PostDetail: true, PostPreview: true, CompassOutlined: true, RouterLink: true } } })
    await flushPromises()
    expect(wrapper.find('[role="alert"]').text()).toContain('发现类型加载失败')
    unavailable = false
    await findButton(wrapper, '重试加载类型').trigger('click')
    await flushPromises()
    expect(wrapper.find('[role="alert"]').exists()).toBe(false)
    expect(findButton(wrapper, '公开行程').exists()).toBe(true)
    wrapper.unmount()
  })

  it('切换类型时释放未使用的下一页游标', async () => {
    mocks.get.mockImplementation((url) => {
      if (url.endsWith('/web/discovery/types')) return Promise.resolve({ data: { success: true, content: mocks.kinds } })
      if (url.endsWith('/web/discovery')) return Promise.resolve({ data: { success: true, content: { items: [], nextCursor: 'abandoned' } } })
      return Promise.resolve({ data: { success: true, content: [] } })
    })
    const wrapper = mount(CardList, { global: { stubs: { PostDetail: true, PostPreview: true, CompassOutlined: true, RouterLink: true } } })
    await flushPromises()
    await findButton(wrapper, '公开行程').trigger('click')
    await flushPromises()
    await findButton(wrapper, '社区帖子').trigger('click')
    expect(mocks.delete).toHaveBeenCalledWith('http://example.test/lyw/web/discovery/cursor', { data: { cursor: 'abandoned' } })
    wrapper.unmount()
  })

  it('旧请求在切换类型后返回时释放其游标', async () => {
    let resolveSearch
    mocks.get.mockImplementation((url) => {
      if (url.endsWith('/web/discovery/types')) return Promise.resolve({ data: { success: true, content: mocks.kinds } })
      if (url.endsWith('/web/discovery')) return new Promise((resolve) => { resolveSearch = resolve })
      return Promise.resolve({ data: { success: true, content: [] } })
    })
    const wrapper = mount(CardList, { global: { stubs: { PostDetail: true, PostPreview: true, CompassOutlined: true, RouterLink: true } } })
    await flushPromises()
    await findButton(wrapper, '公开行程').trigger('click')
    await findButton(wrapper, '社区帖子').trigger('click')
    resolveSearch({ data: { success: true, content: { items: [], nextCursor: 'late' } } })
    await flushPromises()
    expect(mocks.delete).toHaveBeenCalledWith('http://example.test/lyw/web/discovery/cursor', { data: { cursor: 'late' } })
    wrapper.unmount()
  })

  it('把推荐最新和后端分类分开，并按选择请求后端', async () => {
    const wrapper = mount(CardList, {
      global: {
        stubs: {
          PostDetail: true,
          PostPreview: true,
          CompassOutlined: true,
        },
      },
    })
    await flushPromises()

    expect(findButton(wrapper, '推荐').exists()).toBe(true)
    expect(findButton(wrapper, '最新').exists()).toBe(true)
    expect(findButton(wrapper, '美食').exists()).toBe(true)

    await findButton(wrapper, '最新').trigger('click')
    await flushPromises()
    expect(mocks.get).toHaveBeenLastCalledWith(
      'http://example.test/lyw/web/post/post-findAll',
      { params: { view: 'LATEST' } },
    )

    await findButton(wrapper, '美食').trigger('click')
    await flushPromises()
    expect(mocks.get).toHaveBeenLastCalledWith(
      'http://example.test/lyw/web/post/post-findAll',
      { params: { categoryCode: 'FOOD' } },
    )
  })

  it('按类型浏览公开内容，目的地清楚标注其公开行程来源', async () => {
    mocks.get.mockImplementation((url) => {
      if (url.endsWith('/web/discovery/types')) return Promise.resolve({ data: { success: true, content: mocks.kinds } })
      if (url.endsWith('/web/discovery')) return Promise.resolve({ data: { success: true, content: {
        items: [{ type: 'destination', id: '3ad286fd-4509-40fa-97f9-efc595aa21a1-0', title: '杭州', sourceTitle: '西湖两日行' }], nextCursor: null,
      } } })
      if (url.endsWith('/web/post/categories')) return Promise.resolve({ data: { success: true, content: [] } })
      return Promise.resolve({ data: { success: true, content: [] } })
    })
    const wrapper = mount(CardList, { global: { stubs: { PostDetail: true, PostPreview: true, CompassOutlined: true, RouterLink: true } } })
    await flushPromises()
    await findButton(wrapper, '目的地').trigger('click')
    await flushPromises()
    expect(mocks.get).toHaveBeenLastCalledWith('http://example.test/lyw/web/discovery', {
      params: { type: 'destination', keyword: '', limit: 20 },
    })
    expect(wrapper.text()).toContain('杭州')
    expect(wrapper.text()).toContain('来自公开行程')
    expect(wrapper.text()).toContain('西湖两日行')
    expect(findButton(wrapper, '公开行程').exists()).toBe(true)
    expect(findButton(wrapper, '游记').exists()).toBe(true)
  })

  it('加载更多时传递游标并保留已有结果', async () => {
    mocks.get.mockImplementation((url, options) => {
      if (url.endsWith('/web/discovery/types')) return Promise.resolve({ data: { success: true, content: mocks.kinds } })
      if (url.endsWith('/web/post/categories')) return Promise.resolve({ data: { success: true, content: [] } })
      if (url.endsWith('/web/discovery')) {
        return Promise.resolve({ data: { success: true, content: options.params.cursor
          ? { items: [], nextCursor: null }
          : { items: [{ type: 'itinerary', id: '3ad286fd-4509-40fa-97f9-efc595aa21a1', title: '西湖行程' }], nextCursor: 'next-page' } } })
      }
      return Promise.resolve({ data: { success: true, content: [] } })
    })
    const wrapper = mount(CardList, { global: { stubs: { PostDetail: true, PostPreview: true, CompassOutlined: true, RouterLink: true } } })
    await flushPromises()
    await findButton(wrapper, '公开行程').trigger('click')
    await flushPromises()
    await findButton(wrapper, '加载更多').trigger('click')
    await flushPromises()
    expect(mocks.get).toHaveBeenLastCalledWith('http://example.test/lyw/web/discovery', {
      params: { type: 'itinerary', keyword: '', limit: 20, cursor: 'next-page' },
    })
    expect(findButton(wrapper, '加载更多')).toBeUndefined()
    expect(wrapper.text()).toContain('西湖行程')
  })

  it('加载更多网络失败时释放可能仍有效的游标', async () => {
    mocks.get.mockImplementation((url, options) => {
      if (url.endsWith('/web/discovery/types')) return Promise.resolve({ data: { success: true, content: mocks.kinds } })
      if (url.endsWith('/web/discovery')) return options.params.cursor
        ? Promise.reject(new Error('offline'))
        : Promise.resolve({ data: { success: true, content: { items: [], nextCursor: 'pending' } } })
      return Promise.resolve({ data: { success: true, content: [] } })
    })
    const wrapper = mount(CardList, { global: { stubs: { PostDetail: true, PostPreview: true, CompassOutlined: true, RouterLink: true } } })
    await flushPromises()
    await findButton(wrapper, '公开行程').trigger('click')
    await flushPromises()
    await findButton(wrapper, '加载更多').trigger('click')
    await flushPromises()
    expect(mocks.delete).toHaveBeenCalledWith('http://example.test/lyw/web/discovery/cursor', { data: { cursor: 'pending' } })
    wrapper.unmount()
  })
})
