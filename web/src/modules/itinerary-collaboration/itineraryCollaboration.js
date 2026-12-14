import { reactive } from 'vue'

const cleanEmail = (value) => String(value || '').trim().toLowerCase()

export function createItineraryCollaboration({ itineraryId, api, uuid = () => crypto.randomUUID() }) {
  const id = String(itineraryId)
  const commandIds = new Map()
  const state = reactive({
    members: [],
    pendingInvitations: [],
    notifications: [],
    nextNotificationCursor: null,
    loadingMembers: false,
    loadingNotifications: false,
    pending: new Set(),
    error: null,
  })

  const commandFor = (key) => {
    if (!commandIds.has(key)) commandIds.set(key, uuid())
    return commandIds.get(key)
  }

  const invoke = async (key, request, { refreshMembers = false, refreshInvitations = false } = {}) => {
    if (state.pending.has(key)) return null
    state.pending.add(key)
    state.error = null
    try {
      const result = await request(commandFor(key))
      commandIds.delete(key)
      if (refreshMembers) await collaboration.loadMembers()
      if (refreshInvitations) await collaboration.loadPendingInvitations()
      return result
    } catch (error) {
      state.error = error
      throw error
    } finally {
      state.pending.delete(key)
    }
  }

  const collaboration = {
    state,
    isPending: (key) => state.pending.has(key),
    async loadMembers() {
      state.loadingMembers = true
      try {
        state.members = await api.listMembers(id)
        return state.members
      } catch (error) {
        state.error = error
        throw error
      } finally {
        state.loadingMembers = false
      }
    },
    async loadPendingInvitations() {
      if (!api.listPendingInvitations) return []
      try {
        state.pendingInvitations = await api.listPendingInvitations()
        return state.pendingInvitations
      } catch (error) {
        state.error = error
        throw error
      }
    },
    accessFor(memberId) {
      const member = state.members.find((entry) => String(entry.memberId) === String(memberId))
      if (!member) return { known: state.members.length > 0, canEdit: false, isOwner: false }
      const active = member.state === 'ACTIVE'
      return {
        known: true,
        canEdit: active && (member.owner || member.role === 'EDITOR'),
        isOwner: active && Boolean(member.owner),
      }
    },
    invite({ inviteeEmail, role }) {
      const email = cleanEmail(inviteeEmail)
      return invoke(`invite:${email}:${role}`, (commandId) => api.invite(id, { commandId, inviteeEmail: email, role }), {
        refreshMembers: true,
      })
    },
    accept(invitationId) {
      return invoke(`accept:${invitationId}`, (commandId) => api.accept(invitationId, { commandId }), {
        refreshMembers: true,
        refreshInvitations: true,
      })
    },
    decline(invitationId) {
      return invoke(`decline:${invitationId}`, (commandId) => api.decline(invitationId, { commandId }), {
        refreshInvitations: true,
      })
    },
    changeRole(memberId, role) {
      return invoke(`role:${memberId}:${role}`, (commandId) => api.changeRole(id, memberId, { commandId, role }), {
        refreshMembers: true,
      })
    },
    remove(memberId) {
      return invoke(`remove:${memberId}`, (commandId) => api.remove(id, memberId, { commandId }), {
        refreshMembers: true,
      })
    },
    transferOwnership(memberId, expectedVersion) {
      return invoke(`transfer:${memberId}:${expectedVersion}`, (commandId) => api.transferOwnership(id, {
        commandId, memberId, expectedVersion,
      }), { refreshMembers: true })
    },
    async loadNotifications({ append = false } = {}) {
      state.loadingNotifications = true
      state.error = null
      try {
        const page = await api.listNotifications({
          cursor: append ? state.nextNotificationCursor : undefined,
          limit: 20,
        })
        state.notifications = append ? [...state.notifications, ...page.items] : page.items
        state.nextNotificationCursor = page.nextCursor || null
        return page
      } catch (error) {
        state.error = error
        throw error
      } finally {
        state.loadingNotifications = false
      }
    },
    async markNotificationRead(notificationId) {
      const notification = state.notifications.find((entry) => String(entry.id) === String(notificationId))
      if (!notification || notification.readAt) return
      const key = `notice:${notificationId}`
      if (state.pending.has(key)) return
      state.pending.add(key)
      state.error = null
      try {
        await api.markNotificationRead(notificationId)
        notification.readAt = new Date().toISOString()
      } catch (error) {
        state.error = error
        throw error
      } finally {
        state.pending.delete(key)
      }
    },
  }
  return collaboration
}
