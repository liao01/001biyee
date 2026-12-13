import { mount, flushPromises } from '@vue/test-utils'
import { describe, it, expect, vi } from 'vitest'
import ReportAction from './ReportAction.vue'
import Notices from './Notices.vue'
import axios from 'axios'

vi.mock('axios', () => ({ default: { post: vi.fn(), get: vi.fn() } }))
vi.mock('../../utils/baseUrl.js', () => ({ BASE_URL:'http://example.test' }))
vi.mock('../../store/index.js', () => ({ default: { state: {member:{id:1}} } }))

describe('举报与申诉', () => {
  it.each([{postId:'9'}, {commentId:'12'}, {publicId:'id'}])('按公开入口提交举报，网络重试复用命令 %o', async target => {
    axios.post.mockReset().mockRejectedValueOnce(new Error()).mockResolvedValueOnce({status:204})
    const view = mount(ReportAction, { props: { target } })
    await view.get('button').trigger('click')
    await view.get('textarea').setValue('  测试数据举报理由  ')
    await view.get('form').trigger('submit')
    await flushPromises()
    expect(view.text()).toContain('重试')
    await view.get('form').trigger('submit')
    await flushPromises()
    expect(axios.post.mock.calls[0]).toEqual(axios.post.mock.calls[1])
    expect(axios.post).toHaveBeenCalledWith('http://example.test/lyw/web/governance/reports', {
      ...target, reason:'测试数据举报理由', commandId:expect.any(String)
    })
    expect(view.text()).toContain('已提交举报')
  })
  it('举报次数达到上限时提示稍后再试，不显示已提交', async () => {
    axios.post.mockReset().mockRejectedValueOnce({response:{status:429}})
    const view = mount(ReportAction, { props: { target: {postId:'9'} } })
    await view.get('button').trigger('click')
    await view.get('textarea').setValue('测试数据举报理由')
    await view.get('form').trigger('submit')
    await flushPromises()
    expect(view.get('[role=alert]').text()).toBe('举报过于频繁，请稍后再试。')
    expect(view.text()).not.toContain('已提交举报')
  })
  it('只允许有效处置提交申诉，成功后刷新', async () => {
    const item = {commandId:'a', title:'测试数据', outcome:'限制', reason:'说明', canAppeal:true, at:'2026-12-12T00:00:00Z'}
    axios.get.mockResolvedValueOnce({data:{success:true,content:[item,{...item,commandId:'b',canAppeal:false}]}})
      .mockResolvedValueOnce({data:{success:true,content:[{...item,canAppeal:false}]}})
    axios.post.mockReset().mockResolvedValue({status:204})
    const view=mount(Notices)
    await flushPromises()
    expect(view.findAll('article button')).toHaveLength(1)
    await view.get('article button').trigger('click')
    await view.get('textarea').setValue('测试申诉')
    await view.get('form').trigger('submit')
    await flushPromises()
    expect(axios.post).toHaveBeenCalledWith('http://example.test/lyw/web/governance/decisions/a/appeals',expect.objectContaining({reason:'测试申诉'}))
    expect(view.findAll('article button')).toHaveLength(0)
    expect(view.text()).toContain('已提交申诉')
  })
})
