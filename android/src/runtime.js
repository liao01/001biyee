const {h,reactive,shallowRef,createApp,nextTick}=Vue
const stack=[], active=shallowRef(null), pending=new Map(), photos=new Map()
let sequence=0, toastTimer
document.addEventListener('visibilitychange',()=>sessionVisible(!document.hidden))
window.getApp=()=>({top:8})
window.getCurrentPages=()=>stack
function show(page){
  active.value=page
  document.querySelector('#app').className=page.route.split('/')[1]
  page.ready=page.onShow?.()
  nextTick(()=>window.scrollTo(0,0))
}
function releasePhotos(page){
  for(const url of page?.images||[]){
    URL.revokeObjectURL(url)
    photos.delete(url)
  }
}
function navigate({url},mode){
  const before=active.value
  before?.onHide?.()
  if(before)before.scroll=scrollY
  if(mode==='reset')stack.forEach(releasePhotos)
  if(mode==='replace')releasePhotos(before)
  if(mode==='reset')stack.length=0
  if(mode==='replace')stack.pop()
  const [route,query='']=url.slice(1).split('?')
  const config=screens[route]
  const page={...config,route,images:new Set(),data:reactive(JSON.parse(JSON.stringify(config.data))),setData(patch){
    for(const [path,value] of Object.entries(patch)){
      const keys=path.replace(/\[(\d+)\]/g,'.$1').split('.')
      const last=keys.pop()
      keys.reduce((o,k)=>o[k],this.data)[last]=value
    }
  }}
  stack.push(page)
  page.onLoad(Object.fromEntries(query.split('&').filter(Boolean).map(s=>s.split('='))))
  show(page)
}
window.back=()=>{
  const preview=document.querySelector('#preview')
  if(preview.open){preview.close();return true}
  if(stack.length<=1)return false
  releasePhotos(active.value)
  stack.pop().onHide?.()
  const page=stack[stack.length-1]
  show(page)
  Promise.resolve(page.ready).then(()=>nextTick(()=>window.scrollTo(0,page.scroll||0)))
  return true
}
const imageUrl=url=>/^https?:\/\//i.test(url)?'/remote?src='+encodeURIComponent(url):url||undefined
window.complete=(id,reply)=>{
  const req=pending.get(id)
  if(!req)return
  pending.delete(id)
  if(reply)req.success(reply)
  else req.fail()
}
window.wx={
  request(req){
    pending.set(++sequence,req)
    Native.request(sequence,JSON.stringify(req))
  },
  navigateBack:back,navigateTo:navigate,reLaunch:o=>navigate(o,'reset'),redirectTo:o=>navigate(o,'replace'),
  setNavigationBarTitle({title}){stack[stack.length-1].navigationBarTitleText=title},
  showToast({title}){
    const toast=document.getElementById('toast')
    toast.textContent=title
    toast.hidden=false
    clearTimeout(toastTimer)
    toastTimer=setTimeout(()=>toast.hidden=true,3000)
  },
  showModal({title,content,showCancel,success}){
    const msg=title+'\n'+content
    success({confirm:showCancel===false?(alert(msg),true):confirm(msg)})
  },
  previewImage({current}){
    const el=document.querySelector('#preview')
    el.querySelector('img').src=imageUrl(current)
    el.onclick=()=>el.close()
    el.showModal()
  },
  chooseMedia({count,success}){
    const owner=active.value
    const input=document.createElement('input')
    input.type='file'
    input.accept='image/jpeg,image/png,image/webp'
    input.multiple=count>1
    input.onchange=()=>{
      const files=Array.from(input.files).slice(0,count)
      if(!files.length)return
      if(files.some(f=>f.size>8*1024*1024 || !/^image\/(jpeg|png|webp)$/.test(f.type)))
        return wx.showToast({title:'请选择 8 MB 内的 JPEG、PNG 或 WebP 图片'})
      success({tempFiles:files.map(file=>{
        const tempFilePath=URL.createObjectURL(file)
        owner.images.add(tempFilePath)
        photos.set(tempFilePath,file)
        return {tempFilePath}
      })})
    }
    input.click()
  },
  getFileSystemManager:()=>({readFile({filePath,success,fail}){
    const reader=new FileReader()
    reader.onload=()=>success({data:reader.result.split(',')[1]})
    reader.onerror=fail
    reader.readAsDataURL(photos.get(filePath))
  }})
}
function mapView(markers,props,fire){
  const bounds=axis=>{
    const values=markers.map(m=>Number(m[axis]))
    const min=Math.min(...values),span=Math.max(...values)-min
    return m=>span?15+70*(m[axis]-min)/span:50
  }
  const x=bounds('longitude'),y=bounds('latitude')
  return h('section',{...props,class:[props.class,'places']},[
    h('small','地点分布 · 点击箭头打开地图'),
    ...markers.map(m=>h('aside',{style:{left:x(m)+'%',top:(100-y(m))+'%'}},[
      h('button',{onClick:()=>fire('bindmarkertap',{markerId:m.id})},m.title||m.callout?.content||'地点'),
      h('button',{onClick:()=>Native.map(+m.latitude,+m.longitude)},' ↗')
    ]))
  ])
}
function H(tag,a,children){
  const page=active.value, dataset={}
  const props={class:a.class,style:a.style?.replace(/([\d.]+)rpx/g,(_,n)=>n/7.5+'vw')}
  for(const key in a)if(key.startsWith('data-'))dataset[key.slice(5)]=a[key]
  const fire=(key,detail={})=>page[a[key]]?.({detail,currentTarget:{dataset}})
  if(a.catchtap)props.onClick=e=>{e.stopPropagation();fire('catchtap')}
  if(a.bindtap)props.onClick=()=>fire('bindtap')
  if(a['open-type']==='share')props.onClick=()=>Native.share(page.onShareAppMessage().title+'\n'+(page.data.post?.body||''))
  if(tag==='image')return h('img',{...props,src:imageUrl(a.src),alt:'',loading:'lazy',style:[props.style,{objectFit:a.mode==='aspectFill'?'cover':undefined}]})
  if(tag==='input'||tag==='textarea')return h(tag,{...props,disabled:!!a.disabled,...(a.value===undefined?{}:{value:a.value}),placeholder:a.placeholder,
    type:'password' in a?'password':a.type==='digit'?'number':a.type,maxlength:a.maxlength>0?a.maxlength:undefined,
    onInput:e=>fire('bindinput',{value:e.target.value}),onKeyup:e=>{if(e.key==='Enter')fire('bindconfirm')}})
  if(tag==='checkbox')return h('input',{type:'checkbox',value:a.value,...(a.checked===undefined?{}:{checked:a.checked})})
  if(tag==='checkbox-group')props.onChange=e=>fire('bindchange',{value:Array.from(e.currentTarget.querySelectorAll(':checked'),el=>el.value)})
  if(tag==='picker'){
    const change={onChange:e=>fire('bindchange',{value:e.target.value}),value:a.value??''}
    const control=a.mode==='date'?h('input',{...change,type:'date'}):h('select',change,[
      h('option',{disabled:true,value:''},'请选择'),...(a.range||[]).map((item,i)=>h('option',{value:i},a['range-key']?item[a['range-key']]:item))])
    return h('div',{class:'picker'},[...children,control])
  }
  if(tag==='map')return mapView(a.markers,props,fire)
  if(tag==='swiper')props.onScroll=e=>fire('bindchange',{current:Math.round(e.target.scrollLeft/e.target.clientWidth)})
  return h(({view:'div',text:'span'})[tag]||tag,props,children)
}
function T(name,data){
  return views[name](new Proxy(data,{has:(_,key)=>!['T','H','undefined'].includes(key)}),H,T)
}
navigate({url:'/pages/home/index'})
createApp({render(){
  const p=active.value
  return h('article',{key:p.route+(p.data.name||'')},[
    p.navigationStyle!=='custom'?h('header',[h('button',{onClick:()=>back()||wx.reLaunch({url:'/pages/home/index'})},'‹'),p.navigationBarTitleText]):null,
    ...T(p.route,p.data)
  ])
}}).mount('#app')
