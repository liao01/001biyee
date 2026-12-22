// Only the isolated runner supplies a transport. Never open a network connection from JSDOM.
const fs=require('node:fs')
const assert=require('node:assert/strict')
const {JSDOM}=require('../../web/node_modules/jsdom')

module.exports=async function session({email,password,title,transport}){
  const read=file=>fs.readFileSync(__dirname+'/../app/build/mobile/'+file,'utf8')
  const dom=new JSDOM(read('index.html'),{url:'https://appassets.androidplatform.net/',runScripts:'outside-only'})
  const w=dom.window
  const base=read('server.txt').trim()
  const secure=base.replace(/^http:/,'https:')
  const history=[]
  let expired=false
  w.scrollTo=()=>{}
  w.Native={request(id,raw){
    const req=JSON.parse(raw)
    const url=new URL(req.url)
    const path=req.url.split('/web/')[1]
    const protectedRequest=req.method!=='GET'||Object.keys(req.header).length>0||path.startsWith('identity/')
    assert.equal(req.url,(protectedRequest?secure:base)+'/web/'+path)
    history.push(path)
    if(path==='post/post-save'&&!expired){
      expired=true
      delete req.header.Authorization
    }
    if(path==='identity/refresh')assert.ok(req.header.Cookie?.includes('refresh_token='))
    req.url=url.protocol+'//mobile.invalid/lyw/web/'+path
    transport({...req,success:res=>w.complete(id,res),fail:()=>w.complete(id,null)})
  }}
  try{
    for(const file of ['vue.js','pages.js','runtime.js'])w.eval(read(file))
    const ready=async()=>{
      const page=w.getCurrentPages().at(-1)
      await page.ready
      assert.ok(!page.data.error)
      return page
    }
    await ready()
    w.wx.navigateTo({url:'/pages/form/index?name='+encodeURIComponent('登录')})
    const login=await ready()
    for(const [i,f] of login.data.fields.entries()){
      login.change({currentTarget:{dataset:{i}},detail:{value:f.key==='email'?email:password}})
    }
    await login.submit()
    await ready()
    assert.ok(history.includes('identity/me'))
    w.wx.reLaunch({url:'/pages/publish/index'})
    const post=await ready()
    w.wx.getFileSystemManager=()=>({readFile:({success})=>success({data:fs.readFileSync(__dirname+'/../app/build/mobile/assets/lake.jpg','base64')})})
    post.setData({title,body:title,images:['lake.jpg'],code:post.data.options[0].code})
    await post.submit()
    assert.equal(post.data.images.length,0)
    assert.deepEqual(history.filter(path=>['identity/refresh','post/post-save'].includes(path)),
      ['post/post-save','identity/refresh','post/post-save'])
  }finally{
    dom.window.close()
  }
}
