const {page,go,toast} = require('../../lib/page')
const api = require('../../lib/http')
const roles=require('../../data/forms').邀请成员[2][2]
const tools=[
  ['map','每日地图'],['sparkles','智能规划'],['users','成员协作'],['wallet','旅行费用'],
  ['tickets','预订参考'],['circle-check','行程执行'],['book-open','生成游记'],['share-2','分享行程']
]
page('',{
  data:{tools,day:0,search:'',roleLabels:roles.map(r=>r[1])},
  onLoad(p){
    this.root='itineraries/'+p.tripId
    this.setData({day:Number(p.day || 0)})
  },
  async load(){
    const {name,day}=this.data
    const root=this.root
    if(name==='公开行程')return {trip:(await api.get('public-itineraries/'+this.params.publicId)).plan}
    api.current()
    if(name==='协作通知')return {invitations:await api.get('itinerary-member-invitations/pending')}
    const trip=await api.get(root)
    const current=trip.days[day] || trip.days[0]
    const extra={}
    if(name==='每日地图'){
      const map=await api.get(root+'/days/'+current.id+'/map')
      extra.legs=map.legs||[]
      extra.markers=map.stops.filter(s=>s.placeReference).map((s,i)=>({id:i+1,latitude:Number(s.placeReference.latitude),longitude:Number(s.placeReference.longitude),title:s.title,callout:{content:s.title,display:'ALWAYS'}}))
    }
    if(name==='成员协作'){
      extra.members=await api.get(root+'/members')
      extra.owner=extra.members.some(m=>m.owner&&String(m.memberId)===String(api.current().id))
    }
    if(name==='规划记录')extra.proposals=await api.get(root+'/planning/proposals')
    if(name==='旅行费用'||name==='费用分摊'){
      const overview=await api.get(root+'/expenses')
      const labels=rows=>Object.fromEntries(rows.map(t=>[t.value,t.label]))
      const people=Object.fromEntries(overview.participants.map(p=>[p.memberId,p.displayName]))
      extra.expenses=overview
      extra.categories=labels(overview.categories)
      extra.types=labels(overview.types)
      extra.people=people
    }
    if(name==='预订参考')extra.bookings=await api.get(root+'/booking-references')
    if(name==='行程执行'||name==='生成游记'){
      const completed=trip.status==='COMPLETED'
      const records=await api.get(root+(completed?'/execution-comparison':'/execution-overview'))
      extra.completed=completed
      extra.overview=completed?null:records
      extra.visits=completed?records.actual:records.visits
      extra.stops=current.items.map(s=>({...s,visited:extra.visits.some(v=>v.plannedItemId===s.id)}))
      if(name==='生成游记'){
        extra.drafts=await api.get(root+'/travelogues')
        extra.categories=await api.get('post/categories')
      }
    }
    if(name==='分享行程')extra.publication=await api.get(root+'/publication')
    if(name==='规划对比')extra.proposal=await api.get(root+'/planning/proposals/'+this.params.proposalId)
    return {trip,current,...extra}
  },
  change(e){this.setData({day:Number(e.currentTarget.dataset.day)});return this.onShow()},
  action(e){
    const to=e.currentTarget.dataset.to
    if(to==='公开行程')return go(to,{publicId:this.data.publication.publicId})
    const {item,draft,expense,proposal}=e.currentTarget.dataset
    const params={tripId:this.params.tripId,day:this.data.day}
    if(item)params.itemId=item
    if(draft)params.draftId=draft
    if(expense)params.expenseId=expense
    if(proposal)params.proposalId=proposal
    go(to,params)
  },
  async changeAndReload(method,path,data){
    const key=JSON.stringify([method,path,{...data,commandId:null}])
    if(this.retryKey!==key){
      this.retryKey=key
      this.retryCommand=data.commandId||api.commandId()
    }
    await api.request(method,path,{...data,commandId:this.retryCommand})
    this.retryKey=null
    await this.onShow()
  },
  confirm(title,content,work){
    wx.showModal({title,content,success:r=>{if(r.confirm)return this.run(work)}})
  },
  transition(e){
    const toStatus=this.data.trip.allowedTransitions[e.detail.value]
    this.confirm('确认改变行程状态？',this.data.trip.title+' → '+toStatus,()=>
      this.changeAndReload('POST',this.root+'/status-transitions',this.command({toStatus})))
  },
  up(e){return this.run(async()=>{
    const i=Number(e.currentTarget.dataset.i)
    const day=this.data.current
    const itemIds=day.items.map(row=>row.id)
    if(i<1||i>=itemIds.length)return
    itemIds.splice(i-1,0,itemIds.splice(i,1)[0])
    await this.changeAndReload('PUT',this.root+'/days/'+day.id+'/item-order',this.command({itemIds}))
  })},
  remove(e){
    const {i,place}=e.currentTarget.dataset
    const item=this.data.current.items[i]
    const path=this.root+'/items/'+item.id+(place?'/place':'')
    const data=place?{expectedVersion:this.data.trip.version}:this.command({})
    this.confirm(place?'解除地点绑定？':'删除日程安排？',item.title,()=>this.changeAndReload('DELETE',path,data))
  },
  manage(e){
    const {i,action}=e.currentTarget.dataset
    const member=this.data.members[i]
    if(!this.data.owner||member.owner)return
    const path=this.root+'/members/'+member.memberId
    if(action==='transfer')return this.confirm('转让行程负责人？','转让给 '+member.displayName+' 后你将失去负责人权限。',()=>
      this.changeAndReload('POST',this.root+'/ownership-transfers',{expectedVersion:this.data.trip.version,memberId:member.memberId}))
    if(action==='remove')return this.confirm('移除行程成员？',member.displayName,()=>this.changeAndReload('DELETE',path,{}))
    const [role,label]=roles[e.detail.value]
    this.confirm('变更协作权限？',member.displayName+' → '+label,()=>this.changeAndReload('POST',path,{role}))
  },
  rejectPlan(){
    this.confirm('拒绝这份规划建议？','现有行程将保持不变。',async()=>{
      await api.post(this.root+'/planning/proposals/'+this.data.proposal.id+'/reject',{decisionId:api.commandId()})
      go('返回')
    })
  },
  reportPlan(){go('举报内容',{publicId:this.params.publicId})},
  copyPlan(){return this.run(async()=>{
    api.current()
    this.copyId=this.copyId||api.commandId()
    const result=await api.post('public-itineraries/'+this.params.publicId+'/copies',{commandId:this.copyId})
    go('行程编辑',{tripId:result.itineraryId})
  })},
  withdraw(){
    this.confirm('停止公开行程？','原公开链接将不再可用。',()=>
      this.changeAndReload('PUT',this.root+'/publication',this.command({published:false,labels:null})))
  },
  input(e){this.setData({search:e.detail.value})},
  find(){return this.run(async()=>{
    const keyword=this.data.search.trim()
    if(!keyword)return toast('请输入地点')
    this.setData({options:(await api.get('places/search',{keyword})).items})
  })},
  command(payload){
    return {commandId:api.commandId(),expectedVersion:this.data.trip.version,payload}
  },
  add(e){return this.run(async()=>{
    const place=this.data.options[e.currentTarget.dataset.i]
    const result=await api.post(this.root+'/items',this.command({dayId:this.data.current.id,title:place.name,placeName:place.name}))
    const {source,sourcePlaceId,name,address,administrativeAreaCode,longitude,latitude,coordinateSystem}=place
    try{
      await api.put(this.root+'/items/'+result.itemId+'/place',{commandId:api.commandId(),expectedVersion:result.version,
        place:{source,sourcePlaceId,name,address,administrativeAreaCode,longitude,latitude,coordinateSystem}})
      go('返回')
    }catch(_){
      wx.showModal({title:'地点已添加',content:'坐标绑定失败，请勿重复添加。',showCancel:false,success:()=>go('返回')})
    }
  })},
  invitation(e){return this.run(async()=>{
    const {id,choice}=e.currentTarget.dataset
    await api.post('itinerary-member-invitations/'+id+'/'+choice,{commandId:api.commandId()})
    await this.onShow()
  })},
  checkIn(e){return this.run(async()=>{
    const item=this.data.stops[e.currentTarget.dataset.i]
    if(item.visited||!this.data.overview?.inProgress)return
    await api.post(this.root+'/execution-records',{commandId:api.commandId(),plannedItemId:item.id,placeName:item.placeName || item.title,visitedAt:new Date().toISOString(),experience:''})
    await this.onShow()
  })},
  confirmPlan(){return this.run(async()=>{
    const {proposal,trip}=this.data
    if(proposal.comparedItineraryVersion!==trip.version)return toast('行程已变更，请重新生成')
    await api.post(this.root+'/planning/proposals/'+proposal.id+'/confirm',{decisionId:api.commandId(),commandId:api.commandId(),expectedItineraryVersion:trip.version,selectedOperationKeys:proposal.operations.map(op=>op.operationKey)})
    go('行程编辑',{tripId:trip.id})
  })},
  describe(e){
    this.descriptions=this.descriptions || {}
    this.descriptions[e.currentTarget.dataset.id]=e.detail.value.trim()
  },
  selected(e){this.selectedVisits=e.detail.value},
  generate(){return this.run(async()=>{
    if(!this.selectedVisits?.length)return toast('请选择要写入游记的到访记录')
    const selected=this.selectedVisits.map(visitId=>({visitId,publicDescription:this.descriptions?.[visitId]}))
    if(selected.some(v=>!v.publicDescription))return toast('请补充选中记录的公开描述')
    const key=JSON.stringify(selected)
    if(this.generationKey!==key){
      this.generationKey=key
      this.generationId=api.commandId()
    }
    this.setData({generating:true,commandState:''})
    await api.post(this.root+'/travelogues/generate',{commandId:this.generationId,selected})
    this.generationKey=null
    this.setData({generating:false})
    this.descriptions={}
    this.selectedVisits=[]
    await this.onShow()
  })},
  async generationStatus(e){
    const command=this.generationId
    if(!command||this.checking)return
    this.checking=true
    const path=this.root+'/travelogues/commands/'+command
    try{
      const status=e.currentTarget.dataset.cancel?await api.post(path+'/cancel',{}):await api.get(path)
      if(this.generationId!==command)return
      this.setData({commandState:status.state})
      if(status.draftId||e.currentTarget.dataset.cancel){
        this.generationKey=null
        this.setData({generating:false})
        await this.onShow()
      }
    }catch(err){toast(err.message)}
    finally{this.checking=false}
  },
  publishDraft(e){
    const draft=this.data.drafts[e.currentTarget.dataset.i]
    const category=this.data.categories[e.detail.value]
    wx.showModal({title:'确认发布游记？',content:draft.title+' · '+category.name,success:r=>{
      if(r.confirm)return this.run(async()=>{
        const res=await api.post(this.root+'/travelogues/'+draft.id+'/publish',{commandId:api.commandId(),version:draft.version,confirmed:true,category:category.code})
        toast(res.pendingReview?'已提交审核':'已提交')
        await this.onShow()
      })
    }})
  },
  publishPlan(){
    const {trip}=this.data
    const labels={title:trip.title,destinationNames:trip.destinations.map(d=>d.name),itemTitles:trip.days.reduce((a,d)=>a.concat(d.items.map(i=>i.title)),[])}
    wx.showModal({title:'确认公开行程？',content:'将公开下方列出的行程标题、日期、目的地和日程。',success:r=>{
      if(r.confirm)return this.run(async()=>{
        const res=await api.put(this.root+'/publication',this.command({published:true,labels}))
        toast(res.pendingReview?'已提交审核':'已提交')
        await this.onShow()
      })
    }})
  }
})
