<template>
  <section class="travel-panel" aria-labelledby="travelogue-title" :aria-busy="busy">
    <header><h2 id="travelogue-title">AI 游记</h2><button type="button" :disabled="busy" @click="$emit('close')">收起</button></header>
    <p>选择实际到访并自行填写可公开的描述，生成后请检查和编辑，确认后才会发布。</p>
    <p>请勿在描述或游记中填写成员身份、费用、精确位置等私人信息。AI 内容可能有误，请在发布前仔细检查。</p>
    <p v-if="error" role="alert">{{ error }}</p><p v-if="notice" role="status">{{ notice }}</p>
    <fieldset :disabled="busy">
      <h3>选择实际到访</h3>
      <p v-if="!visits.length">暂无实际到访记录。</p>
      <div v-for="visit in visits" :key="visit.id">
        <label><input v-model="selected[visit.id]" type="checkbox"> {{ visit.localDate }} · {{ visit.placeName }}</label>
        <label v-if="selected[visit.id]">可公开的描述<textarea v-model.trim="descriptions[visit.id]" maxlength="500" /></label>
      </div>
      <button type="button" @click="generate">生成草稿</button>
      <h3>草稿</h3>
      <button v-for="item in drafts" :key="item.id" type="button" @click="open(item)">{{ item.title }}{{ item.postId ? '（已发布）' : '' }}</button>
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
        <p v-else>已发布到社区，帖子编号：{{ draft.postId }}</p>
      </template>
    </fieldset>
  </section>
</template>

<script setup>
import { onMounted, reactive, ref } from 'vue'
import { travelogueHttp } from './travelogueHttp.js'
import { itineraryExecutionHttp } from '../itinerary-execution/itineraryExecutionHttp.js'
const props = defineProps({ itineraryId: { type: String, required: true }, api: { type: Object, default: () => travelogueHttp }, executionApi: { type: Object, default: () => itineraryExecutionHttp } })
defineEmits(['close'])
const visits = ref([]), drafts = ref([]), categories = ref([]), draft = ref(null), title = ref(''), content = ref(''), category = ref(''), confirmed = ref(false), busy = ref(false), error = ref(''), notice = ref('')
const selected = reactive({}), descriptions = reactive({})
let generation = null, publication = null
const action = async fn => { busy.value = true; error.value = ''; notice.value = ''; try { await fn() } catch (e) { error.value = e.message || '游记服务暂时不可用' } finally { busy.value = false } }
const open = item => { draft.value = item; title.value = item.title; content.value = item.content; confirmed.value = false; publication = null }
const refresh = async () => { drafts.value = await props.api.list(props.itineraryId) }
onMounted(() => action(async () => { const [comparison, list, options] = await Promise.all([props.executionApi.comparison(props.itineraryId), props.api.list(props.itineraryId), props.api.categories()]); visits.value = comparison.actual; drafts.value = list; categories.value = options }))
const generate = () => action(async () => {
  const items = visits.value.filter(v => selected[v.id]).map(v => ({ visitId: v.id, publicDescription: descriptions[v.id] || '' }))
  if (!items.length || items.some(i => !i.publicDescription)) throw new Error('请选择实际到访并填写可公开的描述')
  const fingerprint = JSON.stringify(items)
  if (!generation || generation.fingerprint !== fingerprint) generation = { fingerprint, commandId: crypto.randomUUID() }
  const item = await props.api.generate(props.itineraryId, { commandId: generation.commandId, selected: items });
  await refresh(); generation = null; open(item); notice.value = '草稿已生成，请检查后编辑。'
})
const save = () => action(async () => { const item = await props.api.edit(props.itineraryId, draft.value.id, { version: draft.value.version, title: title.value, content: content.value }); await refresh(); open(item); notice.value = '草稿已保存。' })
const publish = () => action(async () => {
  if (!confirmed.value || !category.value) throw new Error('请选择分类并确认已检查内容')
  if (title.value !== draft.value.title || content.value !== draft.value.content) throw new Error('请先保存修改，再检查预览并确认发布')
  const fingerprint = JSON.stringify([draft.value.id, draft.value.version, category.value])
  if (!publication || publication.fingerprint !== fingerprint) publication = { fingerprint, commandId: crypto.randomUUID() }
  const item = await props.api.publish(props.itineraryId, draft.value.id, { commandId: publication.commandId, version: draft.value.version, confirmed: true, category: category.value });
  await refresh(); publication = null; open(item); notice.value = '游记已发布。'
})
</script>
