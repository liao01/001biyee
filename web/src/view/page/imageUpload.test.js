import { describe, expect, it } from 'vitest'
import { readImage } from './imageUpload.js'

describe('本地图片读取', () => {
  it('读取本地图片', async () => {
    const file = new File(['test'], 'test.png', { type: 'image/png' })
    await expect(readImage(file)).resolves.toBe('data:image/png;base64,dGVzdA==')
  })
  it.each([['image/svg+xml', 1], ['image/jpeg', 0], ['image/png', 2097153]])(
    '拒绝不支持的类型或大小 %s %i', async (type, size) => {
      await expect(readImage({ type, size })).rejects.toThrow('图片')
    })
})
