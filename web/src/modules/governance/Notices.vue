<template>
  <main class="travel-page notices">
    <h1>举报与申诉</h1>
    <p>这里显示举报处理结果、与你相关的内容处置和申诉复核结果。删除决定撤销后可重新提交内容，原文不会自动恢复。</p>
    <p role="status" v-if="message">{{ message }}</p>
    <p v-if="loading" role="status">正在加载…</p>
    <p v-else-if="error" role="alert">加载失败，请重试。</p>
    <p v-else-if="!items.length">本页暂无通知</p>
    <article v-for="item in items" :key="item.commandId" class="travel-panel">
      <strong>{{ item.outcome }} · {{ item.title || '未命名内容' }}</strong>
      <p>{{ item.reason }}</p>
      <time>{{ date(item.at) }}</time>
      <p v-if="item.canAppeal">可在 {{ date(item.appealUntil) }} 前申诉一次</p>
      <ReportAction v-if="item.canAppeal" :decision="item.commandId" @submitted="submitted" />
    </article>
    <nav aria-label="通知分页">
      <button class="travel-secondary-button" :disabled="loading || !page" @click="load(page-1)">上一页</button>
      <button class="travel-secondary-button" :disabled="loading" @click="load(page)">刷新</button>
      <button class="travel-secondary-button" :disabled="loading || items.length < 30" @click="load(page+1)">下一页</button>
    </nav>
  </main>
</template>
<script setup>
import { ref, watch, onBeforeUnmount } from 'vue'
import axios from 'axios'
import { BASE_URL } from '../../utils/baseUrl.js'
import store from '../../store/index.js'
import ReportAction from './ReportAction.vue'

const items=ref([]), page=ref(0), loading=ref(false), error=ref(false), message=ref('')
const date = value => new Date(value).toLocaleString('zh-CN')
let sequence=0
async function load(index) {
  const current=++sequence
  loading.value=true
  items.value=[]
  error.value=false
  try {
    const { data }=await axios.get(BASE_URL + '/lyw/web/governance/notices',{params:{page:index}})
    if (!data?.success || !Array.isArray(data.content)) throw new Error()
    if (current===sequence) { items.value=data.content; page.value=index }
  } catch { if (current===sequence) error.value=true }
  finally { if (current===sequence) loading.value=false }
}
function submitted() { message.value='已提交申诉，将由另一位管理员复核。'; load(0) }
watch(()=>store.state.member?.id, id=>{
  sequence++
  items.value=[]
  message.value=''
  loading.value=false
  if (id) load(0)
},{immediate:true})
onBeforeUnmount(()=>sequence++)
</script>
<style scoped>
.notices { max-width: 760px; overflow-wrap: anywhere; }
article { margin: 16px 0; padding: 20px; }
time { font-size: 13px; color: #586674; }
nav { display: flex; gap: 12px; }
</style>
