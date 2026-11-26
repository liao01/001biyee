import request from '../../utils/request.js'
import { ItineraryHttpError } from '../itinerary/itineraryHttp.js'

export const itineraryExpenseHttpKey = Symbol('itineraryExpenseHttp')

export const createItineraryExpenseHttp = (http = request) => {
  const root = (itineraryId) => `/lyw/web/itineraries/${encodeURIComponent(itineraryId)}/expenses`
  const entry = (itineraryId, expenseId) => `${root(itineraryId)}/${encodeURIComponent(expenseId)}`
  const send = async (method, url, data) => {
    try {
      const result = await http.request({ method, url, ...(data === undefined ? {} : { data }) })
      if (!result.data?.success) {
        throw new ItineraryHttpError(result.data?.message || '费用请求未成功', {
          errorCode: result.data?.content?.errorCode,
        })
      }
      return result.data.content
    } catch (error) {
      if (error instanceof ItineraryHttpError) throw error
      const response = error.response
      throw new ItineraryHttpError(response?.data?.message || '费用请求暂时无法完成', {
        status: response?.status,
        errorCode: response?.data?.content?.errorCode,
      })
    }
  }
  return {
    overview: (itineraryId) => send('get', root(itineraryId)),
    create: (itineraryId, command) => send('post', root(itineraryId), command),
    correct: (itineraryId, expenseId, command) => send('post', `${entry(itineraryId, expenseId)}/corrections`, command),
    history: (itineraryId, expenseId) => send('get', `${entry(itineraryId, expenseId)}/history`),
  }
}

export const itineraryExpenseHttp = createItineraryExpenseHttp()
