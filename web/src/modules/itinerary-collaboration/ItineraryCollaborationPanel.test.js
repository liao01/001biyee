import { flushPromises, mount } from '@vue/test-utils'
import { describe, expect, it, vi } from 'vitest'

import ItineraryCollaborationPanel from './ItineraryCollaborationPanel.vue'
import { itineraryCollaborationHttpKey } from './itineraryCollaborationHttp.js'

const members = () => [
  { memberId: '1', displayName: '负责人', owner: true, state: 'ACTIVE', role: null },
  { memberId: '2', displayName: '小林', owner: false, state: 'ACTIVE', role: 'EDITOR' },
  { memberId: '3', displayName: '只读旅伴', owner: false, state: 'ACTIVE', role: 'READER' },
]

const notifications = () => ({ items: [], nextCursor: null })

const mountPanel = async ({ viewerMemberId = '1', api = {} } = {}) => {
  const wrapper = mount(ItineraryCollaborationPanel, {
    props: { itineraryId: '42', itineraryVersion: 6, viewerMemberId, open: true },
    global: { provide: { [itineraryCollaborationHttpKey]: {
      listMembers: vi.fn().mockResolvedValue(members()),
      listNotifications: vi.fn().mockResolvedValue(notifications()),
      ...api,
    } } },
  })
  await flushPromises()
  return wrapper
}

describe('行程协作面板', () => {
  it('负责人可邀请协作者，失败后可使用同一个命令重试', async () => {
    const invite = vi.fn().mockRejectedValueOnce(new Error('网络暂不可用')).mockResolvedValueOnce({ id: '9' })
    const wrapper = await mountPanel({ api: { invite } })

    await wrapper.get('#collaboration-invite-email').setValue('reader@example.com')
    await wrapper.get('form[aria-label="邀请协作成员"]').trigger('submit')
    await flushPromises()
    expect(wrapper.get('[role="alert"]').text()).toContain('网络暂不可用')
    await wrapper.get('button[aria-label="重试协作操作"]').trigger('click')
    await flushPromises()

    expect(invite).toHaveBeenCalledTimes(2)
    expect(invite.mock.calls[0][1]).toMatchObject({ inviteeEmail: 'reader@example.com', role: 'EDITOR' })
    expect(invite.mock.calls[1][1].commandId).toBe(invite.mock.calls[0][1].commandId)
  })

  it('当前成员为只读者时，以服务器成员投影禁用行程编辑并不展示负责人操作', async () => {
    const wrapper = await mountPanel({ viewerMemberId: '3' })

    expect(wrapper.text()).toContain('你拥有只读权限')
    expect(wrapper.find('form[aria-label="邀请协作成员"]').exists()).toBe(false)
    expect(wrapper.emitted('access-change')?.at(-1)).toEqual([{ known: true, canEdit: false, isOwner: false }])
  })

  it('受邀用户先处理当前行程邀请，接受后通知父页面重新读取授权快照', async () => {
    const invitation = { invitationId: '77', itineraryId: '42', role: 'EDITOR' }
    const listMembers = vi.fn().mockResolvedValue(members())
    const accept = vi.fn().mockResolvedValue({ invitationId: '77', state: 'ACTIVE' })
    const listPendingInvitations = vi.fn()
      .mockResolvedValueOnce([invitation])
      .mockResolvedValueOnce([])
    const wrapper = await mountPanel({
      viewerMemberId: '9',
      api: { listMembers, listPendingInvitations, accept },
    })

    expect(listMembers).not.toHaveBeenCalled()
    await wrapper.findAll('button').find((button) => button.text() === '接受').trigger('click')
    await flushPromises()

    expect(accept).toHaveBeenCalledWith('77', expect.objectContaining({ commandId: expect.any(String) }))
    expect(wrapper.emitted('changed')).toHaveLength(1)
  })
})
