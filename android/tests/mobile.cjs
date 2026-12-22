const {JSDOM}=require('../../web/node_modules/jsdom')
const fs=require('node:fs')
const assert=require('node:assert/strict')
const test=require('node:test')
const read=file=>fs.readFileSync(__dirname+'/../app/build/mobile/'+file,'utf8')
test('首页、详情、返回、登录保护及所有主导航',async()=>{
  const dom=new JSDOM(read('index.html'),{url:'https://appassets.androidplatform.net/',runScripts:'outside-only'})
  const w=dom.window, doc=w.document
  const calls=[]
  w.scrollTo=()=>{}
  w.Native={request(id,raw){
    const req=JSON.parse(raw)
    const path=req.url.split('/web/')[1]
    calls.push([req.method,path,req.header])
    const content={
      'post/categories':[{name:'自然',code:'N'}],
      'post/post-findAll':[{postId:'123',postTitle:'湖畔',imageUrls:'/lyw/uploads/lake.jpg'}],
      'post/detail':{post:{title:'湖畔',description:'出发'},author:{id:'20',name:'旅人'},images:['/lyw/uploads/lake.jpg'],interactionCounts:{like:2},comments:[]}
    }[path]
    w.complete(id,{statusCode:200,data:JSON.stringify({success:true,content})})
  }}
  for(const file of ['vue.js','pages.js','runtime.js'])w.eval(read(file))
  const ready=async()=>{await w.getCurrentPages().at(-1).ready;await w.Vue.nextTick()}
  await ready()
  const el=s=>doc.querySelector(s)
  assert.equal(el('.card-title').textContent,'湖畔')
  assert.equal(doc.querySelectorAll('.tab').length,3)
  assert.equal(new URL(el('.cover img').src).searchParams.get('src'),read('server.txt')+'/uploads/lake.jpg')
  el('.cover').click()
  await ready()
  assert.equal(el('.body').textContent,'出发')
  assert.equal(w.back(),true)
  await ready()
  assert.equal(doc.querySelectorAll('.nav-item').length,5)
  for(const i of [2,3,4,0,1]){
    doc.querySelectorAll('.nav-item')[i].click()
    await ready()
    assert.equal(el('#app').className,['home','map','publish','trips','me'][i])
  }
  el('.btn').click()
  await ready()
  assert.equal(el('#app').className,'form')
  assert.equal(el('input[type=password]').disabled,false)
  assert.ok(calls.every(([method,path,header])=>method==='GET'&&!Object.keys(header).length&&path.startsWith('post/')))
  dom.window.close()
})
test('安卓模板渲染智能规划多选及行程执行的两种状态',async t=>{
  const dom=new JSDOM(read('index.html'),{url:'https://appassets.androidplatform.net/',runScripts:'outside-only'})
  t.after(()=>dom.window.close())
  const w=dom.window
  w.scrollTo=()=>{}
  const errors=[]
  w.console.error=e=>errors.push(e)
  w.Native={request(id){w.complete(id,{statusCode:200,data:JSON.stringify({success:true,content:[]})})}}
  for(const file of ['vue.js','pages.js','runtime.js'])w.eval(read(file))
  const show=async (page,name,content)=>{
    w.screens['pages/'+page+'/index'].load=async()=>content
    w.wx.navigateTo({url:'/pages/'+page+'/index?name='+encodeURIComponent(name)})
    const current=w.getCurrentPages().at(-1)
    await current.ready
    await w.Vue.nextTick()
    assert.equal(errors.length,0)
    return current
  }
  const data={fields:[],submit:'生成',history:[],tagOptions:[{value:'one',label:'人文',checked:true},{value:'two',label:'自然',checked:false}]}
  const form=await show('form','智能规划',data)
  const inputs=w.document.querySelectorAll('.tag-options input')
  assert.equal(inputs.length,2)
  assert.ok(inputs[0].checked)
  inputs[1].click()
  await w.Vue.nextTick()
  assert.deepEqual(Array.from(form.tags),['one','two'])
  const current={date:'2026-12-01'}
  const records={trip:{days:[current]},current,stops:[{title:'旅程',visited:false}],visits:[]}
  await show('itinerary','行程执行',{...records,completed:false,overview:{today:current.date,planned:[],inProgress:true}})
  assert.match(w.document.body.textContent,/记录到访/)
  await show('itinerary','行程执行',{...records,completed:true,overview:null})
  assert.match(w.document.body.textContent,/行程已完成/)
  assert.doesNotMatch(w.document.body.textContent,/记录到访/)
})
