import request from '../../utils/request.js'
import { ItineraryHttpError } from '../itinerary/itineraryHttp.js'

export const createItineraryExecutionHttp = (http = request) => {
  const root = (id) => `/lyw/web/itineraries/${encodeURIComponent(id)}`
  const send = async (method, url, data) => {
    try {
      const result = await http.request({ method, url, ...(data === undefined ? {} : { data }) })
      if (!result.data?.success) throw new ItineraryHttpError(result.data?.message || '执行记录请求未成功')
      return result.data.content
    } catch (error) {
      if (error instanceof ItineraryHttpError) throw error
      throw new ItineraryHttpError(error.response?.data?.message || '执行记录暂时不可用', {
        status: error.response?.status,
      })
    }
  }
  return {
    overview: (id) => send('get', `${root(id)}/execution-overview`),
    comparison: (id) => send('get', `${root(id)}/execution-comparison`),
    create: (id, command) => send('post', `${root(id)}/execution-records`, command),
  }
}

export const itineraryExecutionHttp = createItineraryExecutionHttp()
