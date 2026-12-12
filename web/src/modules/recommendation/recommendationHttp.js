import axios from 'axios'
import { BASE_URL } from '../../utils/baseUrl'

const base = `${BASE_URL}/lyw/web/recommendations`
const content = ({ data }) => {
  if (!data?.success) throw new Error(data?.message || '推荐服务暂时不可用')
  return data.content
}

export const recommendationHttp = {
  getPreferences: () => axios.get(`${base}/preferences`).then(content),
  choices: () => axios.get(`${base}/preferences/choices`).then(content),
  save: (preferences) => axios.put(`${base}/preferences`, preferences).then(content),
  recommend: () => axios.get(base).then(content),
}
