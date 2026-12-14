<template>
  <section class="governance">
    <header>
      <h1>举报与申诉</h1>
      <select v-model="closed" aria-label="办理状态" :disabled="saving" @change="load(0)">
        <option :value="false">待处理</option>
        <option :value="true">已结案</option>
      </select>
      <a-button :disabled="saving" :loading="loading" @click="load(0)">刷新</a-button>
    </header>
    <p>申诉须由其他管理员复核。撤销限制或删除时会重新核实当前版本并恢复公开；限制或删除一条举报时，同一内容其他待处理的举报会按同一结果结案。</p>
    <a-alert v-if="error" :message="error" type="error" show-icon />
    <p v-if="loading" role="status">正在加载…</p>
    <div v-else class="columns">
      <aside>
        <p v-if="!rows.length">本页暂无记录</p>
        <button class="item" v-for="row in rows" :key="row.id" :aria-pressed="selected?.id===row.id"
                :disabled="saving" @click="select(row)">
          <small>{{ row.appeal ? '申诉复核' : '举报' }} · {{ row.type }}</small>
          <strong>{{ row.title || '未命名内容' }}</strong>
          <time>{{ date(row.at) }}</time>
        </button>
        <footer>
          <a-button :disabled="!page || saving" @click="load(page-1)">上一页</a-button>
          <a-button :disabled="rows.length<30 || saving" @click="load(page+1)">下一页</a-button>
        </footer>
      </aside>
      <article v-if="evidence">
        <h2>{{ selected.title || '未命名内容' }}</h2>
        <h3>{{ selected.appeal ? '申诉理由' : '举报理由' }}</h3>
        <p>{{ evidence.requestReason }}</p>
        <h3>原始证据 · {{ evidence.risk }}</h3>
        <p>{{ evidence.riskReason }} {{ evidence.riskEvidence }}</p>
        <p class="text">{{ evidence.content }}</p>
        <p v-if="loadingImages" role="status">正在读取附件…</p>
        <template v-for="attachment in images" :key="attachment.index">
          <p v-if="attachment.error" role="alert">附件 {{ attachment.index+1 }} 不可用，请重新核实后再处置。</p>
          <img v-else :src="attachment.url" :alt="'证据图片 '+(attachment.index+1)">
        </template>
        <h3>审核与复核时间线</h3>
        <ol>
          <li v-for="(event,index) in evidence.timeline" :key="index">
            <time>{{ date(event.at) }}</time> · {{ event.actor }} · {{ event.action }}
            <p>{{ event.reason }}</p>
            <small>{{ event.commandId }}</small>
          </li>
        </ol>
        <form v-if="evidence.options.length" @submit.prevent="submit">
          <label>结论
            <select v-model="outcome" required :disabled="saving">
              <option value="">请选择</option>
              <option v-for="option in evidence.options" :key="option.code" :value="option.code">{{ option.label }}</option>
            </select>
          </label>
          <label>处理说明（相关会员可见，请勿填写举报人身份）
            <textarea v-model.trim="reason" rows="3" required maxlength="500" :disabled="saving" />
          </label>
          <a-button type="primary" html-type="submit" :loading="saving" :disabled="!outcome || !reason || loadingImages">确认结案</a-button>
        </form>
        <p v-else>{{ closed ? '已结案' : '当前管理员不可处理，请由其他管理员复核或刷新列表。' }}</p>
      </article>
      <p v-else-if="reading" role="status">正在加载证据…</p>
      <p v-else-if="rows.length">请选择记录查看证据和时间线。</p>
    </div>
  </section>
</template>
<script setup>
import { ref, onMounted, onBeforeUnmount } from 'vue'
import axios from 'axios'
import { BASE_URL } from '../../utils/baseUrl.js'
import { createGovernanceClient } from '../../utils/governance.js'
import { createAttachmentLoader } from '../../utils/moderationAttachments.js'

const root=BASE_URL+'/lyw/admin/governance'
const client=createGovernanceClient(axios,root+'/requests')
const loader=createAttachmentLoader(axios,root,URL,'requests')
const rows=ref([]), page=ref(0), closed=ref(false), loading=ref(false), reading=ref(false)
const selected=ref(null), images=ref([]), evidence=ref(null), loadingImages=ref(false)
const outcome=ref(''), reason=ref(''), saving=ref(false), error=ref('')
const date=value=>new Date(value).toLocaleString('zh-CN')
let sequence=0
function clear() {
  client.clear()
  loader.clear()
  images.value=[]
  evidence.value=null
  selected.value=null
  reading.value=false
  loadingImages.value=false
  outcome.value=''
  reason.value=''
  error.value=''
}
function describe(e) {
  return e.response?.status===409 ? '内容或处置状态已变化，请刷新后核实。'
    : [401,403].includes(e.response?.status) ? '当前登录已失效，请重新登录。' : '请求失败，请重试。'
}
async function load(index) {
  clear()
  const current=++sequence
  loading.value=true
  rows.value=[]
  try {
    const {data}=await axios.get(root+'/requests',{params:{page:index,closed:closed.value}})
    if (!data?.success || !Array.isArray(data.content)) throw new Error()
    if (current===sequence) { rows.value=data.content; page.value=index }
  } catch (e) { if (current===sequence) error.value=describe(e) }
  finally { if (current===sequence) loading.value=false }
}
async function select(row) {
  clear()
  selected.value=row
  reading.value=true
  const current=++sequence
  try {
    const detail=await client.read(row.id)
    if (!detail || current!==sequence) return
    evidence.value=detail
    loadingImages.value=true
    const result=await loader.load(row.id,detail.imageCount)
    if (result && current===sequence) images.value=result
  } catch (e) { if (current===sequence) error.value=describe(e) }
  finally { if (current===sequence) { reading.value=false; loadingImages.value=false } }
}
async function submit() {
  if (!outcome.value || !reason.value || saving.value || loadingImages.value) return
  const current=sequence
  saving.value=true
  try {
    await client.resolve(selected.value.id,outcome.value,reason.value)
    if (current===sequence) await load(page.value)
  } catch (e) { if (current===sequence) error.value=describe(e) }
  finally { saving.value=false }
}
onMounted(()=>load(0))
onBeforeUnmount(()=>{ sequence++; clear() })
</script>
<style scoped>
.governance { padding: 24px; overflow-wrap: anywhere; }
header, footer { display:flex; align-items:center; gap:12px; margin-bottom:16px; }
h1 { margin:0 auto 0 0; font-size:24px; }
.columns { display:grid; grid-template-columns:minmax(220px,300px) minmax(0,1fr); gap:24px; }
article, aside { background:white; padding:16px; border:1px solid #e6e6e6; border-radius:10px; }
.item { display:grid; gap:6px; width:100%; text-align:left; padding:12px; background:white; border:1px solid transparent; border-radius:8px; cursor:pointer; }
.item[aria-pressed=true] { background:#fff1f0; border-color:#ff7875; }
footer, h3 { margin-top:18px; }
time, small { color:#595959; }
li { margin-bottom:16px; }
li p { margin:4px 0; }
.text { white-space:pre-wrap; padding:12px; background:#f6f8fa; }
label, textarea, form select { display:block; width:100%; margin:8px 0 12px; }
select,textarea { border:1px solid #aaa; border-radius:5px; padding:6px; }
img { max-width:min(300px,100%); max-height:280px; }
@media(max-width:760px){.columns {grid-template-columns:1fr} aside {max-height:270px; overflow:auto} header {flex-wrap:wrap}}
</style>
