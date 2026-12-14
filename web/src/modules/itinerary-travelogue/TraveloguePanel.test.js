import { mount, flushPromises } from '@vue/test-utils'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { webcrypto } from 'node:crypto'
import TraveloguePanel from './TraveloguePanel.vue'
describe('TraveloguePanel', () => {
  beforeEach(() => {
    sessionStorage.clear()
    vi.stubGlobal('crypto', webcrypto)
  })
  it('distinguishes hidden and visible posts without allowing a second publication', async () => {
    const hidden = { id: '200', title: '受限游记', content: '正文', version: 2, postId: '400', publiclyVisible: false }
    const restored = { ...hidden, id: '201', title: '恢复游记', postId: '401', publiclyVisible: true }
    const api = { list: vi.fn().mockResolvedValue([hidden, restored]), categories: vi.fn().mockResolvedValue([]) }
    const executionApi = { comparison: vi.fn().mockResolvedValue({ actual: [] }) }
    const wrapper = mount(TraveloguePanel, { props: { itineraryId: '100', memberId: '42', api, executionApi } })
    await flushPromises()
    await wrapper.findAll('button').find(b => b.text().startsWith('受限游记')).trigger('click')
    expect(wrapper.text()).toContain('受限游记（当前未公开）')
    expect(wrapper.text()).toContain('当前未公开，帖子编号：400')
    expect(wrapper.text()).not.toContain('确认发布')
    expect(wrapper.get('input[maxlength="255"]').element.disabled).toBe(true)
    await wrapper.findAll('button').find(b => b.text().startsWith('恢复游记')).trigger('click')
    expect(wrapper.text()).toContain('恢复游记（已发布）')
    expect(wrapper.text()).toContain('已发布到社区，帖子编号：401')
    wrapper.unmount()
  })
  it.each([true, false])('uses current visibility after publish or replay (initial visibility %s)', async initialVisibility => {
    const draft = { id: '200', title: '游记', content: '正文', version: 1, postId: null }
    const result = { ...draft, version: 2, postId: '400', publiclyVisible: initialVisibility }
    const api = { list: vi.fn().mockResolvedValueOnce([draft]).mockResolvedValue([{ ...result, publiclyVisible: false }]),
      categories: vi.fn().mockResolvedValue([{ code: 'FOOD', name: '美食' }]), publish: vi.fn().mockResolvedValue(result) }
    const executionApi = { comparison: vi.fn().mockResolvedValue({ actual: [] }) }
    const wrapper = mount(TraveloguePanel, { props: { itineraryId: '100', memberId: '42', api, executionApi } })
    await flushPromises()
    await wrapper.findAll('button').find(b => b.text() === '游记').trigger('click')
    await wrapper.get('select').setValue('FOOD')
    await wrapper.get('input[type=checkbox]').setValue(true)
    await wrapper.findAll('button').find(b => b.text() === '确认发布').trigger('click')
    await vi.waitFor(() => expect(api.publish).toHaveBeenCalledOnce())
    await flushPromises()
    expect(wrapper.text()).not.toContain('已发布')
    expect(wrapper.text()).toContain('当前未公开，帖子编号：400')
    expect(wrapper.find('[role=alert]').exists()).toBe(false)
    wrapper.unmount()
  })
  it('shows a pending-review message instead of claiming publication', async () => {
    const draft = { id: '200', title: '测试游记', content: '测试正文', version: 1, postId: null }
    const api = { list: vi.fn().mockResolvedValue([draft]), categories: vi.fn().mockResolvedValue([{ code: 'FOOD', name: '美食' }]),
      generate: vi.fn(), edit: vi.fn(), publish: vi.fn().mockResolvedValue({ ...draft, reviewId: 'test-review', pendingReview: true }) }
    const executionApi = { comparison: vi.fn().mockResolvedValue({ actual: [] }) }
    const wrapper = mount(TraveloguePanel, { props: { itineraryId: '100', memberId: '42', api, executionApi } })
    await flushPromises()
    await wrapper.findAll('button').find(b => b.text() === '测试游记').trigger('click')
    await wrapper.get('select').setValue('FOOD')
    await wrapper.get('input[type=checkbox]').setValue(true)
    await wrapper.findAll('button').find(b => b.text() === '确认发布').trigger('click')
    await vi.waitFor(() => expect(api.publish).toHaveBeenCalledOnce())
    await flushPromises()
    expect(wrapper.text()).toContain('已提交人工审核')
    expect(wrapper.text()).not.toContain('游记已发布')
    wrapper.unmount()
  })
  it('recovers a pending review after the publish response is lost', async () => {
    const draft = { id: '200', title: '测试游记', content: '测试正文', version: 1, postId: null }
    const api = { list: vi.fn().mockResolvedValue([draft]), categories: vi.fn().mockResolvedValue([{ code: 'FOOD', name: '美食' }]),
      generate: vi.fn(), edit: vi.fn(), publish: vi.fn().mockRejectedValue(new Error('响应丢失')),
      commandStatus: vi.fn().mockResolvedValue({ state: 'pending', draftId: '200', pendingReview: true }) }
    const executionApi = { comparison: vi.fn().mockResolvedValue({ actual: [] }) }
    const wrapper = mount(TraveloguePanel, { props: { itineraryId: '100', memberId: '42', api, executionApi } })
    await flushPromises()
    await wrapper.findAll('button').find(b => b.text() === '测试游记').trigger('click')
    await wrapper.get('select').setValue('FOOD')
    await wrapper.get('input[type=checkbox]').setValue(true)
    await wrapper.findAll('button').find(b => b.text() === '确认发布').trigger('click')
    await vi.waitFor(() => expect(api.publish).toHaveBeenCalledOnce())
    await wrapper.findAll('button').find(b => b.text() === '检查草稿状态').trigger('click')
    await flushPromises()
    expect(wrapper.text()).toContain('已提交人工审核')
    expect(wrapper.text()).not.toContain('放弃发布请求并重新填写')
    wrapper.unmount()
  })
  it('retains the command after a cancellation race and clears it only after a confirmed cancellation', async () => {
    const api = { list: vi.fn().mockResolvedValue([]), categories: vi.fn().mockResolvedValue([]),
      generate: vi.fn().mockRejectedValue(new Error('超时')), edit: vi.fn(), publish: vi.fn(),
      commandStatus: vi.fn().mockResolvedValue({ state: 'missing', draftId: null }),
      cancelCommand: vi.fn().mockRejectedValueOnce(new Error('状态已变化')).mockResolvedValue({ state: 'cancelled' }) }
    const executionApi = { comparison: vi.fn().mockResolvedValue({ actual: [{ id: '300', localDate: '2026-10-01', placeName: '地点' }] }) }
    const wrapper = mount(TraveloguePanel, { props: { itineraryId: '100', memberId: '42', api, executionApi } })
    await flushPromises()
    await wrapper.get('input[type=checkbox]').setValue(true)
    await wrapper.get('textarea').setValue('公开描述')
    await wrapper.findAll('button').find(b => b.text() === '生成草稿').trigger('click')
    await vi.waitFor(() => expect(wrapper.find('[role=alert]').exists()).toBe(true))
    await wrapper.findAll('button').find(b => b.text() === '检查草稿状态').trigger('click')
    await flushPromises()
    await wrapper.findAll('button').find(b => b.text() === '放弃生成请求并重新填写').trigger('click')
    await flushPromises()
    expect(sessionStorage.length).toBe(1)
    await wrapper.findAll('button').find(b => b.text() === '放弃生成请求并重新填写').trigger('click')
    await flushPromises()
    expect(sessionStorage.length).toBe(0)
    wrapper.unmount()
  })
  it('clears a confirmed completed command only after its draft list is refreshed', async () => {
    const draft = { id: '200', title: '游记', content: '内容', version: 1, postId: null }
    const api = { list: vi.fn().mockResolvedValueOnce([]).mockRejectedValueOnce(new Error('不可用')).mockResolvedValue([draft]),
      categories: vi.fn().mockResolvedValue([]), generate: vi.fn().mockRejectedValue(new Error('超时')),
      commandStatus: vi.fn().mockResolvedValue({ state: 'completed', draftId: '200' }), edit: vi.fn(), publish: vi.fn() }
    const executionApi = { comparison: vi.fn().mockResolvedValue({ actual: [{ id: '300', localDate: '2026-10-01', placeName: '地点' }] }) }
    const wrapper = mount(TraveloguePanel, { props: { itineraryId: '100', memberId: '42', api, executionApi } })
    await flushPromises()
    await wrapper.get('input[type=checkbox]').setValue(true)
    await wrapper.get('textarea').setValue('公开描述')
    await wrapper.findAll('button').find(b => b.text() === '生成草稿').trigger('click')
    await vi.waitFor(() => expect(api.generate).toHaveBeenCalledOnce())
    await flushPromises()
    await wrapper.findAll('button').find(b => b.text() === '检查草稿状态').trigger('click')
    await flushPromises()
    expect(sessionStorage.length).toBe(1)
    await wrapper.findAll('button').find(b => b.text() === '检查草稿状态').trigger('click')
    await flushPromises()
    expect(sessionStorage.length).toBe(0)
    expect(wrapper.text()).toContain('请求已完成')
    wrapper.unmount()
  })
  it('keeps pending commands scoped to the authenticated member and itinerary', async () => {
    const api = { list: vi.fn().mockResolvedValue([]), categories: vi.fn().mockResolvedValue([]),
      generate: vi.fn().mockRejectedValue(new Error('超时')), edit: vi.fn(), publish: vi.fn() }
    const executionApi = { comparison: vi.fn().mockResolvedValue({ actual: [{ id: '300', localDate: '2026-10-01', placeName: '地点' }] }) }
    const create = async (memberId, itineraryId) => {
      const wrapper = mount(TraveloguePanel, { props: { itineraryId, memberId, api, executionApi } })
      await flushPromises()
      await wrapper.get('input[type=checkbox]').setValue(true)
      await wrapper.get('textarea').setValue('公开描述')
      await wrapper.findAll('button').find(b => b.text() === '生成草稿').trigger('click')
      await vi.waitFor(() => expect(api.generate).toHaveBeenCalledTimes(
        memberId === '42' && itineraryId === '100' ? 1 : memberId === '43' ? 2 : 3
      ))
      wrapper.unmount()
    }
    await create('42', '100')
    await create('43', '100')
    await create('42', '101')
    expect(new Set(api.generate.mock.calls.map(call => call[1].commandId)).size).toBe(3)
    expect(sessionStorage.length).toBe(3)
  })
  it('does not send a command when a secure digest is unavailable', async () => {
    vi.stubGlobal('crypto', { randomUUID: () => '00000000-0000-0000-0000-000000000001' })
    const api = { list: vi.fn().mockResolvedValue([]), categories: vi.fn().mockResolvedValue([]), generate: vi.fn(), edit: vi.fn(), publish: vi.fn() }
    const executionApi = { comparison: vi.fn().mockResolvedValue({ actual: [{ id: '300', localDate: '2026-10-01', placeName: '地点' }] }) }
    const wrapper = mount(TraveloguePanel, { props: { itineraryId: '100', memberId: '42', api, executionApi } })
    await flushPromises()
    await wrapper.get('input[type=checkbox]').setValue(true)
    await wrapper.get('textarea').setValue('公开描述')
    await wrapper.findAll('button').find(b => b.text() === '生成草稿').trigger('click')
    await flushPromises()
    expect(api.generate).not.toHaveBeenCalled()
    expect(wrapper.get('[role=alert]').text()).toContain('安全')
    wrapper.unmount()
  })
  it('recovers an uncertain edit with its original version after the server has advanced', async () => {
    const original = { id: '200', title: '原题', content: '原文', version: 1, postId: null }
    const saved = { ...original, title: '新题', version: 2 }
    const api = { list: vi.fn().mockResolvedValueOnce([original]).mockResolvedValue([saved]), categories: vi.fn().mockResolvedValue([]), generate: vi.fn(), edit: vi.fn().mockRejectedValueOnce(new Error('超时')).mockResolvedValue(saved), publish: vi.fn() }
    const executionApi = { comparison: vi.fn().mockResolvedValue({ actual: [] }) }
    const props = { itineraryId: '100', memberId: '42', api, executionApi }
    let wrapper = mount(TraveloguePanel, { props })
    await flushPromises()
    await wrapper.findAll('button').find(b => b.text() === '原题').trigger('click')
    await wrapper.get('input[maxlength="255"]').setValue('新题')
    await wrapper.findAll('button').find(b => b.text() === '保存修改').trigger('click')
    await vi.waitFor(() => expect(api.edit).toHaveBeenCalledTimes(1))
    await flushPromises()
    expect(JSON.stringify(sessionStorage)).not.toContain('新题')
    wrapper.unmount()
    wrapper = mount(TraveloguePanel, { props })
    await flushPromises()
    await wrapper.findAll('button').find(b => b.text() === '新题').trigger('click')
    await wrapper.findAll('button').find(b => b.text() === '保存修改').trigger('click')
    await vi.waitFor(() => expect(api.edit).toHaveBeenCalledTimes(2))
    await flushPromises()
    expect(api.edit.mock.calls[1][2]).toEqual(api.edit.mock.calls[0][2])
    expect(sessionStorage.length).toBe(0)
    wrapper.unmount()
  })
  it('recovers an uncertain generation after remount without storing descriptions', async () => {
    const draft = { id: '200', title: '游记', content: '内容', version: 1, postId: null }
    const api = { list: vi.fn().mockResolvedValue([]), categories: vi.fn().mockResolvedValue([]), generate: vi.fn().mockRejectedValueOnce(new Error('超时')).mockResolvedValue(draft), edit: vi.fn(), publish: vi.fn() }
    const executionApi = { comparison: vi.fn().mockResolvedValue({ actual: [{ id: '300', localDate: '2026-10-01', placeName: '地点' }] }) }
    const props = { itineraryId: '100', memberId: '42', api, executionApi }
    let wrapper = mount(TraveloguePanel, { props })
    await flushPromises()
    await wrapper.get('input[type=checkbox]').setValue(true)
    await wrapper.get('textarea').setValue('公开描述')
    await wrapper.findAll('button').find(b => b.text() === '生成草稿').trigger('click')
    // 请求摘要使用 crypto.subtle，flushPromises 不保证其完成；等待可观察结果。
    await vi.waitFor(() => expect(wrapper.text()).toContain('超时'))
    expect(JSON.stringify(sessionStorage)).not.toContain('公开描述')
    wrapper.unmount()
    wrapper = mount(TraveloguePanel, { props })
    await flushPromises()
    await wrapper.get('input[type=checkbox]').setValue(true)
    await wrapper.get('textarea').setValue('不同描述')
    await wrapper.findAll('button').find(b => b.text() === '生成草稿').trigger('click')
    await vi.waitFor(() => expect(wrapper.text()).toContain('恢复原请求内容'))
    expect(api.generate).toHaveBeenCalledTimes(1)
    await wrapper.get('textarea').setValue('公开描述')
    await wrapper.findAll('button').find(b => b.text() === '生成草稿').trigger('click')
    await vi.waitFor(() => expect(api.generate).toHaveBeenCalledTimes(2))
    await flushPromises()
    expect(api.generate.mock.calls[1][1]).toEqual(api.generate.mock.calls[0][1])
    expect(sessionStorage.length).toBe(0)
    wrapper.unmount()
  })
  it('does not issue a different generation command while a prior result is uncertain', async () => {
    const api = { list: vi.fn().mockResolvedValue([]), categories: vi.fn().mockResolvedValue([]), generate: vi.fn().mockRejectedValue(new Error('超时')), edit: vi.fn(), publish: vi.fn() }
    const executionApi = { comparison: vi.fn().mockResolvedValue({ actual: [{ id: '300', localDate: '2026-10-01', placeName: '地点' }] }) }
    const wrapper = mount(TraveloguePanel, { props: { itineraryId: '100', memberId: '42', api, executionApi } })
    await flushPromises()
    await wrapper.get('input[type=checkbox]').setValue(true)
    await wrapper.get('textarea').setValue('原描述')
    await wrapper.findAll('button').find(b => b.text() === '生成草稿').trigger('click')
    await vi.waitFor(() => expect(wrapper.find('[role=alert]').exists()).toBe(true))
    await wrapper.get('textarea').setValue('新描述')
    await wrapper.findAll('button').find(b => b.text() === '生成草稿').trigger('click')
    await vi.waitFor(() => expect(wrapper.get('[role=alert]').text()).toContain('原请求'))
    expect(api.generate).toHaveBeenCalledTimes(1)
    expect(wrapper.get('[role=alert]').text()).toContain('原请求')
  })
  it('retains the generation command after a timeout while the panel is hidden and reopened', async () => {
    const draft = { id: '200', title: '游记', content: '内容', version: 1, postId: null }
    const api = { list: vi.fn().mockResolvedValue([]), categories: vi.fn().mockResolvedValue([]), generate: vi.fn().mockRejectedValueOnce(new Error('超时')).mockResolvedValue(draft), edit: vi.fn(), publish: vi.fn() }
    const executionApi = { comparison: vi.fn().mockResolvedValue({ actual: [{ id: '300', localDate: '2026-10-01', placeName: '地点' }] }) }
    const wrapper = mount(TraveloguePanel, { props: { itineraryId: '100', memberId: '42', api, executionApi } })
    await flushPromises()
    await wrapper.get('input[type=checkbox]').setValue(true)
    await wrapper.get('textarea').setValue('公开内容')
    await wrapper.findAll('button').find(b => b.text() === '生成草稿').trigger('click')
    await vi.waitFor(() => expect(wrapper.find('[role=alert]').exists()).toBe(true))
    await wrapper.get('header button').trigger('click')
    expect(wrapper.emitted('close')).toHaveLength(1)
    await wrapper.findAll('button').find(b => b.text() === '生成草稿').trigger('click')
    await vi.waitFor(() => expect(api.generate).toHaveBeenCalledTimes(2))
    expect(api.generate).toHaveBeenCalledTimes(2)
    expect(api.generate.mock.calls[1][1]).toEqual(api.generate.mock.calls[0][1])
  })
  it('retries an uncertain edit using the same command and keeps input after a list failure', async () => {
    const draft = { id: '200', title: '原题', content: '原文', version: 1, postId: null }
    const saved = { ...draft, title: '新题', version: 2 }
    const api = { list: vi.fn().mockResolvedValueOnce([draft]).mockRejectedValueOnce(new Error('列表暂不可用')), categories: vi.fn().mockResolvedValue([]), generate: vi.fn(), edit: vi.fn().mockRejectedValueOnce(new Error('响应丢失')).mockResolvedValue(saved), publish: vi.fn() }
    const executionApi = { comparison: vi.fn().mockResolvedValue({ actual: [] }) }
    const wrapper = mount(TraveloguePanel, { props: { itineraryId: '100', memberId: '42', api, executionApi } })
    await flushPromises()
    await wrapper.findAll('button').find(b => b.text() === '原题').trigger('click')
    await wrapper.get('input[maxlength="255"]').setValue('新题')
    await wrapper.findAll('button').find(b => b.text() === '保存修改').trigger('click')
    await vi.waitFor(() => expect(api.edit).toHaveBeenCalledTimes(1))
    await flushPromises()
    expect(wrapper.get('input[maxlength="255"]').element.value).toBe('新题')
    await wrapper.findAll('button').find(b => b.text() === '保存修改').trigger('click')
    await vi.waitFor(() => expect(api.edit).toHaveBeenCalledTimes(2))
    await flushPromises()
    expect(api.edit).toHaveBeenCalledTimes(2)
    expect(api.edit.mock.calls[0][2].commandId).toBeTruthy()
    expect(api.edit.mock.calls[1][2]).toEqual(api.edit.mock.calls[0][2])
    expect(wrapper.get('input[maxlength="255"]').element.value).toBe('新题')
  })
  it('sends only selected public descriptions and requires explicit publishing confirmation', async () => {
    const draft = { id: '200', title: 'AI 标题', content: 'AI 正文', version: 1, postId: null }
    const api = { list: vi.fn().mockResolvedValue([draft]), categories: vi.fn().mockResolvedValue([{ code: 'FOOD', name: '美食' }]), generate: vi.fn().mockResolvedValue(draft), edit: vi.fn(), publish: vi.fn().mockResolvedValue({ ...draft, postId: '400' }) }
    const executionApi = { comparison: vi.fn().mockResolvedValue({ actual: [{ id: '300', localDate: '2026-10-01', placeName: '私有地点', experience: '私人体验', actualCost: 100 }] }) }
    const wrapper = mount(TraveloguePanel, { props: { itineraryId: '100', memberId: '42', api, executionApi } })
    await flushPromises()
    await wrapper.get('input[type=checkbox]').setValue(true)
    await wrapper.get('textarea').setValue('公开的湖边散步')
    await wrapper.findAll('button').find(b => b.text() === '生成草稿').trigger('click')
    await vi.waitFor(() => expect(api.generate).toHaveBeenCalledTimes(1))
    await flushPromises()
    expect(api.generate.mock.calls[0][1].selected).toEqual([{ visitId: '300', publicDescription: '公开的湖边散步' }])
    await wrapper.findAll('button').find(b => b.text() === '确认发布').trigger('click')
    await flushPromises()
    expect(api.publish).not.toHaveBeenCalled()
    await wrapper.get('select').setValue('FOOD')
    await wrapper.findAll('input[type=checkbox]')[1].setValue(true)
    await wrapper.findAll('button').find(b => b.text() === '确认发布').trigger('click')
    await vi.waitFor(() => expect(api.publish).toHaveBeenCalledTimes(1))
    await flushPromises()
    expect(api.publish.mock.calls[0][2]).toMatchObject({ confirmed: true, version: 1, category: 'FOOD' })
  })
  it.each(['edit', 'publish'])('requires explicit reload when completed %s races with another tab', async (kind) => {
    const original = { id: '200', title: '原题', content: '原文', version: 1, postId: null }
    const newer = { ...original, title: '另一页的新题', content: '另一页正文', version: 3 }
    const api = { list: vi.fn().mockResolvedValueOnce([original]).mockResolvedValue([newer]), categories: vi.fn().mockResolvedValue([{ code: 'FOOD', name: '美食' }]), generate: vi.fn(), edit: vi.fn().mockRejectedValue(new Error('响应丢失')), publish: vi.fn().mockRejectedValue(new Error('响应丢失')), commandStatus: vi.fn().mockResolvedValue({ state: 'completed', draftId: '200' }) }
    const executionApi = { comparison: vi.fn().mockResolvedValue({ actual: [] }) }
    const wrapper = mount(TraveloguePanel, { props: { itineraryId: '100', memberId: '42', api, executionApi } })
    await flushPromises()
    await wrapper.findAll('button').find(b => b.text() === '原题').trigger('click')
    if (kind === 'edit') await wrapper.get('input[maxlength="255"]').setValue('本页修改')
    else { await wrapper.get('select').setValue('FOOD'); await wrapper.get('input[type=checkbox]').setValue(true) }
    await wrapper.findAll('button').find(b => b.text() === (kind === 'edit' ? '保存修改' : '确认发布')).trigger('click')
    await vi.waitFor(() => expect(api[kind]).toHaveBeenCalledTimes(1)); await flushPromises()
    await wrapper.findAll('button').find(b => b.text() === '检查草稿状态').trigger('click'); await flushPromises()
    expect(wrapper.text()).toContain('版本')
    expect(wrapper.get('input[maxlength="255"]').element.value).toBe(kind === 'edit' ? '本页修改' : '原题')
    await wrapper.findAll('button').find(b => b.text() === '保存修改').trigger('click'); await flushPromises()
    expect(api.edit).toHaveBeenCalledTimes(kind === 'edit' ? 1 : 0)
    await wrapper.findAll('button').find(b => b.text() === '重新载入最新草稿').trigger('click')
    expect(wrapper.get('input[maxlength="255"]').element.value).toBe('另一页的新题')
    wrapper.unmount()
  })
  it('detects publication in another tab after replaying an old edit response', async () => {
    const original = { id: '200', title: '原题', content: '原文', version: 1, postId: null }
    const saved = { ...original, title: '本页修改', version: 2 }
    const published = { ...saved, version: 3, postId: '400' }
    const api = { list: vi.fn().mockResolvedValueOnce([original]).mockResolvedValue([published]), categories: vi.fn().mockResolvedValue([]), edit: vi.fn().mockRejectedValueOnce(new Error('响应丢失')).mockResolvedValue(saved), generate: vi.fn(), publish: vi.fn() }
    const wrapper = mount(TraveloguePanel, { props: { itineraryId: '100', memberId: '42', api, executionApi: { comparison: vi.fn().mockResolvedValue({ actual: [] }) } } })
    await flushPromises(); await wrapper.findAll('button').find(b => b.text() === '原题').trigger('click')
    await wrapper.get('input[maxlength="255"]').setValue('本页修改')
    await wrapper.findAll('button').find(b => b.text() === '保存修改').trigger('click')
    await vi.waitFor(() => expect(wrapper.find('[role=alert]').exists()).toBe(true))
    await wrapper.findAll('button').find(b => b.text() === '保存修改').trigger('click')
    await vi.waitFor(() => expect(api.edit).toHaveBeenCalledTimes(2)); await flushPromises()
    expect(wrapper.text()).toContain('版本')
    await wrapper.findAll('button').find(b => b.text() === '重新载入最新草稿').trigger('click')
    expect(wrapper.text()).toContain('帖子编号：400')
    expect(wrapper.get('input[maxlength="255"]').element.disabled).toBe(true)
    wrapper.unmount()
  })

})
