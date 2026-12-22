const api = require('./http')
const avatar = src=>api.media(src) || '/assets/icons/user.svg'
function preview(item) {
  const images = (item.imageUrls || '').split(',').filter(Boolean).map(api.media)
  return {
    id:String(item.postId),title:item.postTitle,body:item.postContent,
    author:item.membername || item.memberName || item.postMembername || '',
    authorId:item.userId,avatar:avatar(item.avatar),city:item.categoryName,
    cover:images[0],images
  }
}
async function detail(id) {
  const data = await api.get('post/detail',{postId:id})
  const state = api.signedIn()?await api.get('post/detail/viewer-state',{postId:id}):{}
  const images = data.images.map(api.media)
  return {
    id, title:data.post.title,body:data.post.description,place:data.post.categoryName,
    author:data.author.name,authorId:data.author.id,avatar:avatar(data.author.avatar),
    images,cover:images[0],likes:data.interactionCounts.like,favorites:data.interactionCounts.favorite,
    comments:data.comments.length,liked:state.liked,saved:state.favorited,followed:state.followed,self:state.selfAuthor
  }
}
async function interact(id,kind,active) {
  api.current()
  const result = await api.post('post/detail/'+kind,{postId:id,active})
  if (kind==='like') return {liked:result.active,likes:result.count}
  if (kind==='favorite') return {saved:result.active,favorites:result.count}
  return {followed:result.followed}
}
async function profile(userId) {
  const rows = await api.get('UserProFile/findAllUser',{userId})
  return rows[0] || {}
}
module.exports = {preview,detail,interact,avatar,profile}
