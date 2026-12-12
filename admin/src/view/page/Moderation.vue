<template>
  <section class="review-page">
    <header class="review-header"><div><h1>内容审核</h1><p>分页期间新增或转入的内容可能不在当前列表，请刷新查看。</p></div>
      <a-button :loading="loading" :disabled="submitting" @click="load()">刷新第一页</a-button></header>
    <label for="review-state">审核状态</label>
    <select id="review-state" v-model="state" :disabled="submitting" @change="load()"><option value="">待审核（默认）</option><option v-for="item in options.states" :key="item.code" :value="item.code">{{ item.label }}</option></select>
    <a-alert v-if="error" type="error" show-icon :message="error" class="notice" />
    <a-spin :spinning="loading">
      <a-empty v-if="!loading && !error && !cases.length" description="当前状态暂无内容" />
      <div v-else class="layout">
        <nav aria-label="审核内容" class="queue">
          <button v-for="item in cases" :key="item.id" type="button" class="queue-item"
            :class="{ selected: selected?.id === item.id }" :aria-pressed="selected?.id === item.id"
            :disabled="submitting" @click="select(item)">
            <strong>{{ item.title || '未命名内容' }}</strong>
            <span>{{ label(options.kinds, item.kind) }} · {{ label(options.risks, item.risk) }}</span>
          </button>
          <a-button v-if="nextCursor" :loading="loading" @click="load(true)">加载更多</a-button>
        </nav>
        <article v-if="selected" class="detail">
          <h2>{{ selected.title || '未命名内容' }}</h2>
          <p>{{ label(options.kinds, selected.kind) }} · {{ label(options.states, selected.state) }}</p>
          <h3>内容</h3><p class="content">{{ selected.content || '无正文' }}</p>
          <template v-if="selected.attachmentCount">
            <h3>图片附件（{{ selected.attachmentCount }}）</h3><p v-if="!selected.attachmentsAvailable">当前状态无法查看图片附件。</p><p v-else-if="attachmentsLoading" role="status">正在加载图片…</p>
            <div class="attachments"><template v-for="item in attachments" :key="item.index">
              <p v-if="item.error" role="alert">图片 {{ item.index + 1 }} 加载失败，请重新选择内容重试。</p>
              <img v-else :src="item.url" :alt="`待审图片 ${item.index + 1}`">
            </template></div>
          </template>
          <h3>风险依据</h3><p>{{ selected.riskReason || '无说明' }}</p><p class="content">{{ selected.riskEvidence || '无证据' }}</p>
          <h3>处置记录</h3>
          <p v-if="historyLoading" role="status">正在加载记录…</p>
          <a-alert v-else-if="historyError" type="error" show-icon :message="historyError" />
          <p v-else-if="!history.length">暂无处置记录</p>
          <ol v-else><li v-for="entry in history" :key="entry.commandId">{{ label(options.actions, entry.action) }} · {{ entry.reason }} · 管理员 {{ entry.adminId }} · {{ entry.createdAt }}</li></ol>
          <p v-if="!availableActions.length">当前状态下没有可执行的处置。</p>
          <template v-else>
          <h3>提交处置</h3>
          <label for="review-action">处置方式</label>
          <select id="review-action" v-model="action" :disabled="submitting"><option value="">请选择</option><option v-for="item in availableActions" :key="item.code" :value="item.code">{{ item.label }}</option></select>
          <label for="review-reason">处置理由</label>
          <textarea id="review-reason" v-model.trim="reason" maxlength="500" rows="3" :disabled="submitting" />
          <p v-if="submitError" role="alert" class="error">{{ submitError }}</p>
          <a-button type="primary" :loading="submitting" :disabled="!action || !reason || historyLoading" @click="submit">提交处置</a-button>
          </template>
        </article>
        <p v-else-if="cases.length">请选择一条内容查看详情。</p>
      </div>
    </a-spin>
  </section>
</template>

<script setup>
import { computed, onMounted, onBeforeUnmount, ref, watch } from 'vue'
import axios from 'axios'
import { BASE_URL } from '../../utils/baseUrl'
import { createAttachmentLoader } from '../../utils/moderationAttachments.js'
import { createModerationQueue } from '../../utils/moderationQueue.js'

const root = `${BASE_URL}/lyw/admin/moderation`
const attachmentLoader = createAttachmentLoader(axios, root)
const queueLoader = createModerationQueue(axios, root)
const attachments = ref([]), attachmentsLoading = ref(false)
const options = ref({ kinds: [], risks: [], states: [], actions: [] })
const cases = ref([]), selected = ref(null), history = ref([])
const availableActions = computed(() => {
  const allowed = options.value.allowedActions?.[selected.value?.state] ?? []
  return options.value.actions.filter(item => allowed.includes(item.code))
})
const loading = ref(false), historyLoading = ref(false), submitting = ref(false)
const error = ref(''), historyError = ref(''), submitError = ref('')
const action = ref(''), reason = ref('')
const state = ref(''), nextCursor = ref(null)
let historySequence = 0, loadSequence = 0, disposed = false, pending = null
const label = (items, code) => items.find(item => item.code === code)?.label || code
const content = response => {
  if (!response.data?.success) throw new Error('请求失败')
  return response.data.content
}
const messageFor = e => e.response?.status === 401 || e.response?.status === 403
  ? '登录已失效或没有审核权限，请重新登录。'
  : e.response?.status === 409 ? '内容已变化或已处理，请刷新后重试。' : '请求失败，请稍后重试。'
async function load(append = false) {
  const request = ++loadSequence
  loading.value = true; error.value = ''
  if (!append) {
    attachmentLoader.clear(); attachments.value = []; attachmentsLoading.value = false
    selected.value = null; history.value = []; historySequence++; cases.value = []; nextCursor.value = null
  }
  try {
    const cursor = append ? nextCursor.value : null
    const [choices, page] = await Promise.all([axios.get(`${root}/options`), queueLoader.load(state.value, cursor)])
    if (disposed || request !== loadSequence || !page) return
    options.value = content(choices); cases.value = append ? [...cases.value, ...page.items] : page.items
    nextCursor.value = page.nextCursor
  } catch (e) { if (!disposed && request === loadSequence) { error.value = messageFor(e) } }
  finally { if (!disposed && request === loadSequence) loading.value = false }
}
async function select(item) {
  selected.value = item; history.value = []; historyError.value = ''; action.value = ''; reason.value = ''; submitError.value = ''
  const sequence = ++historySequence; historyLoading.value = true
  attachments.value = []; attachmentsLoading.value = Boolean(item.attachmentsAvailable && item.attachmentCount)
  attachmentLoader.loadCase(item).then(result => {
    if (!disposed && sequence === historySequence && result) { attachments.value = result; attachmentsLoading.value = false }
  })
  try { const response = await axios.get(`${root}/cases/${encodeURIComponent(item.id)}/decisions`); if (!disposed && sequence === historySequence) history.value = content(response) }
  catch (e) { if (!disposed && sequence === historySequence) historyError.value = messageFor(e) }
  finally { if (!disposed && sequence === historySequence) historyLoading.value = false }
}
watch([action, reason, selected], () => { pending = null })
async function submit() {
  if (!selected.value || !action.value || !reason.value || submitting.value) return
  if (!pending) pending = { commandId: crypto.randomUUID(), action: action.value, reason: reason.value }
  const id = selected.value.id
  submitting.value = true; submitError.value = ''
  try { await axios.post(`${root}/cases/${encodeURIComponent(id)}/decisions`, pending); pending = null; await load() }
  catch (e) { if (!disposed) submitError.value = messageFor(e) }
  finally { if (!disposed) submitting.value = false }
}
onMounted(load)
onBeforeUnmount(() => { disposed = true; historySequence++; loadSequence++; queueLoader.invalidate(); attachmentLoader.clear(); attachments.value = []; cases.value = []; selected.value = null; history.value = []; pending = null })
</script>

<style scoped>
.review-page { padding: 24px; }
.review-header { display: flex; justify-content: space-between; align-items: start; gap: 16px; margin-bottom: 24px; }
h1 { font-size: 24px; margin: 0 0 8px; } h2 { font-size: 20px; } h3 { margin: 22px 0 8px; font-size: 16px; }
.review-header p { color: #555; margin: 0; } .notice { margin-bottom: 16px; }
.layout { display: grid; grid-template-columns: minmax(220px, 300px) minmax(0, 1fr); gap: 24px; }
.queue, .detail { background: white; border: 1px solid #e6e6e6; border-radius: 8px; padding: 16px; }
.queue-item { display: flex; flex-direction: column; gap: 6px; width: 100%; min-height: 64px; text-align: left; background: white; border: 1px solid transparent; border-radius: 6px; padding: 12px; cursor: pointer; }
.queue-item span { color: #555; } .queue-item.selected { background: #fff1f0; border-color: #ff7875; }
.content { white-space: pre-wrap; overflow-wrap: anywhere; } label { display: block; margin: 12px 0 6px; }
.attachments { display: flex; flex-wrap: wrap; gap: 12px; } .attachments img { max-width: min(100%, 280px); max-height: 240px; object-fit: contain; }
select, textarea { width: 100%; padding: 8px; border: 1px solid #888; border-radius: 4px; }
.error { color: #b42318; } .detail button { margin-top: 16px; }
@media (max-width: 760px) { .review-page { padding: 16px; } .layout { grid-template-columns: 1fr; } .queue { max-height: 260px; overflow: auto; } }
</style>
