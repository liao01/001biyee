// 管理端页面地址需要带上 Vite 的部署前缀（生产为 /travel-admin/），
// 不能直接写成以 / 开头的绝对路径，否则会跳出管理端。
export const appPath = (path, base = import.meta.env.BASE_URL) => {
  const prefix = (base || '/').replace(/\/+$/, '')
  const normalizedPath = path.startsWith('/') ? path : `/${path}`
  return `${prefix}${normalizedPath}`
}
