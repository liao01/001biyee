// 路由器在安装时立即执行首个导航和守卫；必须先恢复身份，
// 否则刷新或直接打开受保护页面时守卫会看到空会话并跳回发现页。
export const startApp = async ({ app, router, session, selector = '#app' }) => {
  try {
    await session.restore()
  } finally {
    app.use(router)
    app.mount(selector)
  }
}
