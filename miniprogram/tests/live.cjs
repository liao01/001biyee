// Run only from python -m scripts.run_mobile_e2e. No real accounts or remote endpoints.
const fs=require('node:fs')
const assert=require('node:assert/strict')
const seed=JSON.parse(fs.readFileSync(0,'utf8'))
assert.match(seed.url,/^http:\/\/127\.0\.0\.1:\d+\/lyw$/)
assert.match(seed.label,/^mobile[a-f0-9]{12}$/)
const config=require('../config')
config.baseUrl='http://mobile.invalid/lyw'
config.secureBaseUrl='https://mobile.invalid/lyw'
const api=require('../lib/http')
const {go}=require('../lib/page')
const registry={}
let url,modal,step,failures=0
let dropNextAccess=false
const paths=new Set()
const observed=new Set()
const compatibility=new Set()
let checkingCompatibility=false
// Compare successful requests against the current controller sources, counting POST/PATCH aliases once.
function reportCoverage(){
  const root=__dirname+'/../../business/src/main/java/com/jiawa/lyw'
  const routes=new Set()
  for(const file of fs.readdirSync(root,{recursive:true}).filter(f=>f.endsWith('Controller.java'))){
    const source=fs.readFileSync(root+'/'+file,'utf8').replace(/\/\*[\s\S]*?\*\/|^\s*\/\/.*$/gm,'')
    if(!/@(?:RestController|Controller)\b/.test(source))continue
    const base=source.match(/@RequestMapping\("(\/web[^"]*)"\)/)?.[1]||''
    for(const [,verb,args=''] of source.matchAll(/@(Get|Post|Delete|Put|Request)Mapping(?:\(([^)]*)\))?/g)){
      if(verb==='Request'&&!args.includes('RequestMethod.POST'))continue
      const path=base+(args.match(/"([^"]*)"/)?.[1]||'')
      if(path.startsWith('/web/'))routes.add((verb==='Request'?'POST':verb.toUpperCase())+' '+path)
    }
  }
  const matched=(requests)=>[...routes].filter(route=>{
    const pattern=new RegExp('^'+route.replace(/\{[^}]+\}/g,'[^/]+')+'$')
    return [...requests].some(key=>pattern.test(key))
  })
  const mobile=matched(observed)
  const extra=matched(compatibility).filter(route=>!mobile.includes(route))
  const missing=[...routes].filter(route=>!mobile.includes(route)&&!extra.includes(route))
  console.log('Mobile routes',mobile.length,'compatibility only',extra.length,'of',routes.size)
  for(const route of extra.sort())console.log('Compatibility only',route)
  for(const route of missing.sort())console.log('Unverified',route)
}
const reviews=new Map()
async function approve(id){
  assert.match(id,/^[a-f0-9-]{36}$/i)
  const response=await fetch(seed.url+'/admin/moderation/cases/'+id+'/decisions',{
    method:'POST',redirect:'error',headers:{token:seed.reviewer,'Content-Type':'application/json'},
    body:JSON.stringify({commandId:require('node:crypto').randomUUID(),action:'APPROVE',reason:'测试数据 '+seed.label})
  })
  assert.ok(response.ok)
}
const nav=o=>url=o.url
global.getApp=()=>({top:8})
global.getCurrentPages=()=>[{},{}]
global.wx={
  reLaunch:nav,navigateTo:nav,redirectTo:nav,navigateBack(){url='back'},
  showModal(o){modal=o.success({confirm:true})},
  setNavigationBarTitle(){},showToast(){},
  getFileSystemManager:()=>({readFile:o=>o.success({data:fs.readFileSync(__dirname+'/../assets/lake.jpg','base64')})}),
  async request(o){
    const base=o.url.startsWith(config.secureBaseUrl+'/web/')?config.secureBaseUrl:config.baseUrl
    assert.ok(o.url.startsWith(base+'/web/'))
    if(base===config.baseUrl){
      assert.equal(o.method,'GET')
      assert.equal(Object.keys(o.header).length,0)
      assert.match(o.url.slice(base.length),/^\/web\/(post\/(categories|post-findAll|detail)|comment\/findall-comment|discovery\/types|public-itineraries\/[\da-f-]{36})$/)
    }
    const dest=new URL(seed.url+o.url.slice(base.length))
    assert.equal(dest.hostname,'127.0.0.1')
    const key=o.method+' '+dest.pathname.replace(/\/[\da-f-]{10,}(?=\/|$)/gi,'/:id')
    const options={method:o.method,headers:{...o.header},redirect:'error',signal:AbortSignal.timeout(20000)}
    if(dropNextAccess&&dest.pathname==='/lyw/web/identity/me'){
      delete options.headers.Authorization
      dropNextAccess=false
    }
    if(o.method==='GET'){
      for(const [name,value] of Object.entries(o.data||{}))dest.searchParams.set(name,value)
    }else if(o.data){
      options.headers['Content-Type']='application/json'
      options.body=JSON.stringify(o.data)
    }
    try{
      const res=await fetch(dest,options)
      const data=await res.text()
      if(!res.ok || /"success"\s*:\s*false/.test(data)){
        const code=data.match(/"errorCode"\s*:\s*"([A-Z_]+)"/)?.[1]
        console.log('Response',key,res.status,code||'')
      }else{
        if(!checkingCompatibility)paths.add(key)
        const requests=checkingCompatibility?compatibility:observed
        requests.add(o.method+' '+dest.pathname.slice('/lyw'.length))
        if(res.status===202){
          const content=JSON.parse(data).content
          reviews.set(dest.pathname.split('/').pop(),content.reviewId||content.commandId)
        }
      }
      o.success({statusCode:res.status,data,header:{'set-cookie':res.headers.get('set-cookie')}})
    }catch{console.log('Transport failure',key);o.fail()}
  }
}
for(const route of require('../app.json').pages){
  global.Page=p=>registry[route]=p
  require('../'+route)
}
async function open(name,params={}){
  go(name,params)
  const [path,query]=url.slice(1).split('?')
  const cfg=registry[path]
  const p={...cfg,data:structuredClone(cfg.data),setData(patch){
    for(const [k,v] of Object.entries(patch)){
      const keys=k.replace(/\[(\d+)\]/g,'.$1').split('.')
      const field=keys.pop()
      keys.reduce((x,key)=>x[key],this.data)[field]=v
    }
  }}
  p.onLoad(Object.fromEntries(new URLSearchParams(query)))
  await p.onShow()
  assert.ok(!p.data.error,name)
  return p
}
const tap=(dataset,value)=>({currentTarget:{dataset},detail:{value}})
async function submit(page,fields={}){
  for(const [key,value] of Object.entries(fields)){
    const i=page.data.fields.findIndex(f=>f.key===key)
    assert.ok(i>=0,key)
    page.change(tap({i},value))
  }
  url=''
  await page.submit()
  assert.ok(url,'navigation')
}
async function check(label,work){
  step=label
  try{await work();console.log('OK',label)}
  catch(e){failures++;console.log('FAIL',label,e.name,e.stack.split('\n').find(l=>l.includes('live.cjs:'))?.match(/live.cjs:\d+/)?.[0]||'')}
}
async function capturedLink(email,kind){
  for(let attempt=0;attempt<100;attempt++){
    for(const file of fs.readdirSync('mail').filter(f=>f.endsWith('.json'))){
      const record=JSON.parse(fs.readFileSync('mail/'+file,'utf8'))
      if(record.email===email && record.kind===kind)return record.link
    }
    await new Promise(resolve=>setTimeout(resolve,100))
  }
  throw Error('No captured test mail')
}
async function run(){
  const {owner}=seed.accounts
  const {planned,in_progress,completed}=seed.itineraries
  const trip=(name,tripId=planned,params={})=>open(name,{tripId,...params})
  const title='测试数据 '+seed.label
  await check('注册、验证邮件和重置密码',async()=>{
    const email=seed.label+'@example.test'
    const password=owner.password
    await submit(await open('注册'),{email,password,confirm:password})
    assert.ok(decodeURIComponent(url).includes('验证邮箱'))
    await submit(await open('验证邮箱'),{token:await capturedLink(email,'VERIFY_EMAIL')})
    await submit(await open('找回密码'),{email})
    const newPassword=seed.accounts.companion.password
    assert.ok(decodeURIComponent(url).includes('设置新密码'))
    await submit(await open('设置新密码'),{token:await capturedLink(email,'RESET_PASSWORD'),newPassword,confirm:newPassword})
    await submit(await open('登录'),{email,password:newPassword})
    assert.ok(api.signedIn())
    await api.logout()
    if(seed.android){
      await require('../../android/tests/session.cjs')({email,password:newPassword,title,transport:wx.request})
      console.log('OK 安卓构建页面匿名浏览、登录、刷新和发布')
    }
  })
  await submit(await open('登录'),{email:owner.email,password:owner.password})
  assert.ok(api.signedIn())
  console.log('OK 登录')
  await check('旅行助手接收多段回答',async()=>{
    const p=await open('旅行助手')
    p.draft(tap({},title+' 推荐一个地点'))
    await p.send()
    assert.equal(p.data.messages[0]?.answer,title)
  })
  await check('访问凭证缺失后刷新和重试',async()=>{
    dropNextAccess=true
    await api.get('identity/me')
    assert.ok(paths.has('POST /lyw/web/identity/refresh'))
  })
  await check('地图关键字',async()=>{
    const map=await open('map')
    map.input(tap({},'杭州'))
    await map.onShow()
    assert.ok(paths.has('GET /lyw/web/location/searchLocation'))
  })
  for(const name of ['home','me','trips','map','我的收藏','发布历史','浏览历史','粉丝数据','关注列表','通知','举报与申诉','协作通知','旅行偏好','旅行灵感']){
    await check(name,()=>open(name))
  }
  await check('编辑个人资料与头像',async()=>{
    const form=await open('编辑资料')
    form.photo='lake.jpg'
    const username='测试'+seed.label.slice(-6)
    await submit(form,{username,birthday:'1990-01-01',bio:title})
    assert.equal((await open('me')).data.name,username)
  })
  await check('保存旅行偏好',async()=>{
    await submit(await open('旅行偏好'),{destinationTypes:'杭州',interests:'美食',budgetAmount:'2000',budgetCurrency:'CNY'})
    const form=await open('旅行偏好')
    assert.equal(form.data.fields.find(f=>f.key==='destinationTypes').value,'杭州')
  })
  await check('作者主页',()=>open('作者主页',{author:seed.accounts.companion.memberId}))
  await check('搜索',()=>open('搜索',{keyword:'杭州'}))
  await check('发帖',async()=>{
    const p=await open('publish')
    p.setData({title,body:title+' 湖畔漫步',code:p.data.options[0].code,images:['lake.jpg']})
    await p.submit()
    assert.equal(p.data.images.length,0)
  })
  await check('审核并读取帖子详情',async()=>{
    await approve(reviews.get('post-save'))
    const home=await open('home')
    const post=home.data.columns.flat().find(r=>r.title===title)
    seed.postId=post.id
    const detail=await open('post',{postId:post.id})
    assert.equal(detail.data.post.title,title)
    assert.ok(detail.data.post.self)
    assert.ok(detail.data.gallery.length)
  })
  await check('手动预订参考',async()=>{
    await submit(await trip('手动添加参考'),{title,placeName:'测试酒店',summary:title,referencePrice:'100.00'})
    assert.ok((await trip('预订参考')).data.bookings.some(b=>b.title===title))
  })
  let extraTrip
  await check('创建行程及状态转换',async()=>{
    const {startDate,endDate}= (await trip('行程编辑')).data.trip
    await submit(await open('创建行程'),{title,startDate,endDate,destination:'杭州'})
    const id=new URL(url,'https://mobile.invalid').searchParams.get('tripId')
    assert.ok(!(await trip('行程编辑',id)).data.trip.allowedTransitions.includes('PLANNED'))
    await submit(await trip('日程安排',id),{title})
    const p=await trip('行程编辑',id)
    const i=p.data.trip.allowedTransitions.indexOf('PLANNED')
    assert.ok(i>=0)
    p.transition(tap({},i))
    await modal
    assert.equal(p.data.trip.status,'PLANNED')
    extraTrip=id
  })
  await check('检索并确认预订参考',async()=>{
    const p=await trip('检索预订参考')
    await p.submit()
    assert.ok(p.data.results[0].candidateToken)
    await p.confirmBooking(tap({i:0}))
    assert.ok((await trip('预订参考')).data.bookings.some(b=>Number(b.referencePrice)===688))
  })
  await check('地点检索、绑定、地图与解绑',async()=>{
    const p=await trip('选择地点')
    p.input(tap({},'杭州'))
    await p.find()
    assert.ok(p.data.options.length)
    await p.add(tap({i:0}))
    const map=await trip('每日地图')
    assert.ok(map.data.markers.length)
    const editor=await trip('行程编辑')
    const i=editor.data.current.items.findIndex(r=>r.placeReference)
    assert.ok(i>=0)
    editor.remove(tap({i,place:true}))
    await modal
    assert.ok(!editor.data.current.items[i].placeReference)
  })
  await check('行程概览更新',async()=>{
    await submit(await trip('行程概览'),{title})
    assert.equal((await trip('行程编辑')).data.trip.title,title)
  })
  await check('行程目的地',async()=>{
    const p=await trip('行程目的地')
    p.add()
    await submit(p,{[p.data.fields.at(-1).key]:'杭州'})
    assert.equal((await trip('行程编辑')).data.trip.destinations.at(-1).name,'杭州')
  })
  await check('日程增改删',async()=>{
    await submit(await trip('日程安排'),{title})
    let p=await trip('行程编辑')
    const itemId=p.data.current.items.find(i=>i.title===title).id
    await submit(await trip('日程安排',planned,{itemId}),{notes:title})
    p=await trip('行程编辑')
    const i=p.data.current.items.findIndex(r=>r.id===itemId)
    assert.ok(p.data.current.items[i].notes===title)
    if(i>0)await p.up(tap({i}))
    p.remove(tap({i:p.data.current.items.findIndex(r=>r.id===itemId)}))
    await modal
    assert.ok(!p.data.current.items.some(r=>r.id===itemId))
  })
  for(const name of ['成员协作','旅行费用','费用分摊','每日地图','预订参考','行程执行','分享行程']){
    await check(name,()=>trip(name,in_progress))
  }
  await check('记录实际到访',async()=>{
    const p=await trip('行程执行',in_progress)
    assert.ok(p.data.overview.inProgress)
    const day=p.data.trip.days.findIndex(d=>d.items.some(item=>!p.data.visits.some(v=>v.plannedItemId===item.id)))
    await p.change(tap({day}))
    const i=p.data.stops.findIndex(s=>!s.visited)
    assert.ok(i>=0)
    await p.checkIn(tap({i}))
    assert.ok(p.data.stops[i].visited)
  })
  await check('已完成行程对比',async()=>{
    const p=await trip('行程执行',completed)
    assert.ok(p.data.completed && p.data.visits.length)
  })
  await check('新增及更正费用',async()=>{
    const p=await trip('新增费用',in_progress)
    const i=p.data.fields.find(f=>f.key==='visibility').choices.findIndex(c=>c[0]==='PERSONAL')
    await submit(p,{visibility:i,amount:'22.00',description:title})
    const find=async()=>(await trip('旅行费用',in_progress)).data.expenses.entries.find(r=>r.description===title)
    await submit(await trip('更正费用',in_progress,{expenseId:(await find()).id}),{amount:'26.50'})
    assert.equal(Number((await find()).amount),26.5)
  })
  await check('生成和编辑游记',async()=>{
    const p=await trip('生成游记',completed)
    const id=p.data.visits[0].id
    p.selected(tap({},[id]))
    p.describe(tap({id},'测试数据 园林和小桥'))
    await p.generate()
    assert.ok(p.data.drafts.length)
    await p.generationStatus(tap({}))
    assert.ok(p.data.commandState)
    p.generationId=api.commandId()
    await p.generationStatus(tap({cancel:true}))
    assert.ok(paths.has('POST /lyw/web/itineraries/:id/travelogues/commands/:id/cancel'))
    await submit(await trip('编辑游记',completed,{draftId:p.data.drafts[0].id}),{title})
    const edited=await trip('生成游记',completed)
    const i=edited.data.drafts.findIndex(d=>d.title===title)
    assert.ok(i>=0)
    edited.publishDraft(tap({i},0))
    await modal
    assert.ok(reviews.has('publish')||edited.data.drafts[i].postId)
  })
  await check('智能规划和拒绝建议',async()=>{
    const form=await trip('智能规划')
    form.tagsChanged(tap({},[form.data.tagOptions[0].value]))
    await submit(form,{budgetAmount:'1000'})
    const p=await trip('规划记录')
    const proposalId=p.data.proposals[0].id
    const detail=await trip('规划对比',planned,{proposalId})
    assert.equal(detail.data.proposal.status,'READY')
    detail.rejectPlan()
    await modal
    assert.equal((await trip('规划对比',planned,{proposalId})).data.proposal.status,'REJECTED')
  })
  await check('确认规划建议',async()=>{
    const form=await trip('智能规划')
    assert.ok(form.data.tagOptions.some(t=>t.checked))
    await submit(form)
    const proposalId=(await trip('规划记录')).data.proposals[0].id
    const detail=await trip('规划对比',planned,{proposalId})
    const old=detail.data.trip.version
    await detail.confirmPlan()
    assert.ok((await trip('行程编辑')).data.trip.version>old)
  })
  await check('协作邀请和通知已读',async()=>{
    await submit(await trip('邀请成员',extraTrip),{inviteeEmail:seed.accounts.companion.email})
    await submit(await trip('邀请成员'),{inviteeEmail:seed.accounts.companion.email})
    await api.logout()
    const companion=seed.accounts.companion
    await submit(await open('登录'),{email:companion.email,password:companion.password})
    const invitations=await open('协作通知')
    const other=invitations.data.invitations.find(row=>row.itineraryId===extraTrip)
    await invitations.invitation(tap({id:other.invitationId,choice:'decline'}))
    assert.ok(!invitations.data.invitations.some(row=>row.itineraryId===extraTrip))
    const invitation=invitations.data.invitations.find(row=>row.itineraryId===planned)
    await invitations.invitation(tap({id:invitation.invitationId,choice:'accept'}))
    assert.ok(!(invitations.data.invitations||[]).some(row=>row.itineraryId===planned))
    const n=await open('通知')
    const i=n.data.notifications.findIndex(row=>!row.readAt)
    if(i>=0){
      const id=n.data.notifications[i].id
      await n.read(tap({i}))
      assert.ok(n.data.notifications.find(row=>row.id===id)?.readAt)
    }
    await trip('行程编辑')
  })
  let searchType
  if(seed.search)await check('公开行程搜索、翻页和释放游标',async()=>{
    for(const plan of [seed.publication,seed.governance]){
      if(plan.pendingReview)await approve(plan.publicId)
      plan.pendingReview=false
    }
    if(seed.search==='opensearch'){
      const response=await fetch(seed.url+'/admin/discovery/rebuild',{
        method:'POST',headers:{token:seed.reviewer},redirect:'error'
      })
      assert.ok(response.ok)
    }
    const page=await open('搜索')
    searchType=page.data.kinds.find(k=>!k.opensPost&&!k.hasSource).code
    await page.chooseKind(tap({code:searchType}))
    const ids=[seed.publication.publicId,seed.governance.publicId].sort()
    assert.deepEqual(page.data.results.map(row=>row.id).sort(),ids)
    if(seed.search==='mysql'){
      const kinds=page.data.kinds
      const destination=kinds.find(k=>k.hasSource).code
      const travelogue=kinds.find(k=>k.opensPost).code
      const name=page.data.results[0].destinations[0]
      const matches=await api.get('discovery',{type:destination,keyword:name})
      assert.ok(matches.items.some(item=>item.title===name&&item.sourceTitle))
      const byPlace=await api.get('discovery',{type:searchType,keyword:name})
      assert.ok(byPlace.items.some(item=>item.destinations.includes(name)))
      assert.deepEqual((await api.get('discovery',{type:destination,keyword:'%_'})).items,[])
      if(reviews.has('publish'))await approve(reviews.get('publish'))
      const stories=await api.get('discovery',{type:travelogue,keyword:title})
      assert.equal(stories.items.length,1)
      assert.equal(stories.items[0].title,title)
      assert.equal(stories.items[0].content,'')
    }
    const first=await api.get('discovery',{type:searchType,limit:1})
    assert.ok(first.nextCursor)
    const second=await api.get('discovery',{type:searchType,limit:1,cursor:first.nextCursor})
    assert.deepEqual([first.items[0].id,second.items[0].id].sort(),ids)
    if(second.nextCursor)await api.request('DELETE','discovery/cursor',{cursor:second.nextCursor})
    page.cursor=(await api.get('discovery',{type:searchType,limit:1})).nextCursor
    await page.release()
    assert.ok(paths.has('DELETE /lyw/web/discovery/cursor'))
  })
  await check('公开行程审核与复制',async()=>{
    const publicId=seed.publication.publicId
    if(seed.publication.pendingReview)await approve(publicId)
    const pub=await open('公开行程',{publicId})
    url=''
    await pub.copyPlan()
    const copiedId=new URL(url,'https://mobile.invalid').searchParams.get('tripId')
    assert.ok(copiedId && copiedId!==completed)
    await trip('行程编辑',copiedId)
  })
  await check('举报与隔离审核',async()=>{
    const {publicId,pendingReview}=seed.governance
    if(pendingReview)await approve(publicId)
    const pub=await open('公开行程',{publicId})
    pub.reportPlan()
    assert.ok(url.includes('publicId='+publicId))
    await submit(await open('举报内容',{publicId}),{reason:title})
    assert.ok(paths.has('POST /lyw/web/governance/reports'))
    const endpoint=seed.url+'/admin/governance/requests'
    const headers={token:seed.reviewer,'Content-Type':'application/json'}
    const queue=await fetch(endpoint+'?closed=false',{headers,redirect:'error'})
    assert.ok(queue.ok)
    const report=(await queue.json()).content.find(r=>!r.appeal&&r.title.includes(seed.label))
    assert.ok(report)
    const decision=await fetch(endpoint+'/'+report.id+'/resolution',{
      headers,method:'POST',redirect:'error',
      body:JSON.stringify({commandId:api.commandId(),outcome:'DELETE',reason:title})
    })
    assert.ok(decision.ok)
  })
  await check('点赞收藏关注与撤销',async()=>{
    const postId=seed.postId
    assert.ok(postId)
    for(const expected of [true,false]){
      const p=await open('post',{postId})
      await p.like()
      await p.save()
      await p.follow()
      const confirmed=(await open('post',{postId})).data.post
      for(const field of ['liked','saved','followed'])assert.equal(confirmed[field],expected)
    }
  })
  await check('独立验证旧互动接口与新版详情的一致性',async()=>{
    const postId=seed.postId
    const post=await open('post',{postId})
    const before=post.data.post.likes
    assert.ok(!post.data.post.liked&&!post.data.post.saved)
    await post.like()
    checkingCompatibility=true
    try{
      const legacy=(name,actionType)=>api.post('userAction/'+name,{postId,actionType})
      const rows=await legacy('findUserAction')
      assert.equal(rows.length,1)
      const type=rows[0].actionType
      assert.ok(type)
      assert.equal(await legacy('PostUserLikeActionCount'),before+1)
      assert.equal(await legacy('PostUserFavoritedcountActionCount'),post.data.post.favorites)
      await legacy('delUserAction',type)
      assert.equal((await legacy('findUserAction')).length,0)
      await legacy('insertUserAction',type)
      assert.equal(await legacy('PostUserLikeActionCount'),before+1)
    }finally{checkingCompatibility=false}
    const confirmed=await open('post',{postId})
    assert.equal(confirmed.data.post.liked,true)
    await confirmed.like()
    assert.equal((await open('post',{postId})).data.post.likes,before)
  })
  await check('独立验证历史图片验证码响应格式',async()=>{
    const path='/web/kaptcha/image-code/'+seed.label+'-'+api.commandId()
    const reply=await fetch(seed.url+path,{redirect:'error',signal:AbortSignal.timeout(10000)})
    assert.equal(reply.status,200)
    assert.equal(reply.headers.get('content-type')?.split(';')[0],'image/jpeg')
    assert.match(reply.headers.get('cache-control'),/no-store/)
    const image=Buffer.from(await reply.arrayBuffer())
    assert.equal(image.readUInt16BE(0),0xffd8)
    assert.equal(image.readUInt16BE(image.length-2),0xffd9)
    compatibility.add('GET '+path)
  })
  await check('作者关注和取消，查看作者收藏',async()=>{
    const p=await open('作者主页',{author:owner.memberId})
    await p.switchPosts(tap({favorites:'yes'}))
    assert.ok(!p.data.error)
    await p.follow()
    assert.equal(p.data.followed,true)
    await p.follow()
    assert.equal(p.data.followed,false)
  })
  await check('评论创建、审核、编辑和删除',async()=>{
    const postId=seed.postId
    assert.ok(postId)
    const p=await open('评论',{postId})
    p.draft(tap({},title))
    await p.send()
    await approve(reviews.get('save-comment'))
    await p.onShow()
    const i=p.data.people.findIndex(r=>r.mine&&r.body===title)
    assert.ok(i>=0)
    p.editComment(tap({i}))
    p.draft(tap({},title+' 更新'))
    await p.send()
    await approve(reviews.get('update-comment'))
    await p.onShow()
    const item=p.data.people.find(r=>r.body===title+' 更新')
    assert.ok(item?.commentId)
    p.removeComment(tap({id:item.commentId}))
    await modal
    assert.ok(!p.data.people.some(r=>r.commentId===item.commentId))
  })
  await check('更改成员权限和移除成员',async()=>{
    await api.logout()
    await submit(await open('登录'),{email:owner.email,password:owner.password})
    const p=await trip('成员协作')
    const find=()=>p.data.members.findIndex(m=>m.memberId===seed.accounts.companion.memberId)
    const before=p.data.members[find()].role
    p.manage(tap({i:find()},1))
    await modal
    assert.notEqual(p.data.members[find()].role,before)
    p.manage(tap({i:find(),action:'remove'}))
    await modal
    assert.ok(find()<0||p.data.members[find()].state!=='ACTIVE')
  })
  await check('作者申诉',async()=>{
    const notices=(await open('举报与申诉')).data.notices
    const notice=notices.find(n=>n.canAppeal&&n.title.includes(seed.label))
    assert.ok(notice)
    await submit(await open('申诉',{decision:notice.commandId}),{reason:title})
    assert.ok(paths.has('POST /lyw/web/governance/decisions/:id/appeals'))
  })
  await check('转让行程负责人',async()=>{
    const p=await trip('成员协作',in_progress)
    const i=p.data.members.findIndex(m=>m.memberId===seed.accounts.companion.memberId)
    assert.ok(i>=0)
    p.manage(tap({i,action:'transfer'}))
    await modal
    assert.equal((await trip('成员协作',in_progress)).data.owner,false)
  })
  await check('撤回公开行程',async()=>{
    const p=await trip('分享行程',completed)
    p.withdraw()
    await modal
    assert.ok(paths.has('PUT /lyw/web/itineraries/:id/publication'))
    if(seed.search){
      const results=await api.get('discovery',{type:searchType})
      assert.ok(!results.items.some(row=>row.id===seed.publication.publicId))
    }
  })
  await check('作者删除帖子',async()=>{
    await api.logout()
    await submit(await open('登录'),{email:owner.email,password:owner.password})
    const p=await open('post',{postId:seed.postId})
    p.remove()
    await modal
    assert.equal(url,'back')
    assert.ok(!(await open('home')).data.columns.flat().some(r=>r.id===seed.postId))
  })
  await api.logout()
  assert.ok(!api.signedIn())
  console.log('Successful method/path pairs',paths.size,'failed scenarios',failures)
  reportCoverage()
  if(failures)process.exitCode=1
}
run().catch(err=>{console.error('Failed at',step||'login',err.name);process.exitCode=1})
