const {page} = require('../../lib/page')
const api = require('../../lib/http')
const {preview,interact} = require('../../lib/posts')
page('home',{
  data:{filter:'推荐',columns:[[],[]]},
  async load() {
    const filters = [{name:'推荐'},{name:'最新'}].concat(await api.get('post/categories'))
    const selected = filters.find(f=>f.name===this.data.filter) || filters[0]
    const query = selected.code?{categoryCode:selected.code}:selected===filters[1]?{view:'LATEST'}:{}
    const items = (await api.get('post/post-findAll',query)).map(preview)
    return {filters,filter:selected.name,columns:[items.filter((_,i)=>i%2===0),items.filter((_,i)=>i%2===1)]}
  },
  select(e) {
    this.setData({filter:e.currentTarget.dataset.name})
    return this.onShow()
  },
  like(e) {
    return this.run(async()=>{
      const postId = String(e.currentTarget.dataset.id)
      api.current()
      const state = await api.get('post/detail/viewer-state',{postId})
      const result = await interact(postId,'like',!state.liked)
      const columns = this.data.columns.map(col=>col.map(p=>p.id===postId?Object.assign({},p,result):p))
      this.setData({columns})
    })
  }
})
