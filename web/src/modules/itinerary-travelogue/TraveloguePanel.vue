<template>
  <section class="travel-panel" aria-labelledby="travelogue-title" :aria-busy="busy">
    <header><h2 id="travelogue-title">AI 游记</h2><button type="button" :disabled="busy" @click="$emit('close')">收起</button></header>
    <p>选择实际到访并自行填写可公开的描述，生成后请检查和编辑，确认后才会发布。</p>
    <p>请勿在描述或游记中填写成员身份、费用、精确位置等私人信息。AI 内容可能有误，请在发布前仔细检查。</p>
    <p v-if="error" role="alert">{{ error }}</p><p v-if="notice" role="status">{{ notice }}</p>
    <p v-if="conflict" role="alert">草稿版本已变化，请核对并重新载入最新草稿；当前输入会保留到重新载入前。</p>
    <button v-if="conflict && latestDraft" type="button" :disabled="busy" @click="open(latestDraft)">重新载入最新草稿</button>
    <button v-if="conflict && !latestDraft" type="button" :disabled="busy" @click="checkLatest">检查最新草稿</button>
    <p v-if="hasPending">有结果尚未确认的请求。请先检查草稿列表，再用原内容重试。</p>
    <button v-if="hasPending" type="button" :disabled="busy" @click="checkStatus">检查草稿状态</button>
    <button v-for="kind in cancellable" :key="kind" type="button" :disabled="busy" @click="cancelPending(kind)">放弃{{ pendingLabel[kind] }}请求并重新填写</button>
    <fieldset :disabled="busy">
      <h3>选择实际到访</h3>
      <p v-if="!visits.length">暂无实际到访记录。</p>
      <div v-for="visit in visits" :key="visit.id">
        <label><input v-model="selected[visit.id]" type="checkbox"> {{ visit.localDate }} · {{ visit.placeName }}</label>
        <label v-if="selected[visit.id]">可公开的描述<textarea v-model.trim="descriptions[visit.id]" maxlength="500" /></label>
      </div>
      <button type="button" @click="generate">生成草稿</button>
      <h3>草稿</h3>
      <button v-for="item in drafts" :key="item.id" type="button" @click="open(item)">{{ item.title }}<template v-if="item.postId">{{ item.publiclyVisible ? '（已发布）' : '（当前未公开）' }}</template></button>
      <template v-if="draft">
        <p>此游记由 AI 生成，请确认内容准确且适合公开。</p>
        <label>标题<input v-model.trim="title" maxlength="255" :disabled="!!draft.postId"></label>
        <label>正文<textarea v-model="content" maxlength="20000" rows="12" :disabled="!!draft.postId" /></label>
        <template v-if="!draft.postId">
          <button type="button" @click="save">保存修改</button>
          <h3>发布预览</h3><strong>{{ title }}</strong><p style="white-space: pre-wrap">{{ content }}</p>
          <label>社区分类<select v-model="category"><option value="">请选择</option><option v-for="c in categories" :key="c.code" :value="c.code">{{ c.name }}</option></select></label>
          <label><input v-model="confirmed" type="checkbox"> 我已检查内容，同意公开发布</label>
          <button type="button" @click="publish">确认发布</button>
        </template>
        <p v-else>{{ draft.publiclyVisible ? '已发布到社区' : '当前未公开' }}，帖子编号：{{ draft.postId }}</p>
      </template>
    </fieldset>
  </section>
</template>

<script setup>
import { onMounted, reactive, ref } from 'vue'
import { travelogueHttp } from './travelogueHttp.js'
import { itineraryExecutionHttp } from '../itinerary-execution/itineraryExecutionHttp.js'
const props = defineProps({ itineraryId: { type: String, required: true }, memberId: { type: String, required: true }, api: { type: Object, default: () => travelogueHttp }, executionApi: { type: Object, default: () => itineraryExecutionHttp } })
const emit = defineEmits(['close', 'busy'])
const visits = ref([]), drafts = ref([]), categories = ref([]), draft = ref(null), title = ref(''), content = ref(''), category = ref(''), confirmed = ref(false), busy = ref(false), error = ref(''), notice = ref('')
const selected = reactive({}), descriptions = reactive({})
const hasPending = ref(false)
const cancellable = ref([])
const conflict = ref(false), latestDraft = ref(null)
const pendingLabel = { generate: '生成', edit: '编辑', publish: '发布' }
const key = kind => `travelogue-pending:v1:${encodeURIComponent(props.memberId)}:${encodeURIComponent(props.itineraryId)}:${kind}`
const readPending = kind => {
  const raw = sessionStorage.getItem(key(kind))
  if (!raw) return null
  try {
    const data = JSON.parse(raw)
    if (!/^[0-9a-f-]{36}$/i.test(data.commandId) || !/^[a-f0-9]{64}$/.test(data.digest)) throw new Error()
    return data
  } catch { throw new Error('未确认请求记录无法读取，请联系支持核查结果。') }
}
const updatePendingFlag = () => { hasPending.value = ['generate', 'edit', 'publish'].some(kind => !!sessionStorage.getItem(key(kind))) }
const reserve = async (kind, payload, metadata = {}) => {
  if (!props.memberId || !crypto.subtle || !crypto.randomUUID) throw new Error('无法安全保存请求状态，请使用安全连接后重试。')
  const digestBytes = await crypto.subtle.digest('SHA-256', new TextEncoder().encode(JSON.stringify(payload)))
  const digest = Array.from(new Uint8Array(digestBytes), byte => byte.toString(16).padStart(2, '0')).join('')
  const pending = readPending(kind)
  if (pending && pending.digest !== digest) throw new Error('请检查草稿状态，恢复原请求内容并重试。')
  const command = pending || { commandId: crypto.randomUUID(), digest, ...metadata }
  if (!pending) sessionStorage.setItem(key(kind), JSON.stringify(command))
  updatePendingFlag()
  return command
}
const complete = kind => { sessionStorage.removeItem(key(kind)); cancellable.value = cancellable.value.filter(value => value !== kind); updatePendingFlag() }
const action = async fn => { if (busy.value) return; busy.value = true; emit('busy', true); error.value = ''; notice.value = ''; try { await fn() } catch (e) { error.value = e.message || '游记服务暂时不可用' } finally { busy.value = false; emit('busy', false) } }
const open = item => {
  conflict.value = false; latestDraft.value = null; draft.value = item; title.value = item.title; content.value = item.content; confirmed.value = false
}
const refresh = async () => {
  drafts.value = await props.api.list(props.itineraryId)
  if (draft.value?.postId) {
    const current = drafts.value.find(item => item.id === draft.value.id && item.postId === draft.value.postId)
    draft.value = { ...draft.value, publiclyVisible: current?.publiclyVisible === true }
  }
}
const compareLatest = () => {
  if (!draft.value) return
  const latest = drafts.value.find(item => String(item.id) === String(draft.value.id))
  if (!latest || latest.version !== draft.value.version || latest.postId !== draft.value.postId) {
    latestDraft.value = latest || null; conflict.value = true; confirmed.value = false
  }
}
const checkLatest = () => action(async () => { await refresh(); conflict.value = false; latestDraft.value = null; compareLatest(); if (!latestDraft.value && conflict.value) throw new Error('草稿暂时不可用，请稍后再试。'); if (!conflict.value) notice.value = '草稿版本未变化。' })
const refreshAfterSuccess = async () => { try { await refresh(); compareLatest() } catch { conflict.value = true; latestDraft.value = null; notice.value += ' 草稿列表暂时无法刷新，请检查最新草稿。' } }
const checkStatus = () => action(async () => {
  const completed = []
  const states = []
  const canCancel = []
  for (const kind of ['generate', 'edit', 'publish']) {
    const command = readPending(kind)
    if (!command) continue
    const result = await props.api.commandStatus(props.itineraryId, command.commandId)
    if (result.pendingReview) states.push('review')
    else if (result.reviewRejected) completed.push({ kind, cancelled: true, rejected: true })
    else if (result.state === 'completed' && result.draftId) completed.push({ kind, draftId: String(result.draftId) })
    else if (result.state === 'completed') throw new Error('已完成请求缺少草稿信息，请稍后再试。')
    else if (result.state === 'cancelled') completed.push({ kind, cancelled: true })
    else if (['missing', 'pending', 'retryable'].includes(result.state)) {
      states.push(result.state)
      if (result.state !== 'pending') canCancel.push(kind)
    }
    else throw new Error('请求状态暂时无法确认，请稍后再试。')
  }
  await refresh()
  if (completed.some(command => !command.cancelled && !drafts.value.some(item => String(item.id) === command.draftId))) {
    throw new Error('草稿列表尚未包含已完成的请求，请稍后再试。')
  }
  if (draft.value && completed.length) {
    compareLatest()
  }
  completed.forEach(command => complete(command.kind))
  cancellable.value = canCancel
  notice.value = states.includes('review') ? '游记已提交人工审核，审核通过前不会公开。'
    : states.includes('pending') ? '上次请求仍在处理，请稍后再次检查。'
    : states.length ? '请使用原内容重试未完成的请求。'
    : completed.some(command => command.rejected) ? '游记审核未通过，草稿仍可编辑。' : '请求已完成，草稿列表已更新。'
})
const cancelPending = kind => action(async () => {
  const pending = readPending(kind)
  if (!pending || !cancellable.value.includes(kind)) throw new Error('请先重新检查请求状态。')
  const result = await props.api.cancelCommand(props.itineraryId, pending.commandId)
  if (result.state !== 'cancelled') throw new Error('请求状态已变化，请重新检查。')
  complete(kind)
  notice.value = '原请求已安全放弃，可以重新填写。'
})
onMounted(() => action(async () => { updatePendingFlag(); const [comparison, list, options] = await Promise.all([props.executionApi.comparison(props.itineraryId), props.api.list(props.itineraryId), props.api.categories()]); visits.value = comparison.actual; drafts.value = list; categories.value = options }))
const generate = () => action(async () => {
  const items = visits.value.filter(v => selected[v.id]).map(v => ({ visitId: v.id, publicDescription: descriptions[v.id] || '' }))
  if (!items.length || items.some(i => !i.publicDescription)) throw new Error('请选择实际到访并填写可公开的描述')
  const command = await reserve('generate', items)
  const item = await props.api.generate(props.itineraryId, { commandId: command.commandId, selected: items });
  complete('generate'); open(item); notice.value = '草稿已生成，请检查后编辑。'; await refreshAfterSuccess()
})
const save = () => action(async () => {
  if (conflict.value) throw new Error('草稿版本已变化，请先重新载入最新草稿。')
  const pending = readPending('edit')
  const version = pending?.version ?? draft.value.version
  const command = await reserve('edit', [draft.value.id, version, title.value, content.value], { version })
  const item = await props.api.edit(props.itineraryId, draft.value.id, { commandId: command.commandId, version, title: title.value, content: content.value })
  complete('edit'); open(item); notice.value = '草稿已保存。'; await refreshAfterSuccess()
})
const publish = () => action(async () => {
  if (conflict.value) throw new Error('草稿版本已变化，请先重新载入最新草稿。')
  if (!confirmed.value || !category.value) throw new Error('请选择分类并确认已检查内容')
  if (title.value !== draft.value.title || content.value !== draft.value.content) throw new Error('请先保存修改，再检查预览并确认发布')
  const pending = readPending('publish')
  const version = pending?.version ?? draft.value.version
  const command = await reserve('publish', [draft.value.id, version, category.value], { version })
  const item = await props.api.publish(props.itineraryId, draft.value.id, { commandId: command.commandId, version, confirmed: true, category: category.value });
  complete('publish'); open(item)
  notice.value = item.pendingReview ? '已提交人工审核，审核通过前游记不会公开。' : '发布请求已处理。'
  await refreshAfterSuccess()
})
</script>
