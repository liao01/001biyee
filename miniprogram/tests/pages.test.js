const test = require('node:test')
const assert = require('node:assert/strict')
const fs = require('node:fs')
const path = require('node:path')
const vm = require('node:vm')
const {execFileSync} = require('node:child_process')
// 只对测试进程使用隔离的接口域名，所有通信由下方 wx.request 替身接收。
const config = require('../config')
config.baseUrl = 'https://example.invalid/business/lyw'
const {baseUrl} = config
const {pages} = require('../app.json')
const api = require('../lib/http')
const {go} = require('../lib/page')
const root=path.resolve(__dirname,'..')
const registry={}
let url, requests, routes, notices
const id='9200000000000000011'
const routeTo = args=>{url=args.url}
global.getApp = ()=>({top:88})
global.getCurrentPages = ()=>[{},{}]
global.wx = {
  reLaunch:routeTo,redirectTo:routeTo,navigateTo:routeTo,navigateBack(){url='back'},
  setNavigationBarTitle(){},showToast({title}){notices.push(title)},
  getFileSystemManager(){return {readFile(opts){opts.success({data:'iVBORw=='})}}},
  request(opts){
    assert.ok(opts.url.startsWith(baseUrl+'/web/'))
    const key=opts.method+' '+opts.url.slice((baseUrl+'/web/').length)
    requests.push({key,...opts})
    if(!(key in routes))throw Error('Unexpected request: '+key)
    const response=routes[key]
    if(typeof response==='function')return response(opts)
    ok(opts,response)
  }
}
function ok(opts,content,extra={}){
  opts.success({statusCode:200,data:JSON.stringify({success:true,content}),...extra})
}
function fail(opts,statusCode,message){
  opts.success({statusCode,data:JSON.stringify({success:false,message})})
}
for(const route of pages){
  global.Page=opts=>{registry[route]=opts}
  require('../'+route)
}
async function load(name,params={}){
  go(name,params)
  const [route,query]=url.slice(1).split('?')
  const opts=registry[route]
  const page={...opts,route,data:structuredClone(opts.data),setData(patch){Object.assign(this.data,patch)}}
  page.onLoad(Object.fromEntries(new URLSearchParams(query)))
  await page.onShow()
  return page
}
const event=dataset=>({currentTarget:{dataset}})
const login=()=>api.login('test@example.invalid','example')
test.beforeEach(async()=>{
  routes={
    'POST identity/logout':null,
    'POST identity/login':o=>ok(o,{accessToken:'example'},{cookies:['refresh_token=first; HttpOnly; Path=/']}),
    'GET member/heart':null,
    'GET UserProFile/findAvatarUser':'',
    'GET identity/me':{id:'33',name:'测试数据'},
    'GET discovery/types':[],
    'GET post/categories':[{code:'city',name:'城市'}],
    'GET post/post-findAll':[{postId:id,postTitle:'示例标题',imageUrls:'/uploads/a.jpg,/uploads/b.jpg',userId:'11'}],
    'GET post/detail':{post:{title:'示例标题',description:'内容'},author:{name:'作者',id:'11'},images:['/lyw/uploads/a.jpg'],comments:[],interactionCounts:{like:2,favorite:6}},
    'GET post/detail/viewer-state':{liked:false,favorited:false},
    'POST postview/save':null
  }
  requests=[]
  await api.logout()
  requests=[]
  notices=[]
})

test('首页匿名查询、分类筛选、媒体地址和大整数编号',async()=>{
  const home=await load('home')
  assert.equal(home.data.columns[0][0].cover,baseUrl+'/uploads/a.jpg')
  await home.select(event({name:'城市'}))
  assert.deepEqual(requests.at(-1).data,{categoryCode:'city'})
  const post=await load('post',{postId:id})
  assert.equal(post.data.post.id,id)
  assert.equal(post.data.post.cover,baseUrl+'/uploads/a.jpg')
  assert.ok(requests.every(r=>!r.header.Authorization))
  routes['GET post/detail']=o=>o.success({statusCode:200,data:'{"success":true,"content":{"id":'+id+'}}'})
  assert.equal((await api.get('post/detail')).id,id)
})
test('没有登录时不写入，服务不可用时不回退到本地样例',async()=>{
  const post=await load('post',{postId:id})
  await post.like()
  assert.ok(url.includes(encodeURIComponent('登录')))
  assert.ok(requests.every(r=>r.method==='GET'))
  routes['GET post/categories']=o=>o.fail({})
  const home=await load('home')
  assert.match(home.data.error,/连接/)
  assert.deepEqual(home.data.columns,[[],[]])
})
test('并发 401 共用一次刷新，业务请求不携带刷新 Cookie',async()=>{
  await login()
  routes['POST identity/refresh']=o=>ok(o,{accessToken:'updated'},{header:{'Set-Cookie':'refresh_token=second; HttpOnly'}})
  routes['GET postview/find']=o=>o.header.Authorization==='Bearer updated'?ok(o,[]):fail(o,401,'expired')
  await Promise.all([api.get('postview/find'),api.get('postview/find')])
  const refresh=requests.filter(r=>r.key==='POST identity/refresh')
  assert.equal(refresh.length,1)
  assert.equal(refresh[0].header.Cookie,'refresh_token=first')
  assert.ok(requests.filter(r=>r.key==='GET postview/find').every(r=>!r.header.Cookie))
  await api.logout()
  assert.equal(requests.at(-1).header.Cookie,'refresh_token=second')
  assert.equal(api.signedIn(),false)
})
test('互动以服务端确认结果为准，失败不改状态',async()=>{
  await login()
  const post=await load('post',{postId:id})
  routes['POST post/detail/like']={active:true,count:12}
  await post.like()
  assert.equal(post.data.post.likes,12)
  assert.deepEqual(requests.at(-1).data,{postId:id,active:true})
  routes['POST post/detail/favorite']=o=>fail(o,200,'操作失败')
  await post.save()
  assert.equal(post.data.post.saved,false)
  assert.equal(notices.at(-1),'操作失败')
})
test('图片提交使用数据 URL，超时重试复用命令编号',async()=>{
  await login()
  const publish=await load('publish')
  publish.setData({title:'测试',body:'测试数据',code:'city',images:['test.png']})
  routes['POST post/post-save']=o=>o.fail({})
  await publish.submit()
  const first=requests.at(-1).data
  assert.equal(first.images[0].imageUrl,'data:image/png;base64,iVBORw==')
  assert.equal(publish.data.title,'测试')
  routes['POST post/post-save']=o=>ok(o,{pendingReview:true},{statusCode:202})
  await publish.submit()
  assert.equal(requests.at(-1).data.commandId,first.commandId)
  assert.ok(first.commandId)
  assert.equal(notices.at(-1),'已提交审核')
})
test('行程写入携带当前版本，冲突时不继续绑定地点',async()=>{
  await login()
  routes['GET itineraries/11']={id:'11',version:8,days:[{id:'22',items:[]}]}
  routes['POST itineraries/11/items']=o=>fail(o,409,'行程版本冲突')
  const page=await load('选择地点',{tripId:'11'})
  page.setData({options:[{name:'地点'}]})
  await page.add(event({i:0}))
  assert.equal(requests.at(-1).data.expectedVersion,8)
  assert.equal(requests.at(-1).data.payload.dayId,'22')
  assert.equal(notices.at(-1),'行程版本冲突')
})
test('对话接口接受纯文本响应，搜索仅用后端结果',async()=>{
  await login()
  routes['POST xiaozhi/chat']=o=>o.success({statusCode:200,data:'回复'})
  const ai=await load('旅行助手')
  ai.setData({draft:'测试'})
  await ai.send()
  assert.equal(ai.data.messages[0].answer,'回复')
  routes['GET post/post-search']=[]
  const search=await load('搜索',{keyword:'大理'})
  assert.deepEqual(requests.at(-1).data,{keyword:'大理'})
  assert.deepEqual(search.data.items,[])
})
test('微信编译产物渲染九个入口及错误状态', {skip:!process.env.WCC_PATH},async()=>{
  const code=execFileSync(process.env.WCC_PATH,['./templates.wxml',...pages.map(p=>'./'+p+'.wxml')],{cwd:root,encoding:'utf8',maxBuffer:4*1024*1024})
  const context={window:{},console:{log:e=>{throw e},warn:e=>{throw Error(e)}}}
  vm.runInNewContext(code,context)
  await login()
  routes['GET location/findLocationAll']=[]
  routes['GET itineraries']={items:[]}
  routes['GET itineraries/shared']={items:[]}
  routes['GET itineraries/11']={id:'11',days:[{date:'2026-01-01',items:[]}],title:'测试'}
  routes['GET UserProFile/findAllUser']=[]
  routes['GET userfollow/byUserIds']=0
  routes['GET userAction/User-Like-Count']=0
  routes['GET comment/findall-comment']=[]
  const visited=new Set()
  for(const name of ['home','map','trips','publish','me','post','评论','行程编辑','登录','创建行程']){
    const page=await load(name,name==='post'||name==='评论'?{postId:id}:name==='行程编辑'?{tripId:'11'}:{})
    assert.equal(page.data.error,'',name+' '+page.data.error)
    visited.add(page.route)
    const render=context.$gwx('./'+page.route+'.wxml')
    const output=JSON.stringify(render(page.data))
    assert.match(output,/[一-龥]/)
    if(name==='home')assert.match(output,/示例标题/)
    assert.match(JSON.stringify(render({...page.data,error:'加载失败'})),/重新加载/)
  }
  assert.equal(visited.size,pages.length)
})
test('举报成功允许无正文，空错误响应不能视为成功',async()=>{
  await login()
  const form=await load('举报内容',{postId:id})
  form.data.fields[0].value='测试数据'
  routes['POST governance/reports']=o=>o.success({statusCode:204,data:''})
  await form.submit()
  assert.equal(url,'back')
  assert.equal(requests.at(-1).data.postId,id)
  routes['POST governance/reports']=o=>o.success({statusCode:400,data:''})
  await assert.rejects(api.post('governance/reports',{}),err=>err.status===400)
})
test('公开描述为空时不会触发游记生成，提交时仅包含所选记录',async()=>{
  await login()
  routes['GET itineraries/11']={id:'11',status:'COMPLETED',days:[{id:'22',items:[]}]}
  routes['GET itineraries/11/execution-comparison']={actual:[{id:'7'},{id:'9'}]}
  routes['GET itineraries/11/travelogues']=[]
  routes['POST itineraries/11/travelogues/generate']={}
  const page=await load('生成游记',{tripId:'11'})
  page.selected({detail:{value:['7']}})
  await page.generate()
  assert.equal(requests.filter(r=>r.key.endsWith('/generate')).length,0)
  page.describe({...event({id:'7'}),detail:{value:'测试数据'}})
  await page.generate()
  const generated=requests.find(r=>r.key.endsWith('/generate'))
  assert.equal(generated.timeout,120000)
  assert.deepEqual(generated.data.selected,[{visitId:'7',publicDescription:'测试数据'}])
})
test('退出后正在刷新的请求不能重建会话或重放操作',async()=>{
  await login()
  let pending
  routes['POST identity/refresh']=o=>{pending=o}
  routes['GET postview/find']=o=>fail(o,401,'过期')
  const task=api.get('postview/find')
  await new Promise(resolve=>setImmediate(resolve))
  await api.logout()
  ok(pending,{accessToken:'replacement'})
  await assert.rejects(task)
  assert.equal(api.signedIn(),false)
  assert.equal(requests.filter(r=>r.key==='GET postview/find').length,1)
})
test('HTTP 只允许匿名公开读取，登录、私有查询及写入不会发出',async()=>{
  const exports={}
  const calls=[]
  vm.runInNewContext(fs.readFileSync(path.join(root,'lib/http.js'),'utf8'),{
    clearInterval,setInterval,require:()=>({baseUrl:'http://example.invalid/business/lyw'}),module:exports,
    wx:{request:o=>{calls.push(o);ok(o,[])}}
  })
  const client=exports.exports
  await client.get('post/categories')
  const published='public-itineraries/ba5bd45f-0446-4267-b43c-e394a2627727'
  await client.get(published)
  await assert.rejects(client.get(published+'/copies'),/HTTPS/)
  await assert.rejects(client.get(published+'/../../identity/me'),/HTTPS/)
  await assert.rejects(client.post(published+'/copies',{}),/HTTPS/)
  await assert.rejects(client.login('test@example.invalid','example'),/HTTPS/)
  await assert.rejects(client.get('identity/me'),/HTTPS/)
  await assert.rejects(client.post('comment/save-comment',{}),/HTTPS/)
  assert.equal(calls.length,2)
  for(const call of calls)assert.equal(Object.keys(call.header).length,0)
})
test('验证邮箱只提交匹配用途的令牌，拒绝歧义链接，不访问粘贴的地址',async()=>{
  routes['POST identity/verify-email']={}
  const page=await load('验证邮箱')
  const token=require('node:crypto').randomBytes(32).toString('base64url')
  const mail='http://mail.example.invalid/travel/verify-email?token='+token
  const enter=value=>page.change({currentTarget:{dataset:{i:0}},detail:{value}})
  const before=requests.length
  for(const value of [mail.replace('verify-email','reset-password'),mail+'&token='+token,mail+'#extra']){
    enter(value)
    await page.submit()
    assert.equal(requests.length,before)
  }
  for(const value of [mail,token]){
    enter(' '+value+' ')
    await page.submit()
    assert.equal(requests.at(-1).key,'POST identity/verify-email')
    assert.equal(requests.at(-1).data.token,token)
    assert.ok(!JSON.stringify(page.data).includes(token))
  }
  assert.equal(requests.length,before+2)
})
test('设置新密码可直接粘贴邮件重置码，提交时排除确认字段',async()=>{
  routes['POST identity/reset-password']={}
  const page=await load('设置新密码')
  const token=require('node:crypto').randomBytes(32).toString('base64url')
  const newPassword='ExampleOnly_2026'
  ;[' '+token+' ',newPassword,newPassword].forEach((value,i)=>{
    page.change({currentTarget:{dataset:{i}},detail:{value}})
  })
  await page.submit()
  assert.equal(requests.at(-1).key,'POST identity/reset-password')
  assert.deepEqual(requests.at(-1).data,{token,newPassword})
  assert.ok(!JSON.stringify(page.data).includes(token))
})
test('安卓匿名浏览走 HTTP，登录连接失败不降级重发',async()=>{
  const client={},urls=[]
  const endpoints={baseUrl:'http://mobile.invalid',secureBaseUrl:'https://mobile.invalid'}
  vm.runInNewContext(fs.readFileSync(path.join(root,'lib/http.js'),'utf8'),{
    clearInterval,setInterval,require:()=>endpoints,module:client,
    wx:{request:o=>{urls.push(o.url);if(o.method==='GET')ok(o,[]);else o.fail()}}
  })
  await client.exports.get('post/categories')
  await assert.rejects(client.exports.login('user@example.invalid','example'),/无法连接/)
  assert.deepEqual(urls,['http://mobile.invalid/web/post/categories','https://mobile.invalid/web/identity/login'])
  assert.equal(client.exports.signedIn(),false)
})
test('分类检索不可用时保留关键词，可切换帖子并在服务恢复后重新搜索',async()=>{
  routes['GET discovery/types']=[{code:'travel',label:'游记',opensPost:true}]
  const page=await load('搜索',{keyword:'示例'})
  routes['GET discovery']=o=>o.success({statusCode:503,data:''})
  await page.chooseKind(event({code:'travel'}))
  assert.equal(page.data.searchUnavailable,true)
  assert.equal(page.data.error,'')
  await page.chooseKind(event({code:''}))
  assert.equal(page.data.term,'示例')
  assert.equal(page.data.items.length,1)
  routes['GET discovery']={items:[{id:'1'}]}
  await page.chooseKind(event({code:'travel'}))
  assert.equal(page.data.searchUnavailable,false)
  assert.equal(page.data.results.length,1)
})
test('访客筛选公开帖子，发现页按类型翻页并释放游标',async()=>{
  routes['GET discovery/types']=[{code:'travel',label:'游记',opensPost:true}]
  const search=await load('搜索',{keyword:'示例'})
  assert.equal(search.data.items.length,1)
  routes['GET discovery']=o=>ok(o,{items:[{id:o.data.cursor?'2':'1'}],nextCursor:o.data.cursor?'second':'first'})
  await search.chooseKind(event({code:'travel'}))
  assert.equal(search.data.results.length,1)
  await search.next()
  assert.equal(search.data.results.length,2)
  routes['DELETE discovery/cursor']=null
  search.onHide()
  assert.deepEqual(requests.at(-1).data,{cursor:'second'})
})
test('仅自己的评论提供编辑入口，更新请求携带评论编号',async()=>{
  await login()
  routes['GET comment/findall-comment']=[{userId:'33',id:'18',commentContent:'测试数据'},{userId:'44',id:'19'}]
  routes['POST comment/update-comment']={}
  const page=await load('评论',{postId:id})
  assert.deepEqual(page.data.people.map(p=>p.mine),[true,false])
  page.editComment(event({i:0}))
  page.draft({detail:{value:'测试数据更新'}})
  await page.send()
  assert.equal(requests.at(-2).key,'POST comment/update-comment')
  assert.equal(requests.at(-2).data.id,'18')
  assert.equal(page.data.editing,'')
})
test('推荐偏好从服务获取节奏选项并规范化预算和兴趣',async()=>{
  await login()
  routes['GET recommendations/preferences']={destinationTypes:[],interests:[],budgetAmount:50,budgetCurrency:'cny'}
  routes['GET recommendations/preferences/choices']=[{value:'slow',label:'慢游'}]
  routes['PUT recommendations/preferences']={}
  routes['GET recommendations']={items:[]}
  const form=await load('旅行偏好')
  assert.equal(form.data.fields[2].labels[1],'慢游')
  form.data.fields[1].value='旅行,旅行，摄影'
  await form.submit()
  assert.equal(requests.at(-1).data.budgetCurrency,'CNY')
  assert.deepEqual(requests.at(-1).data.interests,['旅行','摄影'])
  const page=await load('旅行灵感')
  assert.deepEqual(page.data.results,[])
})

function setupTrip(){
  const trip={id:'11',version:7,title:'测试数据',startDate:'2026-11-01',endDate:'2026-11-01',
    baseCurrency:'CNY',timeZone:'Asia/Shanghai',allowedTransitions:['PLANNED'],
    destinations:[{id:'20',name:'杭州',countryCode:'CN',timeZone:'Asia/Shanghai'}],
    days:[{id:'22',date:'2026-11-01',items:[{id:'23',title:'测试安排一',dayId:'22'},{id:'24',title:'测试安排二',dayId:'22'}]}]}
  routes['GET itineraries/11']=trip
  return trip
}
async function tripPage(name,params={}){
  const page=await load(name,{tripId:'11',...params})
  assert.equal(page.data.error,'',name+' '+page.data.error)
  return page
}
test('预订检索不可用时保留行程和所选日，恢复后区分空结果',async()=>{
  await login()
  const trip=setupTrip()
  trip.days.push({id:'25',date:'2026-11-02',items:[]})
  trip.endDate='2026-11-02'
  const page=await tripPage('检索预订参考',{day:'1'})
  const key='GET itineraries/11/booking-references/search'
  routes[key]={status:'MANUAL_REQUIRED',items:[],stale:false}
  await page.submit()
  assert.equal(page.data.manualRequired,true)
  assert.equal(requests.at(-1).data.dayId,'25')
  page.manualBooking()
  assert.equal(decodeURIComponent(url),'/pages/form/index?tripId=11&day=1&name=手动添加参考')
  routes[key]={status:'LIVE',items:[],stale:false}
  await page.submit()
  assert.equal(page.data.manualRequired,false)
  assert.deepEqual(page.data.results,[])
  routes[key]={status:'CACHED',items:[{title:'测试酒店',summary:'2 晚',referencePrice:360}],stale:true}
  await page.submit()
  assert.equal(page.data.stale,true)
  assert.equal(page.data.cached,true)
  assert.equal(page.data.results[0].referencePrice,360)
})
async function modalAction(work,confirm=true){
  let result
  wx.showModal=opts=>{result=opts.success({confirm})}
  try{work();await result}finally{delete wx.showModal}
}
test('概览、目的地和条目按最新版本提交，保留原目的地编号',async()=>{
  await login()
  setupTrip()
  for(const [name,key,params] of [
    ['行程概览','POST itineraries/11',{}],
    ['行程目的地','PUT itineraries/11/destinations',{}],
    ['日程安排','POST itineraries/11/items/23',{itemId:'23'}]
  ]){
    routes[key]={version:8}
    const page=await tripPage(name,params)
    await page.submit()
    const req=requests.at(-1)
    assert.equal(req.key,key)
    assert.equal(req.data.expectedVersion,7)
    assert.ok(req.data.commandId)
    if(name==='行程目的地')assert.equal(req.data.payload.destinations[0].id,'20')
    if(name==='日程安排')assert.equal(req.data.payload.dayId,'22')
    assert.equal(url,'back')
  }
})
test('日程排序重试复用命令，取消删除不发请求，状态切换后重新读行程',async()=>{
  await login()
  setupTrip()
  const page=await tripPage('行程编辑')
  const path='PUT itineraries/11/days/22/item-order'
  routes[path]=o=>o.fail()
  await page.up(event({i:1}))
  const first=requests.at(-1).data
  assert.deepEqual(first.payload.itemIds,['24','23'])
  routes[path]={version:8}
  await page.up(event({i:1}))
  assert.equal(requests.at(-2).data.commandId,first.commandId)
  const count=requests.length
  await modalAction(()=>page.remove(event({i:0})),false)
  assert.equal(requests.length,count)
  for(const place of [false,true]){
    const key='DELETE itineraries/11/items/23'+(place?'/place':'')
    routes[key]={}
    await modalAction(()=>page.remove(event({i:0,place})))
    assert.equal(requests.at(-2).key,key)
    assert.equal(requests.at(-2).data.expectedVersion,7)
  }
  routes['POST itineraries/11/status-transitions']={}
  await modalAction(()=>page.transition({detail:{value:0}}))
  assert.equal(requests.at(-2).data.payload.toStatus,'PLANNED')
  assert.equal(requests.at(-1).key,'GET itineraries/11')
})
test('负责人变更权限、移除、转让使用不同命令，通知支持已读',async()=>{
  await login()
  setupTrip()
  routes['GET itineraries/11/members']=[{owner:true,memberId:'33'},{memberId:'44',displayName:'同行人'}]
  const page=await tripPage('成员协作')
  for(const [action,key] of [['role','POST itineraries/11/members/44'],['transfer','POST itineraries/11/ownership-transfers'],['remove','DELETE itineraries/11/members/44']]){
    routes[key]={}
    await modalAction(()=>page.manage({...event({i:1,action}),detail:{value:0}}))
    assert.equal(requests.at(-3).key,key)
    if(action==='transfer')assert.equal(requests.at(-3).data.expectedVersion,7)
  }
  routes['GET itinerary-collaboration-notifications']={items:[{id:'9'}]}
  routes['POST itinerary-collaboration-notifications/9/read']=null
  const noticesPage=await load('通知')
  await noticesPage.read(event({i:0}))
  assert.equal(requests.at(-2).key,'POST itinerary-collaboration-notifications/9/read')
})
test('费用更正读取历史，原币种和参与人不丢失',async()=>{
  await login()
  setupTrip()
  const choice=value=>({value,label:value})
  routes['GET itineraries/11/expenses']={writableTypes:['ACTUAL'],types:[choice('ACTUAL')],categories:[choice('FOOD')],
    visibilities:[choice('SHARED')],participants:[{memberId:'33'}],entries:[{id:'8',type:'ACTUAL',category:'FOOD',amount:'13.25',
    currency:'USD',visibility:'SHARED',shares:[{memberId:'33'}]}]}
  routes['GET itineraries/11/expenses/8/history']=[{id:'7'}]
  routes['POST itineraries/11/expenses/8/corrections']={}
  const page=await tripPage('更正费用',{expenseId:'8'})
  assert.equal(page.data.history[0].id,'7')
  await page.submit()
  assert.equal(requests.at(-1).data.currency,'USD')
  assert.deepEqual(requests.at(-1).data.participantMemberIds,['33'])
})
test('公开行程复制、撤回以及游记草稿版本分别取自服务器',async()=>{
  await login()
  const trip=setupTrip()
  routes['GET public-itineraries/pub']={plan:trip}
  routes['POST public-itineraries/pub/copies']={itineraryId:'91'}
  const pub=await load('公开行程',{publicId:'pub'})
  await pub.copyPlan()
  assert.match(url,/tripId=91/)
  routes['GET itineraries/11/publication']={publicId:'pub'}
  routes['PUT itineraries/11/publication']={}
  const share=await tripPage('分享行程')
  await modalAction(()=>share.withdraw())
  assert.equal(requests.at(-3).data.payload.published,false)
  routes['GET itineraries/11/travelogues/12']={id:'12',title:'测试',content:'测试数据',version:3}
  routes['POST itineraries/11/travelogues/12']={}
  const draft=await tripPage('编辑游记',{draftId:'12'})
  await draft.submit()
  assert.equal(requests.at(-1).data.version,3)
})
test('进行中行程仅使用概览，禁止对尚未出发的行程打卡',async()=>{
  await login()
  const trip=setupTrip()
  trip.status='IN_PROGRESS'
  routes['GET itineraries/11/execution-overview']={inProgress:true,planned:[],visits:[{plannedItemId:'23'}]}
  const p=await tripPage('行程执行')
  assert.deepEqual(p.data.stops.map(s=>s.visited),[true,false])
  assert.ok(!requests.some(r=>r.key.endsWith('/execution-comparison')))
  p.data.overview.inProgress=false
  const count=requests.length
  await p.checkIn(event({i:1}))
  assert.equal(requests.length,count)
})
test('规划偏好采用后端选项，未选时不提交，有选择时按原值保存',async()=>{
  await login()
  setupTrip()
  routes['GET itineraries/11/planning/choices']={paces:[{value:'pace1',label:'节奏'}],tags:[{value:'tag1',label:'兴趣'}]}
  routes['GET itineraries/11/planning/request']=o=>fail(o,404,'未创建')
  routes['PUT itineraries/11/planning/request']={version:1}
  routes['POST itineraries/11/planning/generate']={id:'991'}
  const p=await tripPage('智能规划')
  const count=requests.length
  await p.submit()
  assert.equal(requests.length,count)
  p.tagsChanged({detail:{value:['tag1']}})
  await p.submit()
  assert.deepEqual(requests.at(-2).data.draft.preferences,{pace:'pace1',tags:['tag1'],notes:''})
  assert.equal(requests.at(-2).timeout,30000)
  assert.equal(requests.at(-1).timeout,120000)
  assert.match(url,/proposalId=991/)
})
test('举报只允许一个目标，评论与公开行程不能作为帖子提交',async()=>{
  await login()
  routes['POST governance/reports']=o=>o.success({statusCode:204,data:''})
  for(const target of [{commentId:'55'},{publicId:'test-id'}]){
    const form=await load('举报内容',target)
    form.data.fields[0].value='测试数据'
    await form.submit()
    const {commandId,reason,...params}=requests.at(-1).data
    assert.deepEqual(params,target)
    assert.ok(commandId)
  }
  const form=await load('举报内容',{postId:'1',commentId:'55'})
  const before=requests.length
  await form.submit()
  assert.equal(requests.length,before)
})
