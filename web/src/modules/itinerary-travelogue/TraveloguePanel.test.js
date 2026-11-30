import { mount, flushPromises } from '@vue/test-utils'
import { describe, expect, it, vi } from 'vitest'
import TraveloguePanel from './TraveloguePanel.vue'
describe('TraveloguePanel', () => {
  it('sends only selected public descriptions and requires explicit publishing confirmation', async () => {
    const draft = { id: '200', title: 'AI 标题', content: 'AI 正文', version: 1, postId: null }
    const api = { list: vi.fn().mockResolvedValue([draft]), categories: vi.fn().mockResolvedValue([{ code: 'FOOD', name: '美食' }]), generate: vi.fn().mockResolvedValue(draft), edit: vi.fn(), publish: vi.fn().mockResolvedValue({ ...draft, postId: '400' }) }
    const executionApi = { comparison: vi.fn().mockResolvedValue({ actual: [{ id: '300', localDate: '2026-10-01', placeName: '私有地点', experience: '私人体验', actualCost: 100 }] }) }
    const wrapper = mount(TraveloguePanel, { props: { itineraryId: '100', api, executionApi } })
    await flushPromises()
    await wrapper.get('input[type=checkbox]').setValue(true)
    await wrapper.get('textarea').setValue('公开的湖边散步')
    await wrapper.findAll('button').find(b => b.text() === '生成草稿').trigger('click')
    await flushPromises()
    expect(api.generate.mock.calls[0][1].selected).toEqual([{ visitId: '300', publicDescription: '公开的湖边散步' }])
    await wrapper.findAll('button').find(b => b.text() === '确认发布').trigger('click')
    await flushPromises()
    expect(api.publish).not.toHaveBeenCalled()
    await wrapper.get('select').setValue('FOOD')
    await wrapper.findAll('input[type=checkbox]')[1].setValue(true)
    await wrapper.findAll('button').find(b => b.text() === '确认发布').trigger('click')
    await flushPromises()
    expect(api.publish.mock.calls[0][2]).toMatchObject({ confirmed: true, version: 1, category: 'FOOD' })
  })
})
