export const CHAT_UNAVAILABLE = '旅游助手暂时不可用，请稍后再试'

// 后端异常时仍返回 HTTP 200，正文是 CommonResp JSON 而不是对话文本
export const isErrorPayload = (text) => /^\s*\{\s*"success"\s*:\s*false\b/.test(text)

// 把模型回复拆成纯文本片段，由模板按文本渲染；回复可能引用会员帖子，不能当作 HTML 输出
export const toChatSegments = (text) => text
  .replace(/^#{1,6}[ \t]+(.+)$/gm, (_, title) => `**${title.replaceAll('**', '')}**`)
  .split(/(\*\*[^*\n]+\*\*)/)
  .filter(Boolean)
  .map((part) => (/^\*\*[^*\n]+\*\*$/.test(part)
    ? { text: part.slice(2, -2), bold: true }
    : { text: part, bold: false }))
