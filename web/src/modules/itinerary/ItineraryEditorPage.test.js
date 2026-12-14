import { flushPromises, mount } from '@vue/test-utils'
import { createMemoryHistory, createRouter } from 'vue-router'
import { describe, expect, it, vi } from 'vitest'

import ItineraryEditor from './ItineraryEditor.vue'
import { itineraryHttpKey } from './itineraryHttp.js'
import { itineraryPlanningHttpKey } from '../itinerary-planning/itineraryPlanningHttp.js'
import { itineraryMapHttpKey } from '../itinerary-map/itineraryMapHttp.js'
import { bookingReferenceHttpKey } from '../itinerary-booking-reference/bookingReferenceHttp.js'
import { itineraryCollaborationHttpKey } from '../itinerary-collaboration/itineraryCollaborationHttp.js'
import { itineraryExpenseHttp, itineraryExpenseHttpKey } from '../itinerary-expense/itineraryExpenseHttp.js'
import { itineraryExecutionHttp } from '../itinerary-execution/itineraryExecutionHttp.js'
import { travelogueHttp } from '../itinerary-travelogue/travelogueHttp.js'
import store from '../../store/index.js'

const deferred = () => {
  let resolve
  let reject
  const promise = new Promise((yes, no) => { resolve = yes; reject = no })
  return { promise, resolve, reject }
}

const detail = () => ({
  id: '10', title: '杭州周末', startDate: '2026-09-01', endDate: '2026-09-02',
  timeZone: 'Asia/Shanghai', baseCurrency: 'CNY', status: 'DRAFT', version: 1,
  suggestedStatus: 'PLANNED', allowedTransitions: ['PLANNED', 'CANCELLED'],
  destinations: [{ id: '20', name: '杭州', countryCode: 'CN', timeZone: 'Asia/Shanghai' }],
  days: [{ id: '30', date: '2026-09-01', items: [
    { id: '40', dayId: '30', title: '西湖散步', startTime: '09:00', endTime: '10:00', position: 1024 },
    { id: '41', dayId: '30', title: '午餐', startTime: null, endTime: null, position: 2048 },
  ] }, { id: '31', date: '2026-09-02', items: [] }],
})

const mountEditor = async (api, planningApi = null, mapApi = null, bookingReferenceApi = null, collaborationApi = null, expenseApi = null) => {
  const router = createRouter({ history: createMemoryHistory(), routes: [
    { path: '/itineraries/:itineraryId', component: ItineraryEditor },
    { path: '/itineraries', component: { template: '<div />' } },
    { path: '/public-itineraries/:publicId', name: 'public-itinerary', component: { template: '<div />' } },
  ] })
  await router.push('/itineraries/10')
  await router.isReady()
  const wrapper = mount(ItineraryEditor, {
    attachTo: document.body,
    global: { plugins: [router], provide: {
      [itineraryHttpKey]: api,
      ...(planningApi ? { [itineraryPlanningHttpKey]: planningApi } : {}),
      ...(mapApi ? { [itineraryMapHttpKey]: mapApi } : {}),
      ...(bookingReferenceApi ? { [bookingReferenceHttpKey]: bookingReferenceApi } : {}),
      ...(collaborationApi ? { [itineraryCollaborationHttpKey]: collaborationApi } : {}),
      ...(expenseApi ? { [itineraryExpenseHttpKey]: expenseApi } : {}),
    } },
  })
  await flushPromises()
  return wrapper
}

describe('行程编辑器页面', () => {
  it('生成游记期间不能收起面板，超时后收起重开仍以同一命令重试', async () => {
    store.commit('setMember', { id: '1', name: '负责人' })
    const request = deferred()
    const draft = { id: '200', title: '游记', content: '正文', version: 1, postId: null }
    const comparison = vi.spyOn(itineraryExecutionHttp, 'comparison').mockResolvedValue({ actual: [{ id: '300', localDate: '2026-09-01', placeName: '地点' }] })
    const list = vi.spyOn(travelogueHttp, 'list').mockResolvedValue([])
    const categories = vi.spyOn(travelogueHttp, 'categories').mockResolvedValue([])
    const generate = vi.spyOn(travelogueHttp, 'generate').mockReturnValueOnce(request.promise).mockResolvedValue(draft)
    const collaborationApi = { listMembers: vi.fn().mockResolvedValue([{ memberId: '1', displayName: '负责人', owner: true, state: 'ACTIVE', role: null }]), listPendingInvitations: vi.fn().mockResolvedValue([]), listNotifications: vi.fn().mockResolvedValue({ items: [], nextCursor: null }) }
    const wrapper = await mountEditor({ get: vi.fn().mockResolvedValue({ ...detail(), status: 'COMPLETED' }) }, null, null, null, collaborationApi)
    try {
      const button = label => wrapper.findAll('button').find(item => item.text() === label)
      await button('行程协作').trigger('click')
      await flushPromises()
      await button('AI 游记').trigger('click')
      await flushPromises()
      await wrapper.findComponent({ name: 'TraveloguePanel' }).get('input[type=checkbox]').setValue(true)
      await wrapper.findComponent({ name: 'TraveloguePanel' }).get('textarea').setValue('公开描述')
      await button('生成草稿').trigger('click')
      expect(button('AI 游记').attributes('disabled')).toBeDefined()
      await vi.waitFor(() => expect(generate).toHaveBeenCalledTimes(1))
      request.reject(new Error('网络超时'))
      await flushPromises()
      await button('AI 游记').trigger('click')
      await button('AI 游记').trigger('click')
      await button('生成草稿').trigger('click')
      await flushPromises()
      expect(generate).toHaveBeenCalledTimes(2)
      expect(generate.mock.calls[1][1]).toEqual(generate.mock.calls[0][1])
    } finally {
      wrapper.unmount()
      comparison.mockRestore(); list.mockRestore(); categories.mockRestore(); generate.mockRestore()
    }
  })
  it('保存含费用的到访后，同屏预算面板重新显示最新费用', async () => {
    store.commit('setMember', { id: '1', name: '负责人' })
    const initial = { ...detail(), status: 'IN_PROGRESS' }
    const expenseOverview = (amount) => ({
      baseCurrency: 'CNY', writableTypes: ['ACTUAL'],
      types: [{ value: 'ACTUAL', label: '实际' }],
      categories: [{ value: 'FOOD', label: '餐饮' }],
      visibilities: [{ value: 'PERSONAL', label: '个人' }],
      participants: [], entries: [], settlements: [],
      totals: amount ? [{ currency: 'CNY', type: 'ACTUAL', category: 'FOOD', visibility: 'PERSONAL', amount }] : [],
    })
    const expenseApi = { overview: vi.fn().mockResolvedValueOnce(expenseOverview(null))
      .mockResolvedValue(expenseOverview('24.50')) }
    const metadataSpy = vi.spyOn(itineraryExpenseHttp, 'overview').mockResolvedValue(expenseOverview(null))
    const overviewSpy = vi.spyOn(itineraryExecutionHttp, 'overview')
      .mockResolvedValue({ planned: [], visits: [], inProgress: true })
    const createSpy = vi.spyOn(itineraryExecutionHttp, 'create').mockResolvedValue({ id: '400' })
    const collaborationApi = { listMembers: vi.fn().mockResolvedValue([
      { memberId: '1', displayName: '负责人', owner: true, state: 'ACTIVE', role: null },
    ]) }
    const wrapper = await mountEditor({ get: vi.fn().mockResolvedValue(initial) }, null, null, null, collaborationApi, expenseApi)
    try {
      const buttons = () => wrapper.findAll('button')
      await buttons().find(button => button.text() === '预算与费用').trigger('click')
      await buttons().find(button => button.text() === '旅行执行').trigger('click')
      await flushPromises()
      expect(wrapper.get('#itinerary-expense-workspace').text()).toContain('还没有费用记录')
      await wrapper.get('#expense-amount').setValue('12.00')
      await wrapper.get('#execution-place').setValue('西湖')
      await wrapper.get('#execution-visited').setValue('2026-10-01T10:00')
      await wrapper.get('form[aria-label="记录实际到访"]').trigger('submit')
      await flushPromises()
      expect(expenseApi.overview).toHaveBeenCalledTimes(1)
      await wrapper.get('#execution-place').setValue('西湖')
      await wrapper.get('#execution-visited').setValue('2026-10-01T10:00')
      await wrapper.get('#itinerary-execution-workspace input[type="checkbox"]').setValue(true)
      await wrapper.get('#execution-cost').setValue('24.50')
      await wrapper.get('form[aria-label="记录实际到访"]').trigger('submit')
      await flushPromises()
      expect(wrapper.get('#itinerary-expense-workspace').text()).toContain('24.50 CNY')
      expect(wrapper.get('#expense-amount').element.value).toBe('12.00')
    } finally {
      wrapper.unmount()
      store.commit('clearMember')
      metadataSpy.mockRestore()
      overviewSpy.mockRestore()
      createSpy.mockRestore()
    }
  })

  it('多次保存到访后，较晚返回的旧费用请求不能覆盖最新汇总', async () => {
    store.commit('setMember', { id: '1', name: '负责人' })
    const initial = { ...detail(), status: 'IN_PROGRESS' }
    const overview = (amount) => ({
      baseCurrency: 'CNY', writableTypes: ['ACTUAL'], participants: [], entries: [], settlements: [],
      types: [{ value: 'ACTUAL', label: '实际' }], categories: [{ value: 'FOOD', label: '餐饮' }],
      visibilities: [{ value: 'PERSONAL', label: '个人' }],
      totals: [{ currency: 'CNY', type: 'ACTUAL', category: 'FOOD', visibility: 'PERSONAL', amount }],
    })
    const oldRead = deferred()
    const newRead = deferred()
    const expenseApi = { overview: vi.fn().mockResolvedValueOnce(overview('0.00'))
      .mockReturnValueOnce(oldRead.promise).mockReturnValueOnce(newRead.promise) }
    const metadataSpy = vi.spyOn(itineraryExpenseHttp, 'overview').mockResolvedValue(overview('0.00'))
    const overviewSpy = vi.spyOn(itineraryExecutionHttp, 'overview')
      .mockResolvedValue({ planned: [], visits: [], inProgress: true })
    const createSpy = vi.spyOn(itineraryExecutionHttp, 'create').mockResolvedValue({ id: '400' })
    const collaborationApi = { listMembers: vi.fn().mockResolvedValue([
      { memberId: '1', displayName: '负责人', owner: true, state: 'ACTIVE', role: null },
    ]) }
    const wrapper = await mountEditor({ get: vi.fn().mockResolvedValue(initial) }, null, null, null, collaborationApi, expenseApi)
    try {
      const buttons = () => wrapper.findAll('button')
      await buttons().find(button => button.text() === '预算与费用').trigger('click')
      await buttons().find(button => button.text() === '旅行执行').trigger('click')
      await flushPromises()
      for (const amount of ['10.00', '20.00']) {
        await wrapper.get('#execution-place').setValue('西湖')
        await wrapper.get('#execution-visited').setValue('2026-10-01T10:00')
        await wrapper.get('#itinerary-execution-workspace input[type="checkbox"]').setValue(true)
        await wrapper.get('#execution-cost').setValue(amount)
        await wrapper.get('form[aria-label="记录实际到访"]').trigger('submit')
        await flushPromises()
      }
      newRead.resolve(overview('30.00'))
      await flushPromises()
      oldRead.resolve(overview('10.00'))
      await flushPromises()
      expect(wrapper.get('#itinerary-expense-workspace').text()).toContain('30.00 CNY')
      expect(wrapper.get('#itinerary-expense-workspace').text()).not.toContain('10.00 CNY')
    } finally {
      wrapper.unmount()
      store.commit('clearMember')
      metadataSpy.mockRestore()
      overviewSpy.mockRestore()
      createSpy.mockRestore()
    }
  })

  it('到访费用保存中不能收起执行面板，成功后预算得到刷新', async () => {
    store.commit('setMember', { id: '1', name: '负责人' })
    const initial = { ...detail(), status: 'IN_PROGRESS' }
    const expenses = (amount) => ({
      baseCurrency: 'CNY', writableTypes: ['ACTUAL'], participants: [], entries: [], settlements: [],
      types: [{ value: 'ACTUAL', label: '实际' }], categories: [{ value: 'FOOD', label: '餐饮' }],
      visibilities: [{ value: 'PERSONAL', label: '个人' }],
      totals: [{ currency: 'CNY', type: 'ACTUAL', category: 'FOOD', visibility: 'PERSONAL', amount }],
    })
    const expenseApi = { overview: vi.fn().mockResolvedValueOnce(expenses('0.00')).mockResolvedValue(expenses('24.50')) }
    const metadataSpy = vi.spyOn(itineraryExpenseHttp, 'overview').mockResolvedValue(expenses('0.00'))
    const overviewSpy = vi.spyOn(itineraryExecutionHttp, 'overview')
      .mockResolvedValue({ planned: [], visits: [], inProgress: true })
    const request = deferred()
    const createSpy = vi.spyOn(itineraryExecutionHttp, 'create').mockReturnValue(request.promise)
    const collaborationApi = { listMembers: vi.fn().mockResolvedValue([
      { memberId: '1', displayName: '负责人', owner: true, state: 'ACTIVE', role: null },
    ]) }
    const wrapper = await mountEditor({ get: vi.fn().mockResolvedValue(initial) }, null, null, null, collaborationApi, expenseApi)
    try {
      const button = label => wrapper.findAll('button').find(item => item.text() === label)
      await button('预算与费用').trigger('click')
      await button('旅行执行').trigger('click')
      await flushPromises()
      await wrapper.get('#execution-place').setValue('西湖')
      await wrapper.get('#execution-visited').setValue('2026-10-01T10:00')
      await wrapper.get('#itinerary-execution-workspace input[type="checkbox"]').setValue(true)
      await wrapper.get('#execution-cost').setValue('24.50')
      await wrapper.get('form[aria-label="记录实际到访"]').trigger('submit')
      expect(button('旅行执行').element.disabled).toBe(true)
      expect(wrapper.get('form[aria-label="基本信息"] button[type="submit"]').element.disabled).toBe(true)
      request.resolve({ id: '400' })
      await flushPromises()
      expect(wrapper.get('#itinerary-expense-workspace').text()).toContain('24.50 CNY')
      expect(button('旅行执行').element.disabled).toBe(false)
    } finally {
      wrapper.unmount()
      store.commit('clearMember')
      metadataSpy.mockRestore()
      overviewSpy.mockRestore()
      createSpy.mockRestore()
    }
  })
  it('按日期展示条目，键盘按钮可排序且焦点不丢失', async () => {
    const api = {
      get: vi.fn().mockResolvedValue(detail()),
      reorderItems: vi.fn().mockResolvedValue({ version: 2 }),
    }
    const wrapper = await mountEditor(api)
    const moveDown = wrapper.get('button[aria-label="下移 西湖散步"]')
    moveDown.element.focus()
    await moveDown.trigger('click')
    await flushPromises()

    expect(api.reorderItems.mock.calls[0][2]).toMatchObject({
      expectedVersion: 1, payload: { itemIds: ['41', '40'] },
    })
    expect(wrapper.get('[role="status"]').text()).toContain('已保存')
    expect(document.activeElement.getAttribute('aria-label')).toBe('上移 西湖散步')
    expect(wrapper.text()).toContain('未定时间')
  })

  it('提供基本信息、目的地、条目和状态操作，并在删除前确认', async () => {
    vi.spyOn(window, 'confirm').mockReturnValue(true)
    const api = {
      get: vi.fn().mockResolvedValue(detail()),
      updateOverview: vi.fn().mockResolvedValue({ version: 2 }),
      replaceDestinations: vi.fn().mockResolvedValue({ version: 3 }),
      addItem: vi.fn().mockResolvedValue({ version: 4, itemId: '99' }),
      deleteItem: vi.fn().mockResolvedValue({ version: 5 }),
      transition: vi.fn().mockResolvedValue({ version: 6 }),
    }
    const wrapper = await mountEditor(api)
    expect(wrapper.get('form[aria-label="基本信息"]')).toBeTruthy()
    expect(wrapper.get('form[aria-label="目的地"]')).toBeTruthy()
    await wrapper.findAll('.itinerary-day__header button')[0].trigger('click')
    expect(wrapper.get('form[aria-label="安排项"]')).toBeTruthy()
    await wrapper.get('button[aria-label="删除 午餐"]').trigger('click')
    await flushPromises()
    expect(window.confirm).toHaveBeenCalled()
    expect(api.deleteItem).toHaveBeenCalledWith('10', '41', expect.any(Object))
    expect(wrapper.get('button[aria-label="将状态改为 PLANNED"]')).toBeTruthy()
  })

  it('版本冲突显示重载入口，不把失败显示成已保存', async () => {
    const conflict = Object.assign(new Error('行程已被更新，请重新加载'), {
      status: 409, errorCode: 'VERSION_CONFLICT',
    })
    const api = {
      get: vi.fn().mockResolvedValue(detail()),
      reorderItems: vi.fn().mockRejectedValue(conflict),
    }
    const wrapper = await mountEditor(api)
    await wrapper.get('button[aria-label="下移 西湖散步"]').trigger('click')
    await flushPromises()
    expect(wrapper.get('[role="alert"]').text()).toContain('重新加载')
    expect(wrapper.get('button[aria-label="重新加载行程"]')).toBeTruthy()
    expect(wrapper.get('[role="status"]').text()).not.toContain('已保存')
  })

  it('写命令在途和投影重读期间禁用其他写入口，避免取消已排队命令', async () => {
    const pending = deferred()
    const api = {
      get: vi.fn().mockResolvedValue(detail()),
      updateOverview: vi.fn().mockReturnValue(pending.promise),
    }
    const wrapper = await mountEditor(api)

    await wrapper.get('form[aria-label="基本信息"]').trigger('submit')
    expect(wrapper.get('form[aria-label="目的地"] button[type="submit"]').attributes('disabled')).toBeDefined()
    expect(wrapper.get('button[aria-label="将状态改为 PLANNED"]').attributes('disabled')).toBeDefined()
    expect(wrapper.get('.itinerary-day__header button').attributes('disabled')).toBeDefined()

    pending.resolve({ version: 2 })
    await flushPromises()
    expect(api.get).toHaveBeenCalledTimes(2)
    expect(wrapper.get('form[aria-label="目的地"] button[type="submit"]').attributes('disabled')).toBeUndefined()
  })

  it('命令成功但投影重读失败时明确提示已保存并提供重新加载', async () => {
    const api = {
      get: vi.fn()
        .mockResolvedValueOnce(detail())
        .mockRejectedValueOnce(new Error('网络暂不可用')),
      updateOverview: vi.fn().mockResolvedValue({ version: 2 }),
    }
    const wrapper = await mountEditor(api)

    await wrapper.get('form[aria-label="基本信息"]').trigger('submit')
    await flushPromises()

    expect(wrapper.get('[role="alert"]').text()).toContain('更改已保存，但最新内容未加载')
    expect(wrapper.get('button[aria-label="重新加载行程"]')).toBeTruthy()
    expect(wrapper.get('[role="status"]').text()).not.toContain('保存失败')
  })

  it('确认 AI 建议期间禁用手工编辑，成功后替换为正式行程快照', async () => {
    const confirmation = deferred()
    const refreshed = { ...detail(), title: 'AI 确认后的杭州周末', version: 2 }
    const api = { get: vi.fn().mockResolvedValueOnce(detail()).mockResolvedValueOnce(refreshed) }
    const planningApi = {
      getRequest: vi.fn().mockResolvedValue({
        id: '100', itineraryId: '10', version: 3, status: 'READY',
        startDate: '2026-09-01', endDate: '2026-09-02', budgetAmount: 2000,
        budgetCurrency: 'CNY', partySize: 2,
        preferences: { pace: 'BALANCED', tags: [], notes: '' },
        destinations: [{ name: '杭州', countryCode: 'CN', timeZone: 'Asia/Shanghai' }],
      }),
      listProposals: vi.fn().mockResolvedValue([{
        id: '200', requestId: '100', itineraryId: '10', baseItineraryVersion: 1,
        comparedItineraryVersion: 1, status: 'READY', summary: '新增早餐',
        knowledgeReferenceIds: [], operations: [{
          operationKey: 'add-breakfast', type: 'ADD_ITEM', summary: '新增早餐',
          targetDate: '2026-09-01', beforeItem: null,
          afterItem: { date: '2026-09-01', title: '早餐' }, dependencies: [],
        }],
      }]),
      confirm: vi.fn().mockReturnValue(confirmation.promise),
    }
    const wrapper = await mountEditor(api, planningApi)
    await wrapper.get('button[aria-label="打开 AI 行程规划"]').trigger('click')
    await flushPromises()
    await wrapper.get('button[aria-label="确认并写入行程"]').trigger('click')
    expect(wrapper.get('form[aria-label="基本信息"] button[type="submit"]').attributes('disabled')).toBeDefined()

    confirmation.resolve({ proposalId: '200', confirmed: true, resultVersion: 2, replayed: false })
    await flushPromises()
    expect(api.get).toHaveBeenCalledTimes(2)
    expect(wrapper.get('h1').text()).toContain('AI 确认后的杭州周末')
    expect(wrapper.get('form[aria-label="基本信息"] button[type="submit"]').attributes('disabled')).toBeUndefined()
  })

  it('确认预订参考后只重读正式行程快照，并在确认期间禁用编辑写入口', async () => {
    const confirmation = deferred()
    const refreshed = { ...detail(), title: '已加入酒店参考的杭州周末', version: 2 }
    const api = { get: vi.fn().mockResolvedValueOnce(detail()).mockResolvedValueOnce(refreshed) }
    const bookingReferenceApi = {
      list: vi.fn().mockResolvedValue([]),
      search: vi.fn().mockResolvedValue({
        status: 'LIVE', stale: false, items: [{
          candidateToken: 'signed', type: 'HOTEL', title: '西湖边酒店', summary: null, placeName: '杭州',
          sourceKind: 'EXTERNAL', sourceName: '测试供应商', sourceUpdatedAt: '2026-09-01T08:00:00Z',
          referencePrice: 688, currency: 'CNY', externalUrl: null,
        }],
      }),
      confirm: vi.fn().mockReturnValue(confirmation.promise),
    }
    const wrapper = await mountEditor(api, null, null, bookingReferenceApi)

    await wrapper.get('button[aria-label="打开预订参考"]').trigger('click')
    await flushPromises()
    await wrapper.get('form[aria-label="检索预订参考"]').trigger('submit')
    await flushPromises()
    await wrapper.get('button[aria-label="加入第 1 天：西湖边酒店"]').trigger('click')
    expect(wrapper.get('form[aria-label="基本信息"] button[type="submit"]').attributes('disabled')).toBeDefined()

    confirmation.resolve({ referenceId: '90', itemId: '91', version: 2, replayed: false })
    await flushPromises()
    expect(api.get).toHaveBeenCalledTimes(2)
    expect(wrapper.get('h1').text()).toContain('已加入酒店参考的杭州周末')
  })

  it('可在地点抽屉中搜索并确认地点，保存后展示已确认地点且保留原地点名称', async () => {
    const selected = {
      source: 'AMAP', sourcePlaceId: 'B0FFG', name: '西湖', address: '杭州市西湖区龙井路',
      administrativeAreaCode: '330106', longitude: 120.13026, latitude: 30.23947, coordinateSystem: 'GCJ02',
    }
    const refreshed = detail()
    refreshed.version = 2
    refreshed.days[0].items[0] = {
      ...refreshed.days[0].items[0], placeName: '西湖边入口', placeReference: selected,
    }
    const api = { get: vi.fn().mockResolvedValueOnce(detail()).mockResolvedValueOnce(refreshed) }
    const mapApi = {
      searchPlaces: vi.fn().mockResolvedValue({ items: [selected] }),
      putPlace: vi.fn().mockResolvedValue({ version: 2 }),
    }
    const wrapper = await mountEditor(api, null, mapApi)

    await wrapper.get('button[aria-label="设置地点 西湖散步"]').trigger('click')
    await wrapper.get('input[aria-label="搜索地点"]').setValue('西湖')
    await wrapper.get('button[aria-label="搜索地点"]').trigger('click')
    await flushPromises()
    await wrapper.get('button[aria-label="选择地点 西湖"]').trigger('click')
    await wrapper.get('button[aria-label="确认地点"]').trigger('click')
    await flushPromises()

    expect(mapApi.putPlace).toHaveBeenCalledWith('10', '40', {
      commandId: expect.any(String), expectedVersion: 1, place: selected,
    })
    expect(wrapper.text()).toContain('西湖边入口')
    expect(wrapper.text()).toContain('杭州市西湖区龙井路')
    expect(wrapper.find('[role="dialog"]').exists()).toBe(false)
  })

  it('每日地图默认折叠，展开后才读取该日路线并保留文字路线', async () => {
    window.__LYW_RUNTIME_CONFIG__ = {}
    const api = { get: vi.fn().mockResolvedValue(detail()) }
    const mapApi = { dailyMap: vi.fn().mockResolvedValue({
      itineraryId: '10', dayId: '30', mode: 'WALKING', degraded: false,
      stops: [{ sequence: 1, itemId: '40', title: '西湖散步', placeName: '西湖', status: 'RESOLVED', placeReference: { name: '西湖', longitude: 120.13, latitude: 30.23 } }],
      legs: [],
    }) }
    const wrapper = await mountEditor(api, null, mapApi)
    expect(mapApi.dailyMap).not.toHaveBeenCalled()

    await wrapper.get('button[aria-label="展开第 1 天地图"]').trigger('click')
    await flushPromises()
    expect(mapApi.dailyMap).toHaveBeenCalledWith('10', '30', 'WALKING')
    expect(wrapper.get('[aria-label="每日路线文字说明"]').text()).toContain('1. 西湖散步')
    expect(wrapper.get('button[aria-label="收起第 1 天地图"]').attributes('aria-expanded')).toBe('true')
    delete window.__LYW_RUNTIME_CONFIG__
  })

  it('发布与撤回后重读行程版本，使用最新版本继续更改可见性', async () => {
    store.commit('setMember', { id: '1', name: '负责人' })
    vi.spyOn(window, 'confirm').mockReturnValue(true)
    const publication = deferred()
    const api = {
      get: vi.fn()
        .mockResolvedValueOnce(detail())
        .mockResolvedValueOnce({ ...detail(), version: 2 })
        .mockResolvedValueOnce({ ...detail(), version: 3 }),
      publicationStatus: vi.fn()
        .mockResolvedValueOnce({ publicId: null })
        .mockResolvedValueOnce({ publicId: 'test-public-id' })
        .mockResolvedValueOnce({ publicId: null }),
      setPublication: vi.fn().mockReturnValueOnce(publication.promise).mockResolvedValueOnce(null),
    }
    const collaborationApi = {
      listMembers: vi.fn().mockResolvedValue([
        { memberId: '1', displayName: '负责人', owner: true, state: 'ACTIVE', role: null },
      ]),
      listPendingInvitations: vi.fn().mockResolvedValue([]),
      listNotifications: vi.fn().mockResolvedValue({ items: [], nextCursor: null }),
    }
    const wrapper = await mountEditor(api, null, null, null, collaborationApi)
    const button = (label) => wrapper.findAll('button').find((entry) => entry.text() === label)
    try {
      await button('预览并公开').trigger('click')
      await wrapper.get('form[aria-label="确认公开内容"] input[type="checkbox"]').setValue(true)
      await wrapper.get('form[aria-label="确认公开内容"]').trigger('submit')
      expect(wrapper.get('form[aria-label="基本信息"] button[type="submit"]').element.disabled).toBe(true)

      publication.resolve(null)
      await flushPromises()
      expect(wrapper.get('form[aria-label="基本信息"]').text()).toContain('版本 2')
      await button('撤回公开').trigger('click')
      await flushPromises()
      expect(api.setPublication.mock.calls.map(([, command]) => [command.expectedVersion, command.payload.published]))
        .toEqual([[1, true], [2, false]])
      expect(wrapper.get('form[aria-label="基本信息"]').text()).toContain('版本 3')
    } finally {
      wrapper.unmount()
      store.commit('clearMember')
    }
  })

  it('服务器投影确认当前成员为只读者后，禁用所有行程写入口', async () => {
    store.commit('setMember', { id: '3', name: '只读旅伴' })
    const api = { get: vi.fn().mockResolvedValue(detail()) }
    const collaborationApi = {
      listMembers: vi.fn().mockResolvedValue([
        { memberId: '1', displayName: '负责人', owner: true, state: 'ACTIVE', role: null },
        { memberId: '3', displayName: '只读旅伴', owner: false, state: 'ACTIVE', role: 'READER' },
      ]),
      listPendingInvitations: vi.fn().mockResolvedValue([]),
      listNotifications: vi.fn().mockResolvedValue({ items: [], nextCursor: null }),
    }
    const wrapper = await mountEditor(api, null, null, null, collaborationApi)

    expect(wrapper.get('form[aria-label="基本信息"] button[type="submit"]').attributes('disabled')).toBeDefined()
    expect(wrapper.get('.itinerary-day__header button').attributes('disabled')).toBeDefined()
    await wrapper.get('button[aria-label="打开行程协作"]').trigger('click')
    expect(wrapper.text()).toContain('你拥有只读权限')
    store.commit('clearMember')
  })
})
