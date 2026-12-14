import request from '../../utils/request.js'

export class ItineraryCollaborationHttpError extends Error {
  constructor(message, { status, errorCode } = {}) {
    super(message)
    this.name = 'ItineraryCollaborationHttpError'
    this.status = status
    this.errorCode = errorCode
  }
}

export const itineraryCollaborationHttpKey = Symbol('itineraryCollaborationHttp')

const normalizeIds = (value, key = '') => {
  if (value == null) return value
  if (Array.isArray(value)) return value.map((entry) => normalizeIds(entry))
  if (typeof value === 'object') {
    return Object.fromEntries(Object.entries(value).map(([childKey, child]) => [
      childKey, normalizeIds(child, childKey),
    ]))
  }
  if ((key === 'id' || key.endsWith('Id')) && (typeof value === 'number' || typeof value === 'bigint')) return String(value)
  return value
}

const read = async (operation) => {
  try {
    const { data } = await operation
    if (!data?.success) {
      throw new ItineraryCollaborationHttpError(data?.message || '协作请求未成功', {
        errorCode: data?.content?.errorCode,
      })
    }
    return normalizeIds(data.content)
  } catch (error) {
    if (error instanceof ItineraryCollaborationHttpError) throw error
    const response = error.response
    throw new ItineraryCollaborationHttpError(response?.data?.message || '协作请求暂时无法完成', {
      status: response?.status,
      errorCode: response?.data?.content?.errorCode,
    })
  }
}

export const createItineraryCollaborationHttp = (http = request) => {
  const root = (itineraryId) => `/lyw/web/itineraries/${itineraryId}`
  const send = (method, url, data, params) => read(http.request({
    method,
    url,
    ...(data === undefined ? {} : { data }),
    ...(params === undefined ? {} : { params }),
  }))
  return {
    listMembers: (itineraryId) => send('get', `${root(itineraryId)}/members`),
    listPendingInvitations: () => send('get', '/lyw/web/itinerary-member-invitations/pending'),
    invite: (itineraryId, command) => send('post', `${root(itineraryId)}/member-invitations`, command),
    accept: (invitationId, command) => send('post', `/lyw/web/itinerary-member-invitations/${invitationId}/accept`, command),
    decline: (invitationId, command) => send('post', `/lyw/web/itinerary-member-invitations/${invitationId}/decline`, command),
    changeRole: (itineraryId, memberId, command) => send('patch', `${root(itineraryId)}/members/${memberId}`, command),
    remove: (itineraryId, memberId, command) => send('delete', `${root(itineraryId)}/members/${memberId}`, command),
    transferOwnership: (itineraryId, command) => send('post', `${root(itineraryId)}/ownership-transfers`, command),
    listNotifications: ({ cursor, limit = 20 } = {}) => send(
      'get', '/lyw/web/itinerary-collaboration-notifications', undefined, { cursor, limit },
    ),
    markNotificationRead: (notificationId) => send(
      'patch', `/lyw/web/itinerary-collaboration-notifications/${notificationId}/read`,
    ),
  }
}

export const itineraryCollaborationHttp = createItineraryCollaborationHttp()
