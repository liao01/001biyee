const {page,go,toast} = require('../../lib/page')
const api = require('../../lib/http')
page('publish',{
  data:{images:[],title:'',body:'',category:''},
  async load() {
    api.current()
    const options=await api.get('post/categories')
    return {options,category:options.find(c=>c.code===this.data.code)?.name || '选择分类'}
  },
  choose(e) {
    const item=this.data.options[e.detail.value]
    this.command=null
    this.setData({category:item.name,code:item.code})
  },
  edit(e){this.command=null;this.setData({[e.currentTarget.dataset.field]:e.detail.value})},
  add(){
    wx.chooseMedia({count:9-this.data.images.length,mediaType:['image'],sizeType:['compressed'],success:r=>{
      this.command=null
      this.setData({images:this.data.images.concat(r.tempFiles.map(f=>f.tempFilePath))})
    }})
  },
  remove(e){this.command=null;this.setData({images:this.data.images.filter((_,i)=>i!==e.currentTarget.dataset.index)})},
  preview(){this.setData({preview:!this.data.preview})},
  submit(){
    return this.run(async()=>{
      const {title,body,code,images}=this.data
      if (!title.trim() || !body.trim() || !code || !images.length) return toast('请补充标题、正文、分类和图片')
      this.command=this.command || api.commandId()
      const payload={title:title.trim(),content:body.trim(),categoryCode:code,commandId:this.command,
        images:await Promise.all(images.map(async(file,i)=>({imageUrl:await api.readImage(file),seq:i+1})))}
      const result=await api.post('post/post-save',payload)
      this.command=null
      this.setData({title:'',body:'',images:[],preview:false})
      toast(result.pendingReview?'已提交审核':result.publiclyVisible?'已发布':'已提交')
    })
  }
})
