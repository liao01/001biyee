import request from '../../utils/request.js'
import { ItineraryHttpError } from '../itinerary/itineraryHttp.js'

export const createTravelogueHttp = (http = request) => {
  const root = id => `/lyw/web/itineraries/${encodeURIComponent(id)}/travelogues`
  const send = async (method, url, data) => {
    try {
      const result = await http.request({ method, url, ...(data === undefined ? {} : { data }) })
      if (!result.data?.success) throw new ItineraryHttpError(result.data?.message || '游记请求失败')
      return result.data.content
    } catch (error) {
      if (error instanceof ItineraryHttpError) throw error
      throw new ItineraryHttpError(error.response?.data?.message || '游记服务暂时不可用', { status: error.response?.status })
    }
  }
  return {
    list: id => send('get', root(id)),
    commandStatus: (id, commandId) => send('get', `${root(id)}/commands/${encodeURIComponent(commandId)}`),
    cancelCommand: (id, commandId) => send('post', `${root(id)}/commands/${encodeURIComponent(commandId)}/cancel`),
    generate: (id, data) => send('post', `${root(id)}/generate`, data),
    edit: (id, draft, data) => send('patch', `${root(id)}/${encodeURIComponent(draft)}`, data),
    publish: (id, draft, data) => send('post', `${root(id)}/${encodeURIComponent(draft)}/publish`, data),
    categories: () => send('get', '/lyw/web/post/categories'),
  }
}
export const travelogueHttp = createTravelogueHttp()
