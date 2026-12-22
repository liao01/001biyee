const {page,go} = require('../../lib/page')
const api = require('../../lib/http')
const {detail,interact} = require('../../lib/posts')
page('', {
  async load() {
    const post = await detail(this.params.postId)
    if (api.signedIn() && !this.recorded) {
      this.recorded = true
      api.post('postview/save',{postId:post.id}).catch(()=>{this.recorded=false})
    }
    return {post,gallery:post.images,current:this.data.current || 0}
  },
  change(e) { this.setData({current:e.detail.current}) },
  update(kind,field) {
    return this.run(async()=>{
      const post = this.data.post
      const patch = await interact(post.id,kind,!post[field])
      this.setData({post:Object.assign({},post,patch)})
    })
  },
  like(){return this.update('like','liked')},
  save(){return this.update('favorite','saved')},
  follow(){return this.update('follow','followed')},
  remove(){
    wx.showModal({title:'删除自己的帖子？',content:'删除后无法恢复。',success:r=>{
      if(r.confirm)return this.run(async()=>{
        api.current()
        await api.post('post/post-del',{postId:this.params.postId})
        go('返回')
      })
    }})
  },
  comments(){go('评论',{postId:this.params.postId})},
  preview(){wx.previewImage({urls:this.data.gallery,current:this.data.gallery[this.data.current]})},
  onShareAppMessage(){return {title:this.data.post?.title || '旅分享',path:'/pages/post/index?postId='+this.params.postId}}
})
