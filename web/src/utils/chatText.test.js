import { describe, expect, it } from 'vitest'
import { isErrorPayload, toChatSegments } from './chatText'

describe('chat text', () => {
  it('splits bold markers and headings into segments', () => {
    expect(toChatSegments('共 **1 篇**，完')).toEqual([
      { text: '共 ', bold: false }, { text: '1 篇', bold: true }, { text: '，完', bold: false },
    ])
    expect(toChatSegments('## 行程\n西湖')).toEqual([
      { text: '行程', bold: true }, { text: '\n西湖', bold: false },
    ])
  })

  it('keeps unfinished or unrelated asterisks as text', () => {
    expect(toChatSegments('正在 **加')).toEqual([{ text: '正在 **加', bold: false }])
    expect(toChatSegments('3 * 4')).toEqual([{ text: '3 * 4', bold: false }])
    expect(toChatSegments('')).toEqual([])
  })

  it('recognises only backend failure payloads', () => {
    expect(isErrorPayload('{"success":false,"message":"系统出现异常","content":null}')).toBe(true)
    expect(isErrorPayload('{"success":true}')).toBe(false)
    expect(isErrorPayload('你好')).toBe(false)
  })
})
