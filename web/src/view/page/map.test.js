import { flushPromises, mount } from '@vue/test-utils'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import axios from 'axios'
import store from '../../store/index.js'
import { loadAmap } from '../../modules/itinerary-map/amapLoader.js'
import MapPage from './map.vue'

vi.mock('axios', () => ({ default: { get: vi.fn() } }))
vi.mock('../../modules/itinerary-map/amapLoader.js', () => ({ loadAmap: vi.fn() }))
vi.mock('../../components/card/locationCard.vue', () => ({ default: { template: '<div />' } }))

const place = { id: '1', name: '测试地点', longitude: 120, latitude: 30 }
let amap
let map
let wrapper

const open = () => {
  wrapper = mount(MapPage, { global: { stubs: { 'a-input-search': true, 'a-empty': true, 'right-outlined': true } } })
}

beforeEach(() => {
  map = { destroy: vi.fn() }
  amap = {
    Map: vi.fn(function () { return map }),
    Marker: vi.fn(function () { return { on: vi.fn(), setMap: vi.fn() } }),
    Pixel: vi.fn(),
  }
  loadAmap.mockResolvedValue(amap)
})
afterEach(() => { wrapper?.unmount(); store.commit('clearMember'); vi.clearAllMocks() })

it('地点接口拒绝未登录访问时仍显示底图', async () => {
  axios.get.mockRejectedValue({ response: { status: 401 } })
  open()
  await flushPromises()
  expect(amap.Map).toHaveBeenCalledOnce()
  expect(amap.Marker).not.toHaveBeenCalled()
})

it.each(['地图先就绪', '地点先就绪'])('%s时都会标出地点', async (order) => {
  let finishMap
  let finishPlaces
  loadAmap.mockReturnValue(new Promise((resolve) => { finishMap = () => resolve(amap) }))
  axios.get.mockReturnValue(new Promise((resolve) => {
    finishPlaces = () => resolve({ data: { success: true, content: [place] } })
  }))
  open()
  const steps = order === '地图先就绪' ? [finishMap, finishPlaces] : [finishPlaces, finishMap]
  for (const step of steps) { step(); await flushPromises() }
  expect(amap.Marker).toHaveBeenCalledOnce()
  expect(wrapper.text()).toContain('测试地点')
})

it('离开页面后才加载完成的地图不再创建', async () => {
  let finishMap
  loadAmap.mockReturnValue(new Promise((resolve) => { finishMap = () => resolve(amap) }))
  axios.get.mockResolvedValue({ data: { success: true, content: [] } })
  open()
  wrapper.unmount()
  finishMap()
  await flushPromises()
  expect(amap.Map).not.toHaveBeenCalled()
})

it('在地图页登录后补取地点', async () => {
  axios.get.mockRejectedValueOnce({ response: { status: 401 } })
  axios.get.mockResolvedValueOnce({ data: { success: true, content: [place] } })
  open()
  await flushPromises()
  store.commit('setMember', { id: '7', name: '测试会员' })
  await flushPromises()
  expect(axios.get).toHaveBeenCalledTimes(2)
  expect(amap.Marker).toHaveBeenCalledOnce()
})
