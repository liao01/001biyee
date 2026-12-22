const {page,go} = require('../../lib/page')
const api = require('../../lib/http')
page('map',{
  data:{term:'',places:[]},
  async load() {
    api.current()
    const keyword=this.data.term.trim()
    const rows=await api.get(keyword?'location/searchLocation':'location/findLocationAll',keyword?{keyword}:{})
    const places=rows.map((r,i)=>Object.assign({},r,{markerId:i+1,image:api.media(r.imageUrlList?.[0] || r.imageUrls?.split(',')[0])}))
    const markers=places.filter(p=>p.longitude!=null && p.latitude!=null).map(p=>({
      id:p.markerId,longitude:Number(p.longitude),latitude:Number(p.latitude),title:p.name,
      width:28,height:28,callout:{content:p.name,display:'ALWAYS',padding:5,borderRadius:6}
    }))
    return {places,markers,center:markers[0] || null}
  },
  input(e){this.setData({term:e.detail.value})},
  pick(e){
    const place=this.data.places.find(p=>p.markerId===Number(e.detail.markerId || e.currentTarget.dataset.marker))
    if(place) go('搜索',{keyword:place.name})
  }
})
