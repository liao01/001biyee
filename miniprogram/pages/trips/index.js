const {page} = require('../../lib/page')
const api = require('../../lib/http')
page('trips',{
  data:{filters:['全部行程','我创建的','协作行程'],selected:0},
  async load(){
    api.current()
    const selected=this.data.selected
    const [mine,shared]=await Promise.all([
      selected===2?null:api.get('itineraries',{limit:50}),
      selected===1?null:api.get('itineraries/shared',{limit:50})
    ])
    return {trips:(mine?.items || []).concat(shared?.items || [])}
  },
  select(e){this.setData({selected:Number(e.currentTarget.dataset.i)});return this.onShow()}
})
