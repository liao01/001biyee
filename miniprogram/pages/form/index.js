const {page,go,toast} = require('../../lib/page')
const api = require('../../lib/http')
const forms = require('../../data/forms')
const {profile,avatar} = require('../../lib/posts')
const accounts=['登录','注册','找回密码','设置新密码','验证邮箱']
function choices(rows){return rows.map(r=>[r.value,r.label])}
page('',{
  async load(){
    if (this.data.fields && !this.data.error) return {}
    const {name}=this.data
    const account=accounts.includes(name)
    if (!account) api.current()
    const [submit,...schema]=forms[name]
    const values={}, options={}
    if(name==='编辑资料'){
      const user=await profile(api.current().id)
      this.avatarPath=user.avatar
      Object.assign(values,user,{birthday:user.birthday?.slice(0,10) || ''})
    }
    if(this.params.tripId){
      this.root='itineraries/'+this.params.tripId
      this.trip=await api.get(this.root)
      this.day=this.trip.days[Number(this.params.day || 0)]
      if(name==='行程概览')Object.assign(values,this.trip)
      if(name==='行程目的地'){
        this.trip.destinations.forEach((d,i)=>schema.push(['destination'+i,'目的地','text',d.name]))
      }
      if(name==='日程安排'){
        options.dayId=this.trip.days.map(day=>[day.id,day.date])
        values.dayId=this.day.id
        if(this.params.itemId){
          const item=this.day.items.find(i=>i.id===this.params.itemId)
          if(!item)throw Error('日程已变更，请返回刷新')
          Object.assign(values,item)
        }
      }
      if(name==='编辑游记'){
        this.draft=await api.get(this.root+'/travelogues/'+this.params.draftId)
        Object.assign(values,this.draft)
      }
      if(name==='新增费用'||name==='更正费用'){
        const overview=await api.get(this.root+'/expenses')
        options.type=choices(overview.types.filter(t=>overview.writableTypes.includes(t.value)))
        options.category=choices(overview.categories)
        options.visibility=choices(overview.visibilities)
        this.participants=overview.participants
        if(name==='更正费用'){
          const entry=overview.entries.find(row=>row.id===this.params.expenseId)
          if(!entry)throw Error('费用已变更，请返回刷新')
          this.history=await api.get(this.root+'/expenses/'+entry.id+'/history')
          Object.assign(values,entry)
          this.shares=entry.shares.map(s=>s.memberId)
          this.participants=this.participants.map(p=>({...p,checked:this.shares.includes(p.memberId)}))
          this.currency=entry.currency
        }
      }
      if(name==='智能规划'){
        const choicesForTrip=await api.get(this.root+'/planning/choices')
        options.pace=choices(choicesForTrip.paces)
        try{this.plan=await api.get(this.root+'/planning/request')}
        catch(e){if(e.code!=='PLANNING_NOT_FOUND' && e.status!==404)throw e}
        this.tags=this.plan?.preferences.tags || []
        this.setData({tagOptions:choicesForTrip.tags.map(t=>({...t,checked:this.tags.includes(t.value)}))})
        if(this.plan) Object.assign(values,this.plan.preferences,{partySize:this.plan.partySize,budgetAmount:this.plan.budgetAmount})
      }
      if(name==='检索预订参考') Object.assign(values,{destination:this.trip.destinations[0]?.name,startDate:this.day.date,endDate:this.trip.endDate})
    }
    if(name==='旅行偏好'){
      const [preferences,paces]=await Promise.all([api.get('recommendations/preferences'),api.get('recommendations/preferences/choices')])
      Object.assign(values,preferences,{destinationTypes:preferences.destinationTypes.join('，'),interests:preferences.interests.join('，')})
      options.pace=[['','不限'],...choices(paces)]
    }
    const fields=schema.map(([key,label,type,initial])=>{
      const list=options[key] || (Array.isArray(type)?type:null)
      const value=values[key] ?? initial ?? list?.[0]?.[0] ?? ''
      return {key,label,type:list?'picker':type || 'text',choices:list || [],value,
        labels:list?list.map(x=>x[1]):[],selected:list?Math.max(0,list.findIndex(x=>x[0]===value)):0}
    })
    return {account,history:this.history||[],readOnly:account&&!api.secure,fields,submit,shared:fields.some(f=>f.key==='visibility' && f.value==='SHARED'),avatar:avatar(this.avatarPath),participants:this.participants || []}
  },
  change(e){
    const i=e.currentTarget.dataset.i
    const field=this.data.fields[i]
    const value=e.detail.value
    this.command=null
    if(field.type==='password'){this[field.key]=value;return}
    this.setData({['fields['+i+'].value']:field.choices.length?field.choices[value][0]:value,
      ['fields['+i+'].selected']:field.choices.length?Number(value):0,
      ...(field.key==='visibility'?{shared:field.choices[value][0]==='SHARED'}:{})})
  },
  tagsChanged(e){
    this.tags=e.detail.value
    this.setData({tagOptions:this.data.tagOptions.map(t=>({...t,checked:this.tags.includes(t.value)}))})
  },
  members(e){this.command=null;this.shares=e.detail.value},
  avatar(){
    wx.chooseMedia({count:1,mediaType:['image'],sizeType:['compressed'],success:r=>{
      this.photo=r.tempFiles[0].tempFilePath
      this.setData({avatar:this.photo})
    }})
  },
  add(){
    const fields=this.data.fields
    this.command=null
    this.setData({fields:fields.concat({key:'destinationNew'+(this.nextId=(this.nextId||0)+1),label:'目的地',value:'',type:'text',choices:[]})})
  },
  removeDestination(e){
    this.command=null
    this.setData({fields:this.data.fields.filter((_,i)=>i!==Number(e.currentTarget.dataset.i))})
  },
  submit(){
    return this.run(async()=>{
      const {name,fields}=this.data
      const data={}
      for(const f of fields)data[f.key]=f.type==='password'?this[f.key]:typeof f.value==='string'?f.value.trim():f.value
      if(this.data.readOnly)return toast('当前服务器仅支持匿名浏览')
      if(this.data.account){
        if(Object.values(data).some(v=>!v))return toast('请填写完整')
        if(data.confirm && data.confirm!==(data.password || data.newPassword))return toast('两次密码不一致')
        delete data.confirm
        if(name==='登录'){
          await api.login(data.email,data.password)
          return go('返回')
        }
        const endpoint={'注册':'register','设置新密码':'reset-password','验证邮箱':'verify-email','找回密码':'request-password-reset'}[name]
        if(data.token){
          const input=data.token.trim()
          const link=input.match(/^https?:\/\/[^\s/?#@]+(?:\/[^\s/?#]+)*\/(verify-email|reset-password)\?token=([A-Za-z0-9_-]+)$/i)
          if(link&&link[1]===endpoint)data.token=link[2]
          else if(/^[A-Za-z0-9_-]+$/.test(input))data.token=input
          else return toast('请检查邮件链接是否完整、用途是否正确')
        }
        await api.post('identity/'+endpoint,data)
        if(name==='注册'||name==='找回密码'){
          return go(name==='注册'?'验证邮箱':'设置新密码',{},true)
        }
        toast(name==='验证邮箱'?'邮箱已验证，请登录':'密码已更新，请登录')
        return go('返回')
      }
      api.current()
      this.command=this.command || api.commandId()
      const commandId=this.command
      const trip=this.trip
      const root=this.root
      const command=payload=>({commandId,expectedVersion:trip.version,payload})
      if(name==='行程概览'){
        if(!data.title || !data.startDate || data.endDate<data.startDate)return toast('请检查行程标题与日期')
        await api.post(root,command(data))
      }else if(name==='日程安排'){
        if(!data.title)return toast('请输入安排标题')
        for(const key of ['startTime','endTime','estimatedCost'])if(data[key]==='')data[key]=null
        await api.post(root+'/items'+(this.params.itemId?'/'+this.params.itemId:''),command(data))
      }else if(name==='行程目的地'){
        if(!fields.length||fields.some(f=>!data[f.key]))return toast('请填写目的地')
        const destinations=fields.map(f=>{
          const old=trip.destinations[Number(f.key.slice('destination'.length))]
          return {id:old?.id||null,name:data[f.key],countryCode:old?.countryCode||null,timeZone:old?.timeZone||trip.timeZone}
        })
        await api.put(root+'/destinations',command({destinations}))
      }else if(name==='编辑游记'){
        if(!data.title||!data.content)return toast('请填写标题和正文')
        await api.post(root+'/travelogues/'+this.draft.id,{commandId,version:this.draft.version,...data})
      }else if(name==='旅行偏好'){
        const split=s=>[...new Set(s.split(/[,，]/).map(v=>v.trim()).filter(Boolean))]
        await api.put('recommendations/preferences',{destinationTypes:split(data.destinationTypes),interests:split(data.interests),
          pace:data.pace||null,budgetAmount:data.budgetAmount||null,budgetCurrency:data.budgetAmount?data.budgetCurrency.toUpperCase():null})
      }else if(name==='编辑资料'){
        data.avatar=this.photo?await api.readImage(this.photo):this.avatarPath
        if(!data.avatar || !data.username || !data.birthday)return toast('请设置头像、用户名和生日')
        await api.post('UserProFile/save',data)
      }else if(name==='创建行程'){
        const {title,startDate,endDate,timeZone,baseCurrency}=data
        const destinations=fields.filter(f=>f.key.startsWith('destination')).map(f=>({name:data[f.key],countryCode:null,timeZone}))
        if(!title || !startDate || endDate<startDate || destinations.some(d=>!d.name))return toast('请检查标题、日期和目的地')
        const result=await api.post('itineraries',{commandId,expectedVersion:0,payload:{title,startDate,endDate,timeZone,baseCurrency,destinations}})
        return wx.redirectTo({url:'/pages/itinerary/index?name='+encodeURIComponent('行程编辑')+'&tripId='+result.itineraryId})
      }else if(name==='申诉'||name==='举报内容'){
        const path=name==='申诉'?'governance/decisions/'+this.params.decision+'/appeals':'governance/reports'
        const body={commandId,reason:data.reason}
        if(name==='举报内容'){
          const target=['postId','commentId','publicId'].filter(key=>this.params[key])
          if(target.length!==1)return toast('请从要举报的内容进入')
          body[target[0]]=this.params[target[0]]
        }
        await api.post(path,body)
      }else if(name==='邀请成员'){
        await api.post(root+'/member-invitations',{commandId,...data})
      }else if(name==='新增费用'||name==='更正费用'){
        if(data.visibility==='SHARED' && !this.shares?.length)return toast('请选择参与分摊的成员')
        if(!(Number(data.amount)>0))return toast('请输入有效金额')
        const path=name==='更正费用'?'/expenses/'+this.params.expenseId+'/corrections':'/expenses'
        await api.post(root+path,{commandId,...data,currency:this.currency||trip.baseCurrency,participantMemberIds:data.visibility==='SHARED'?this.shares || []:[]})
      }else if(name==='手动添加参考'){
        if(data.referencePrice)data.currency=trip.baseCurrency
        else delete data.referencePrice
        await api.post(root+'/booking-references/manual',{commandId,expectedVersion:trip.version,dayId:this.day.id,reference:data})
      }else if(name==='检索预订参考'){
        const result=await api.get(root+'/booking-references/search',{dayId:this.day.id,...data})
        return this.setData({results:result.items,manualRequired:result.status==='MANUAL_REQUIRED',cached:result.status==='CACHED',stale:result.stale})
      }else if(name==='智能规划'){
        if(!this.tags.length)return toast('请至少选择一项旅行偏好')
        const draft={startDate:trip.startDate,endDate:trip.endDate,budgetAmount:data.budgetAmount,budgetCurrency:trip.baseCurrency,
          partySize:Number(data.partySize),preferences:{pace:data.pace,tags:this.tags,notes:data.notes},
          destinations:trip.destinations.map(({name,countryCode,timeZone})=>({name,countryCode,timeZone}))}
        this.plan=await api.put(root+'/planning/request',{requestId:this.plan?.id || null,expectedVersion:this.plan?.version || 0,draft})
        const proposal=await api.post(root+'/planning/generate',{expectedVersion:this.plan.version})
        return go('规划对比',{tripId:trip.id,proposalId:proposal.id})
      }
      go('返回')
    })
  },
  manualBooking(){
    go('手动添加参考',{tripId:this.trip.id,day:this.params.day || 0},true)
  },
  confirmBooking(e){
    return this.run(async()=>{
      const item=this.data.results[e.currentTarget.dataset.i]
      await api.post(this.root+'/booking-references/confirm',{commandId:api.commandId(),expectedVersion:this.trip.version,dayId:this.day.id,candidateToken:item.candidateToken})
      go('返回')
    })
  }
})
