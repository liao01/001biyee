const {page,go,toast} = require('../../lib/page')
const api = require('../../lib/http')
const {preview,detail,avatar} = require('../../lib/posts')
const menus = {
  通知:[['users','协作邀请','协作通知'],['shield-check','举报与申诉','举报与申诉']],
  账号设置:[['user','编辑资料','编辑资料'],['lock','重置密码','找回密码'],['shield','举报与申诉','举报与申诉']]
}
page('',{
  data:{items:[],draft:'',messages:[]},
  onLoad(p){
    this.memoryId=Date.now()
    this.setData({term:decodeURIComponent(p.keyword || ''),menu:menus[this.data.name] || []})
  },
  async load(){
    const {name,term}=this.data
    const postId=this.params.postId
    if(name==='搜索'){
      const kinds=api.secure?(this.data.kinds || await api.get('discovery/types')):[]
      this.release()
      if(this.data.kind){
        const result=await this.discover()
        return {kinds,...result}
      }
      const keyword=term.trim()
      if(api.signedIn())return {kinds,publicOnly:false,items:keyword?(await api.get('post/post-search',{keyword})).map(preview):[]}
      const rows=keyword?await api.get('post/post-findAll',{}):[]
      return {kinds,publicOnly:true,items:rows.map(preview).filter(p=>[p.title,p.city,p.body].some(s=>s?.toLowerCase().includes(keyword.toLowerCase())))}
    }
    if(name!=='评论' && name!=='分享帖子') api.current()
    if(name==='旅行灵感'){
      const [kinds,result]=await Promise.all([api.get('discovery/types'),api.get('recommendations')])
      return {kinds,results:result.items.map(item=>({...item,reason:item.reasons.join(' · ')})),notice:result.budgetNotice}
    }
    if(name==='评论'){
      const comments=await api.get('comment/findall-comment',{postId})
      return {people:comments.map(c=>({commentId:c.id,mine:api.signedIn() && String(c.userId)===String(api.current().id),avatar:avatar(c.avatar),name:c.membername,body:c.commentContent,id:c.userId}))}
    }
    if(name==='分享帖子')return {post:await detail(postId)}
    if(name==='我的收藏')return {items:(await api.get('userAction/favorite')).map(preview)}
    if(name==='浏览历史')return {items:(await api.get('postview/find')).map(preview)}
    if(name==='发布历史')return {items:(await api.get('post/post-User-search',{page:1,size:100})).page.map(preview)}
    if(name==='举报与申诉')return {notices:await api.get('governance/notices',{page:0})}
    if(name==='通知')return {notifications:(await api.get('itinerary-collaboration-notifications')).items}
    if(name==='粉丝数据'){
      const stats=await api.get('userfollow/query-statistic')
      const values=stats.getUserFollowTrendLast30Days || []
      const peak=Math.max(1,...values.map(v=>v.num))
      return {stats,bars:values.map(v=>v.num*18/peak)}
    }
    if(name==='关注列表'){
      const rows=await api.get('userfollow/query-ByUserIdList',{page:1,size:100})
      return {people:rows.page.map(p=>({name:p.username,id:p.followId,avatar:avatar(),body:p.createTime}))}
    }
  },
  release(){
    const cursor=this.cursor
    this.cursor=null
    if(cursor)return api.request('DELETE','discovery/cursor',{cursor}).catch(()=>{})
  },
  onHide(){this.version++;this.release()},
  onUnload(){this.onHide()},
  chooseKind(e){
    this.setData({kind:e.currentTarget.dataset.code,results:[]})
    return this.onShow()
  },
  async discover(cursor){
    const version=this.version
    let result
    try{
      result=await api.get('discovery',{type:this.data.kind,keyword:this.data.term.trim(),limit:20,...(cursor?{cursor}:{})})
    }catch(error){
      if(version!==this.version)return
      if(error.status!==503)throw error
      this.release()
      return {results:[],hasNext:false,searchUnavailable:true}
    }
    if(version!==this.version){
      if(result.nextCursor)await api.request('DELETE','discovery/cursor',{cursor:result.nextCursor})
      return
    }
    this.cursor=result.nextCursor
    return {results:cursor?this.data.results.concat(result.items):result.items,hasNext:!!this.cursor,searchUnavailable:false}
  },
  next(){return this.run(async()=>{
    if(!this.cursor)return this.onShow()
    const page=await this.discover(this.cursor)
    if(page)this.setData(page)
  })},
  visit(e){
    const item=this.data.results[e.currentTarget.dataset.i]
    const kind=this.data.kinds.find(k=>k.code===(this.data.kind||item.type))
    if(kind?.opensPost)go('post',{postId:item.id})
    else if(kind)go('公开行程',{publicId:item.id.slice(0,36)})
  },
  read(e){return this.run(async()=>{
    const row=this.data.notifications[e.currentTarget.dataset.i]
    if(row.readAt)return
    await api.post('itinerary-collaboration-notifications/'+row.id+'/read',{})
    await this.onShow()
  })},
  reportComment(e){go('举报内容',{commentId:e.currentTarget.dataset.id})},
  editComment(e){
    const item=this.data.people[e.currentTarget.dataset.i]
    this.command=null
    this.setData({editing:item.commentId,draft:item.body})
  },
  cancelEdit(){this.command=null;this.setData({editing:'',draft:''})},
  removeComment(e){
    const id=e.currentTarget.dataset.id
    wx.showModal({title:'删除这条评论？',content:'删除后无法恢复',success:({confirm})=>{
      if(confirm)return this.run(async()=>{
        api.current()
        await api.post('comment/del-comment',{id})
        if(this.data.editing===id)this.cancelEdit()
        await this.onShow()
      })
    }})
  },
  input(e){this.setData({term:e.detail.value})},
  draft(e){this.command=null;this.setData({draft:e.detail.value})},
  send(){
    return this.run(async()=>{
      const content=this.data.draft.trim()
      if(!content) return toast('请先输入内容')
      api.current()
      if(this.data.name==='评论'){
        this.command=this.command || api.commandId()
        const id=this.data.editing
        const result=await api.post(id?'comment/update-comment':'comment/save-comment',{...(id?{id}:{postId:this.params.postId}),content,commandId:this.command})
        this.setData({editing:''})
        this.command=null
        toast(result?.pendingReview?'已提交审核':'评论已提交')
        await this.onShow()
      } else {
        const answer=await api.request('POST','xiaozhi/chat',{memoryId:this.memoryId,message:content},true)
        this.setData({messages:this.data.messages.concat({question:content,answer})})
      }
      if(this.data.draft.trim()===content)this.setData({draft:''})
    })
  },
  logout(){return this.run(async()=>{
    try{await api.logout()}finally{go('me')}
  })},
  appeal(e){go('申诉',{decision:e.currentTarget.dataset.decision})},
  onShareAppMessage(){
    return this.data.post?{title:this.data.post.title,path:'/pages/post/index?postId='+this.params.postId}:{title:'旅分享',path:'/pages/home/index'}
  }
})
