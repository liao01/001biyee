const {visibility}=require('./lib/http')
App({
  onShow(){visibility(true)},
  onHide(){visibility(false)},
  onLaunch() {
    const win = wx.getWindowInfo ? wx.getWindowInfo() : wx.getSystemInfoSync()
    const capsule = wx.getMenuButtonBoundingClientRect()
    this.top = capsule && capsule.bottom ? capsule.bottom + 8 : win.statusBarHeight + 44
  }
})
