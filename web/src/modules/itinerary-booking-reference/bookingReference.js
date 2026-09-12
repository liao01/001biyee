import { reactive } from 'vue'

const TYPES = new Set(['HOTEL', 'TRAIN', 'FLIGHT'])
const normalized = (value) => String(value || '').trim()
const optional = (value) => normalized(value) || null

const defaults = (itinerary) => ({
  type: 'HOTEL',
  dayId: String(itinerary.days?.[0]?.id || ''),
  origin: '',
  destination: itinerary.destinations?.[0]?.name || '',
  startDate: itinerary.startDate || '',
  endDate: itinerary.endDate || '',
  limit: 10,
})

const blankManual = (currency = '') => ({
  type: 'HOTEL', title: '', summary: '', placeName: '', startAt: '', endAt: '', referencePrice: '', currency,
})

const manualTimestamp = (value) => {
  if (!value) return null
  const timestamp = new Date(value)
  return Number.isNaN(timestamp.getTime()) ? null : timestamp.toISOString()
}

export function createBookingReference({ itinerary, api, uuid = () => crypto.randomUUID() }) {
  let currentItinerary = itinerary
  const state = reactive({
    query: defaults(itinerary),
    response: null,
    confirmed: [],
    loadingConfirmed: false,
    searching: false,
    confirming: false,
    searchError: '',
    confirmationError: '',
    listError: '',
    confirmation: null,
    manual: blankManual(),
  })

  const validateSearch = () => {
    const query = state.query
    if (!TYPES.has(query.type)) return '请选择预订类别。'
    if (!normalized(query.dayId)) return '请选择要加入的行程日期。'
    if (!normalized(query.destination)) return '请填写目的地。'
    if (!query.startDate) return '请选择出发或入住日期。'
    if ((query.type === 'TRAIN' || query.type === 'FLIGHT') && !normalized(query.origin)) return '请填写出发地。'
    if (query.endDate && query.endDate < query.startDate) return '结束日期不能早于开始日期。'
    return ''
  }

  const searchParams = () => ({
    type: state.query.type,
    dayId: String(state.query.dayId),
    ...(state.query.type === 'HOTEL' ? {} : { origin: normalized(state.query.origin) }),
    destination: normalized(state.query.destination),
    startDate: state.query.startDate,
    ...(state.query.endDate ? { endDate: state.query.endDate } : {}),
    limit: Number(state.query.limit) || 10,
  })

  const loadConfirmed = async () => {
    if (state.loadingConfirmed || !api.list) return state.confirmed
    state.loadingConfirmed = true
    state.listError = ''
    try {
      state.confirmed = await api.list(String(currentItinerary.id))
      return state.confirmed
    } catch (error) {
      state.listError = error.message || '暂时无法读取已确认参考。'
      throw error
    } finally {
      state.loadingConfirmed = false
    }
  }

  const search = async () => {
    const validation = validateSearch()
    state.searchError = validation
    if (validation || state.searching) return null
    state.searching = true
    state.confirmationError = ''
    try {
      state.response = await api.search(String(currentItinerary.id), searchParams())
      return state.response
    } catch (error) {
      state.searchError = error.message || '暂时无法检索预订参考。'
      throw error
    } finally {
      state.searching = false
    }
  }

  const reuseOrCreateCommand = (kind, key, payload) => {
    if (state.confirmation?.kind === kind && state.confirmation.key === key) return state.confirmation.command
    const command = { commandId: uuid(), expectedVersion: Number(currentItinerary.version), dayId: String(state.query.dayId), ...payload }
    state.confirmation = { kind, key, command }
    return command
  }

  const confirmExternal = async (candidate) => {
    if (!candidate?.candidateToken) throw new Error('请选择有效的预订候选。')
    const command = reuseOrCreateCommand('external', candidate.candidateToken, { candidateToken: candidate.candidateToken })
    state.confirming = true
    state.confirmationError = ''
    try {
      const result = await api.confirm(String(currentItinerary.id), command)
      state.confirmation = null
      return result
    } catch (error) {
      state.confirmationError = error.message || '确认预订参考失败。'
      throw error
    } finally {
      state.confirming = false
    }
  }

  const normalizedManual = () => {
    const manual = state.manual
    const title = normalized(manual.title)
    if (!TYPES.has(manual.type) || !title) throw new Error('请填写类别和参考标题。')
    const priceText = normalized(manual.referencePrice)
    const price = priceText === '' ? null : Number(priceText)
    const currency = optional(manual.currency)?.toUpperCase() || null
    if ((price != null && (!Number.isFinite(price) || price < 0 || !currency)) || (price == null && currency)) {
      throw new Error('参考价需要是非负数，并与三位币种代码同时填写。')
    }
    if (currency && !/^[A-Z]{3}$/.test(currency)) throw new Error('币种必须是三位大写代码。')
    const startAt = manualTimestamp(manual.startAt)
    const endAt = manualTimestamp(manual.endAt)
    if ((manual.startAt && !startAt) || (manual.endAt && !endAt) || (startAt && endAt && endAt < startAt)) {
      throw new Error('请填写有效且顺序正确的参考时间。')
    }
    return {
      type: manual.type, title, summary: optional(manual.summary), placeName: optional(manual.placeName),
      startAt, endAt, referencePrice: price, currency,
    }
  }

  const confirmManual = async () => {
    if (state.response?.status !== 'MANUAL_REQUIRED') throw new Error('请先检索可用的预订参考。')
    const reference = normalizedManual()
    const key = JSON.stringify(reference)
    const command = reuseOrCreateCommand('manual', key, { reference })
    state.confirming = true
    state.confirmationError = ''
    try {
      const result = await api.confirmManual(String(currentItinerary.id), command)
      state.confirmation = null
      return result
    } catch (error) {
      state.confirmationError = error.message || '手工确认失败。'
      throw error
    } finally {
      state.confirming = false
    }
  }

  const updateItinerary = (next) => {
    if (!next || String(next.id) !== String(currentItinerary.id)) return
    currentItinerary = next
    const dayExists = next.days?.some((day) => String(day.id) === String(state.query.dayId))
    if (!dayExists) state.query.dayId = String(next.days?.[0]?.id || '')
    if (!state.query.destination) state.query.destination = next.destinations?.[0]?.name || ''
  }

  return {
    state, validateSearch, searchParams, search, loadConfirmed, confirmExternal, confirmManual, updateItinerary,
  }
}
