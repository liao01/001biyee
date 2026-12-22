const forms = require('../data/forms')
const tripPages = ['规划记录','行程编辑','每日地图','公开行程','选择地点','旅行费用','成员协作','协作通知','预订参考','行程执行','规划对比','生成游记','分享行程','费用分摊']
const tabs = [
  ['发现','compass','home'], ['地图','map','map'], ['发布','plus','publish'],
  ['行程','calendar-days','trips'], ['我的','user','me']
]
function go(name, params = {}, replace = false) {
  if (name === '返回') {
    if (getCurrentPages().length > 1) wx.navigateBack()
    else go('home')
    return
  }
  if (name === '作者主页') {
    name = 'me'
    if (!params.author) return toast('未获取到作者信息')
  }
  const tab = tabs.find(t => t[2] === name)
  const route = tab || name === 'post' ? name : forms[name] ? 'form' : tripPages.includes(name) ? 'itinerary' : 'more'
  if (!tab && name !== 'post') params = {...params,name}
  const query = Object.keys(params).map(k => k + '=' + encodeURIComponent(params[k])).join('&')
  const url = '/pages/' + route + '/index' + (query ? '?' + query : '')
  if (tab && !params.author) wx.reLaunch({ url })
  else if (replace || getCurrentPages().length >= 9) wx.redirectTo({ url })
  else wx.navigateTo({ url })
}
function toast(title) { wx.showToast({title, icon:'none'}) }

function page(active, options) {
  const config = Object.assign({
    open(e) {
      const {to,id,author,trip} = e.currentTarget.dataset
      if (to===active && !this.author) return
      if (to==='作者主页') return go(to,{author})
      go(to, trip ? {tripId:trip} : id ? {postId:id} : {})
    },
    retry() { return this.onShow() },
    async onShow() {
      if (!this.load) return
      const version = this.version = (this.version || 0)+1
      this.setData({loading:true,error:'',needLogin:false})
      try {
        const patch = await this.load()
        if (version===this.version) this.setData(patch || {})
      } catch (err) {
        if (version===this.version) this.setData({error:err.message || '加载失败',needLogin:err.status===401})
      } finally {
        if (version===this.version) this.setData({loading:false})
      }
    },
    onHide() { this.version = (this.version || 0)+1 },
    async run(work) {
      if (this.busy) return
      this.busy=true
      try { return await work() }
      catch (err) {
        if (err.status===401 && this.data.name!=='登录') go('登录')
        else toast(err.message || '操作失败，请重试')
      } finally { this.busy=false }
    }
  },options)
  config.data = Object.assign({active,tabs},options.data)
  config.onLoad = function(params) {
    this.setData({top:getApp().top})
    this.params = params
    if (params.name) {
      this.setData({name:decodeURIComponent(params.name)})
      wx.setNavigationBarTitle({title:this.data.name})
    }
    if (options.onLoad) options.onLoad.call(this,params)
  }
  Page(config)
}
module.exports = { page, go, toast }
