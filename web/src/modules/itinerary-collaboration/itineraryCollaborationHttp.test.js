import { describe, expect, it } from 'vitest'

import { createItineraryCollaborationHttp } from './itineraryCollaborationHttp.js'

describe('行程协作 HTTP 适配器', () => {
  it('以正式路径、动词和统一命令外壳调用协作接口', async () => {
    const calls = []
    const http = { request: async (config) => {
      calls.push(config)
      return { data: { success: true, content: { itineraryId: 42, memberId: 8, id: 3 } } }
    } }
    const api = createItineraryCollaborationHttp(http)
    const command = { commandId: 'command-1' }

    await api.listMembers('42')
    await api.invite('42', { ...command, inviteeEmail: 'reader@example.com', role: 'READER' })
    await api.accept('8', command)
    await api.decline('8', command)
    await api.changeRole('42', '8', { ...command, role: 'EDITOR' })
    await api.remove('42', '8', command)
    await api.transferOwnership('42', { ...command, expectedVersion: 5, memberId: '8' })
    await api.listNotifications({ cursor: 'cursor-1', limit: 10 })
    await api.markNotificationRead('3')

    expect(calls).toEqual([
      { method: 'get', url: '/lyw/web/itineraries/42/members' },
      { method: 'post', url: '/lyw/web/itineraries/42/member-invitations', data: { ...command, inviteeEmail: 'reader@example.com', role: 'READER' } },
      { method: 'post', url: '/lyw/web/itinerary-member-invitations/8/accept', data: command },
      { method: 'post', url: '/lyw/web/itinerary-member-invitations/8/decline', data: command },
      { method: 'patch', url: '/lyw/web/itineraries/42/members/8', data: { ...command, role: 'EDITOR' } },
      { method: 'delete', url: '/lyw/web/itineraries/42/members/8', data: command },
      { method: 'post', url: '/lyw/web/itineraries/42/ownership-transfers', data: { ...command, expectedVersion: 5, memberId: '8' } },
      { method: 'get', url: '/lyw/web/itinerary-collaboration-notifications', params: { cursor: 'cursor-1', limit: 10 } },
      { method: 'patch', url: '/lyw/web/itinerary-collaboration-notifications/3/read' },
    ])
  })

  it('把服务端拒绝转换为可分类且不泄漏响应细节的错误', async () => {
    const http = { request: async () => {
      const error = new Error('raw downstream detail')
      error.response = { status: 409, data: { success: false, message: '邀请已处理', content: { errorCode: 'IDEMPOTENCY_CONFLICT' } } }
      throw error
    } }

    await expect(createItineraryCollaborationHttp(http).invite('42', {
      commandId: 'command-1', inviteeEmail: 'reader@example.com', role: 'READER',
    })).rejects.toMatchObject({
      name: 'ItineraryCollaborationHttpError', status: 409, errorCode: 'IDEMPOTENCY_CONFLICT', message: '邀请已处理',
    })
  })
})
