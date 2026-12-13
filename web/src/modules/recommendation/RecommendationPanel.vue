<template>
  <section class="recommendations" aria-labelledby="recommend-title">
    <header>
      <h1 id="recommend-title">为你推荐</h1>
      <p>推荐会参考你的旅行偏好和近期行为，包括浏览、点赞、收藏、复制行程和记录到访。</p>
      <p>时间越久，行为对推荐的影响越小。没有相关记录时，仍可根据偏好和公开内容发现旅行灵感。</p>
    </header>
    <p v-if="loading" role="status">正在准备推荐…</p>
    <div v-else-if="error" role="alert" class="recommendations__error"><p>{{ error }}</p><button type="button" @click="load">重试</button></div>
    <template v-else>
      <form class="recommendations__form" @submit.prevent="save">
        <h2>我的旅行偏好</h2>
        <p>偏好仅用于你的推荐；多个目的地或兴趣用逗号分隔。</p>
        <div class="recommendations__fields">
          <label for="recommend-destinations">目的地类型或名称<input id="recommend-destinations" v-model="draft.destinations" maxlength="800" placeholder="例如：海滨、杭州"></label>
          <label for="recommend-interests">旅行兴趣<input id="recommend-interests" v-model="draft.interests" maxlength="800" placeholder="例如：美食、自然"></label>
          <label for="recommend-pace">旅行节奏<select id="recommend-pace" v-model="draft.pace"><option value="">不限</option><option v-for="choice in choices" :key="choice.value" :value="choice.value">{{ choice.label }}</option></select></label>
          <label for="recommend-budget">预算金额<input id="recommend-budget" v-model="draft.budgetAmount" type="number" min="0" step="0.01" inputmode="decimal"></label>
          <label for="recommend-currency">预算币种<input id="recommend-currency" v-model="draft.budgetCurrency" maxlength="3" placeholder="例如：CNY"></label>
        </div>
        <p v-if="saveError" role="alert">{{ saveError }}</p>
        <button type="submit" :disabled="saving">{{ saving ? '正在保存…' : '保存偏好并更新推荐' }}</button>
      </form>
      <section aria-label="推荐结果" class="recommendations__results">
        <h2>旅行灵感</h2><p>{{ budgetNotice }}</p>
        <p v-if="!items.length">暂时没有可推荐的公开内容。</p>
        <article v-for="item in items" :key="`${item.type}:${item.id}`" class="recommendations__item">
          <h3>{{ item.title || '未命名内容' }}</h3>
          <p v-if="item.sourceTitle">来自公开行程：{{ item.sourceTitle }}</p>
          <p>{{ item.reasons.join(' · ') }}</p>
          <button v-if="kind(item.type)?.opensPost" type="button" @click="$emit('open-post', item.id)">查看游记</button>
          <router-link v-else-if="kind(item.type)" :to="{ name: 'public-itinerary', params: { publicId: item.id.slice(0, 36) } }">查看公开行程</router-link>
        </article>
      </section>
    </template>
  </section>
</template>

<script setup>
import { onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue'
import { recommendationHttp } from './recommendationHttp'
import store from '../../store/index.js'

const props = defineProps({ api: { type: Object, default: () => recommendationHttp }, kinds: { type: Array, default: () => [] } })
defineEmits(['open-post'])
const loading = ref(true), saving = ref(false), error = ref(''), saveError = ref('')
const choices = ref([]), items = ref([]), budgetNotice = ref('')
const draft = reactive({ destinations: '', interests: '', pace: '', budgetAmount: '', budgetCurrency: '' })
let disposed = false, generation = 0
const kind = (type) => props.kinds.find((item) => item.code === type)
const split = (value) => [...new Set(value.split(/[,，]/).map((item) => item.trim()).filter(Boolean))]
const message = (failure) => failure?.response?.status === 401 ? '请先登录后查看推荐。' : '推荐暂时不可用，请稍后重试。'
const assign = (value) => {
  draft.destinations = value.destinationTypes.join('，'); draft.interests = value.interests.join('，')
  draft.pace = value.pace || ''; draft.budgetAmount = value.budgetAmount ?? ''; draft.budgetCurrency = value.budgetCurrency || ''
}
const load = async () => {
  if (!store.state.member?.id) { loading.value = false; error.value = '请先登录后查看推荐。'; return }
  const request = ++generation
  loading.value = true; error.value = ''
  try {
    const [preferences, paceChoices, result] = await Promise.all([props.api.getPreferences(), props.api.choices(), props.api.recommend()])
    if (disposed || request !== generation) return
    assign(preferences); choices.value = paceChoices; items.value = result.items; budgetNotice.value = result.budgetNotice
  } catch (failure) { if (!disposed && request === generation) error.value = message(failure) }
  finally { if (!disposed && request === generation) loading.value = false }
}
const save = async () => {
  if (saving.value) return
  const request = generation
  saving.value = true; saveError.value = ''
  try {
    const amount = String(draft.budgetAmount).trim()
    const preferences = await props.api.save({ destinationTypes: split(draft.destinations), interests: split(draft.interests),
      pace: draft.pace || null, budgetAmount: amount || null, budgetCurrency: amount ? draft.budgetCurrency.trim().toUpperCase() : null })
    if (disposed || request !== generation) return
    const result = await props.api.recommend()
    if (disposed || request !== generation) return
    assign(preferences); items.value = result.items; budgetNotice.value = result.budgetNotice
  } catch (failure) { if (!disposed && request === generation) saveError.value = failure?.response?.status === 400 ? '请检查预算、币种和偏好内容。' : message(failure) }
  finally { if (!disposed && request === generation) saving.value = false }
}
watch(() => store.state.member?.id, (id) => {
  generation++; saving.value = false; items.value = []; choices.value = []; budgetNotice.value = ''; saveError.value = ''
  assign({ destinationTypes: [], interests: [], pace: null, budgetAmount: null, budgetCurrency: null })
  if (id) load()
  else { loading.value = false; error.value = '请先登录后查看推荐。' }
})
onMounted(() => {
  if (store.state.member?.id) load()
  else { loading.value = false; error.value = '请先登录后查看推荐。' }
})
onBeforeUnmount(() => { disposed = true; generation++ })
</script>

<style scoped>
.recommendations { display: grid; gap: 24px; }
.recommendations h1 { font-size: 24px; margin: 0 0 8px; }
.recommendations h2 { font-size: 18px; margin: 0 0 8px; }
.recommendations p { line-height: 1.6; }
.recommendations__form, .recommendations__item { padding: 20px; border: 1px solid var(--travel-color-border, #ddd); border-radius: 12px; }
.recommendations__fields { display: grid; grid-template-columns: repeat(auto-fit, minmax(min(100%, 200px), 1fr)); gap: 16px; margin: 16px 0; }
.recommendations__fields label { display: grid; gap: 6px; }
.recommendations input, .recommendations select { min-height: 44px; padding: 8px; border: 1px solid #aaa; border-radius: 6px; }
.recommendations button { min-height: 44px; cursor: pointer; }
.recommendations__results { display: grid; gap: 12px; }
.recommendations__item h3 { margin: 0; overflow-wrap: anywhere; }
.recommendations__error { padding: 16px; }
</style>
