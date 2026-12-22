const {page,go} = require('../../lib/page')
const api = require('../../lib/http')
const {preview,profile,avatar} = require('../../lib/posts')
page('me',{
  data:{favorites:false,menu:[['compass','旅行灵感'],['bookmark','我的收藏'],['clock','浏览历史'],['file-text','发布历史'],['sparkles','旅行助手'],['chart-no-axes-column','粉丝数据'],['bell','通知'],['shield-check','举报与申诉']]},
  onLoad(params){this.author=params.author},
  async load(){
    if(!this.author && !api.signedIn()) return {guest:true}
    const me=api.current()
    const userId=this.author || me.id
    const other=String(userId)!==String(me.id)
    const [user,followers,likes,posts,followed]=await Promise.all([
      profile(userId),api.get('userfollow/byUserIds',{userId}),api.get('userAction/User-Like-Count',{userId}),
      other?api.post(this.data.favorites?'post/post-list-Favorite-Posts':'post/post-UserPostQuery',{userid:userId}):[],
      other?api.post('userfollow/find-user-follow',{followId:userId}):false
    ])
    const photo=user.avatar||await api.get('UserProFile/findAvatarUser',{id:userId})
    return {guest:false,other,followers,likes,followed,posts:posts.map(preview),
      avatar:avatar(photo),name:user.username || (other?posts[0]?.membername:me.name) || '旅分享用户',bio:user.bio || ''}
  },
  switchPosts(e){
    this.setData({favorites:!!e.currentTarget.dataset.favorites})
    return this.onShow()
  },
  follow(){return this.run(async()=>{
    await api.post('userfollow/'+(this.data.followed?'unfollow-user-follow':'save-user-follow'),{followId:this.author})
    await this.onShow()
  })},
  back(){go('返回')}
})
