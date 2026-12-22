const TOKEN = /^[A-Za-z0-9_-]{1,43}$/

// 邮件可能给出一次性码，也可能给出完整链接。链接只在本地取令牌，不会被访问。
export const readIdentityCode = (input, path) => {
  const value = input.trim()
  if (TOKEN.test(value)) return value
  try {
    const url = new URL(value)
    const token = url.searchParams.get('token') || ''
    return url.pathname.endsWith(path) && TOKEN.test(token) ? token : ''
  } catch { return '' }
}
