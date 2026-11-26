import { mount } from '@vue/test-utils'
import { describe, expect, it } from 'vitest'

import CollaborationNotificationList from './CollaborationNotificationList.vue'

describe('协作通知列表', () => {
  it('以文字呈现通知状态，并让已读操作保持可访问名称', async () => {
    const wrapper = mount(CollaborationNotificationList, {
      props: {
        notifications: [{ id: '7', itineraryId: '42', notificationType: 'INVITATION_RECEIVED', createdAt: '2026-09-13T02:00:00Z', readAt: null }],
        loading: false,
        error: '',
        hasMore: true,
      },
    })

    expect(wrapper.text()).toContain('收到一项行程协作邀请')
    await wrapper.get('button[aria-label="标记协作通知为已读"]').trigger('click')
    await wrapper.get('button[aria-label="加载更多协作通知"]').trigger('click')
    expect(wrapper.emitted('mark-read')).toEqual([['7']])
    expect(wrapper.emitted('load-more')).toHaveLength(1)
  })
})
