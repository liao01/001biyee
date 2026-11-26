import { describe, expect, it, vi } from 'vitest'

import { createItineraryCollaboration } from './itineraryCollaboration.js'

describe('行程协作状态', () => {
  it('为失败后重试的同一邀请保留 commandId，成功后刷新成员投影', async () => {
    const rejected = Object.assign(new Error('network unavailable'), { errorCode: 'NETWORK' })
    const api = {
      invite: vi.fn().mockRejectedValueOnce(rejected).mockResolvedValueOnce({ id: '99' }),
      listMembers: vi.fn().mockResolvedValue([{ memberId: '1', displayName: '负责人', owner: true, state: 'ACTIVE' }]),
    }
    const collaboration = createItineraryCollaboration({ itineraryId: '42', api, uuid: () => 'stable-command' })

    await expect(collaboration.invite({ inviteeEmail: 'reader@example.com', role: 'READER' })).rejects.toBe(rejected)
    await collaboration.invite({ inviteeEmail: 'reader@example.com', role: 'READER' })

    expect(api.invite).toHaveBeenNthCalledWith(1, '42', {
      commandId: 'stable-command', inviteeEmail: 'reader@example.com', role: 'READER',
    })
    expect(api.invite).toHaveBeenNthCalledWith(2, '42', {
      commandId: 'stable-command', inviteeEmail: 'reader@example.com', role: 'READER',
    })
    expect(api.listMembers).toHaveBeenCalledWith('42')
    expect(collaboration.state.members).toEqual([{ memberId: '1', displayName: '负责人', owner: true, state: 'ACTIVE' }])
  })

  it('从正式成员投影判断当前访问级别，而不是在浏览器复制权限规则', async () => {
    const api = { listMembers: vi.fn().mockResolvedValue([
      { memberId: '1', displayName: '负责人', owner: true, state: 'ACTIVE', role: null },
      { memberId: '2', displayName: '只读协作者', owner: false, state: 'ACTIVE', role: 'READER' },
    ]) }
    const collaboration = createItineraryCollaboration({ itineraryId: '42', api })

    await collaboration.loadMembers()

    expect(collaboration.accessFor('1')).toEqual({ known: true, canEdit: true, isOwner: true })
    expect(collaboration.accessFor('2')).toEqual({ known: true, canEdit: false, isOwner: false })
    expect(collaboration.accessFor('3')).toEqual({ known: true, canEdit: false, isOwner: false })
  })
})
