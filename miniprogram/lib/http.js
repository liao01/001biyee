const { baseUrl, secureBaseUrl = baseUrl } = require('../config')
const secure = secureBaseUrl.startsWith('https://')
let access = ''
let refreshCookie = ''
let member = null
let generation = 0
let refreshing
let pulseTimer
let foreground=true
function visibility(visible){
  foreground=visible
  clearInterval(pulseTimer)
  if(!visible||!member)return
  const beat=()=>get('member/heart').catch(()=>{})
  beat()
  pulseTimer=setInterval(beat,60000)
  pulseTimer?.unref?.()
}

function failure(message, status) {
  return Object.assign(new Error(message), { status })
}
function clear() {
  clearInterval(pulseTimer)
  generation++
  access = refreshCookie = ''
  member = null
  refreshing = null
}
function send(method, path, data, header = {}, text = false) {
  // HTTP 只允许匿名读取公开内容，公开行程链接必须精确匹配 UUID 路由。
  const publicTrip = /^public-itineraries\/[\da-f]{8}-(?:[\da-f]{4}-){3}[\da-f]{12}$/i.test(path)
  const anonymous = method === 'GET' && !Object.keys(header).length &&
    (publicTrip || ['post/categories','post/post-findAll','post/detail','comment/findall-comment','discovery/types'].includes(path))
  if (!secure && !anonymous) {
    throw failure('此操作需要服务器的 HTTPS 接口地址')
  }
  return new Promise((resolve, reject) => {
    wx.request({
      url: (anonymous ? baseUrl : secureBaseUrl) + '/web/' + path, method, data, header,
      timeout: text || /\/(planning|travelogues)\/generate$/.test(path) ? 120000 : 30000, dataType:'text',
      fail: () => reject(failure('无法连接服务，请检查网络和接口地址')),
      success(res) {
        const status = res.statusCode
        if (status===204) return resolve({value:null})
        let body = res.data
        if (typeof body === 'string' && (!text || status >= 400 || body.trim().startsWith('{"success":'))) {
          try {
            // 将未加引号的长整型标识符在 JSON 解析前转成字符串。
            body = JSON.parse(body.replace(/("(?:id|[a-zA-Z]+Id|userid)"\s*:\s*)(\d{16,})(?=\s*[,}])/g,'$1"$2"'))
          } catch (_) {
            if (!text && status>=200 && status<300) return reject(failure('服务响应格式异常',status))
          }
        }
        if (status < 200 || status >= 300 || (!text && !body?.success) || body?.success === false) {
          const error = failure(body?.message || (status===401?'请先登录':'请求失败（'+status+'）'),status)
          error.code = body?.content?.errorCode
          return reject(error)
        }
        const cookie = res.cookies?.join('; ') || res.header?.['Set-Cookie'] || res.header?.['set-cookie'] || ''
        const match = String(cookie).match(/(?:^|[,;]\s*)(refresh_token=[^;,\s]+)/)
        resolve({value:text && typeof body==='string'?body:body.content, cookie:match?.[1]})
      }
    })
  })
}
async function issue(action, data, epoch) {
  const result = await send('POST','identity/'+action,data,refreshCookie?{Cookie:refreshCookie}:{})
  if (epoch !== generation || !result.value?.accessToken) throw failure('会话已变更',401)
  access = result.value.accessToken
  refreshCookie = result.cookie || ''
}
async function login(email,password) {
  clear()
  const epoch = generation
  try {
    await issue('login',{email,password},epoch)
    const user = await get('identity/me')
    if (epoch===generation){member=user; visibility(foreground)}
    return user
  } catch (err) {
    if (epoch===generation) clear()
    throw err
  }
}
async function logout() {
  const cookie = refreshCookie
  clear()
  if (cookie) await send('POST','identity/logout',{}, {Cookie:cookie})
}
async function request(method,path,data,text=false) {
  const token = access
  const epoch = generation
  const run = () => send(method,path,data,access?{Authorization:'Bearer '+access}:{},text)
  try {
    const result = await run()
    if (epoch!==generation) throw failure('会话已变更')
    return result.value
  } catch (err) {
    if (err.status!==401 || !token || epoch!==generation) throw err
    if (!refreshCookie) { clear(); throw err }
    if (token===access) {
      if (!refreshing) refreshing = issue('refresh',{},epoch).catch(error=>{
        if (epoch===generation) clear()
        throw error
      }).finally(()=>{if(epoch===generation) refreshing=null})
      await refreshing
    }
    if (epoch!==generation) throw err
    let result
    try { result = await run() }
    catch (retryError) {
      if (retryError.status===401 && epoch===generation) clear()
      throw retryError
    }
    if (epoch!==generation) throw err
    return result.value
  }
}
const get = (path,data) => request('GET',path,data)
const post = (path,data) => request('POST',path,data)
const put = (path,data) => request('PUT',path,data)
function current() {
  if (!member) throw failure('请先登录',401)
  return member
}
function media(src) {
  if (!src) return ''
  if (/^https?:\/\//i.test(src)) return src
  return baseUrl + '/' + src.replace(/^\/?(?:business\/)?(?:lyw\/)?/,'')
}
function commandId() {
  // 业务请求去重标识，不用于身份认证。
  return 'xxxxxxxx-xxxx-4xxx-yxxx-xxxxxxxxxxxx'.replace(/[xy]/g,k=>{
    const n = Math.floor(Math.random()*16)
    return (k==='x'?n:(n&3)|8).toString(16)
  })
}
function readImage(file) {
  return new Promise((resolve,reject)=>wx.getFileSystemManager().readFile({
    filePath:file,encoding:'base64',
    success:({data})=>resolve('data:image/'+(data.startsWith('iVBOR')?'png':data.startsWith('UklG')?'webp':'jpeg')+';base64,'+data),
    fail:()=>reject(new Error('无法读取所选图片，请重新选择'))
  }))
}
module.exports = {secure,visibility,get,post,put,request,media,commandId,readImage,current,login,logout,signedIn:()=>!!member}
