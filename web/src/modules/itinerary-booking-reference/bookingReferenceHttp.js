import request from '../../utils/request.js'
import { normalizeIds } from '../itinerary/itineraryHttp.js'

const ROOT = '/lyw/web/itineraries'

export class BookingReferenceHttpError extends Error {
  constructor(message, { status, errorCode, cause } = {}) {
    super(message, { cause })
    this.name = 'BookingReferenceHttpError'
    this.status = status
    this.errorCode = errorCode
  }
}

export const bookingReferenceHttpKey = Symbol('bookingReferenceHttp')

const read = async (operation) => {
  try {
    const { data } = await operation
    if (!data?.success) {
      throw new BookingReferenceHttpError(data?.message || '预订参考请求未成功', {
        errorCode: data?.content?.errorCode,
      })
    }
    return normalizeIds(data.content)
  } catch (error) {
    if (error instanceof BookingReferenceHttpError) throw error
    const response = error.response
    throw new BookingReferenceHttpError(
      response?.data?.message || error.message || '预订参考请求失败',
      {
        status: response?.status,
        errorCode: response?.data?.content?.errorCode,
        cause: error,
      },
    )
  }
}

export const createBookingReferenceHttp = (http = request) => {
  const root = (itineraryId) => `${ROOT}/${itineraryId}/booking-references`
  const send = (method, url, data, params) => read(http.request({
    method,
    url,
    ...(data === undefined ? {} : { data }),
    ...(params === undefined ? {} : { params }),
  }))
  return {
    search: (itineraryId, params) => send('get', `${root(itineraryId)}/search`, undefined, params),
    list: (itineraryId) => send('get', root(itineraryId)),
    confirm: (itineraryId, command) => send('post', `${root(itineraryId)}/confirm`, command),
    confirmManual: (itineraryId, command) => send('post', `${root(itineraryId)}/manual`, command),
  }
}

export const bookingReferenceHttp = createBookingReferenceHttp()
