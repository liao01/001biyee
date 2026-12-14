<template>
  <section class="travel-panel execution-panel" aria-labelledby="execution-title" :aria-busy="loading || saving">
    <header>
      <h2 id="execution-title">旅行执行</h2>
      <button class="travel-secondary-button" type="button" :disabled="saving" @click="$emit('close')">收起</button>
    </header>
    <p v-if="loading" role="status">正在读取旅行记录…</p>
    <div v-if="error" role="alert">
      <p>{{ error }}</p>
      <button class="travel-secondary-button" type="button" @click="load">重新读取</button>
    </div>
    <p v-if="notice" role="status">{{ notice }}</p>

    <template v-if="data">
      <h3>{{ status === 'COMPLETED' ? '计划路线' : '今日安排' }}</h3>
      <p v-if="!data.planned.length">没有安排。</p>
      <ol v-else>
        <li v-for="stop in data.planned" :key="stop.itemId">
          {{ stop.date }} {{ stop.startTime || '' }} {{ stop.title }} <span v-if="stop.placeName">· {{ stop.placeName }}</span>
        </li>
      </ol>
      <h3>{{ status === 'COMPLETED' ? '实际路线' : '实际到访' }}</h3>
      <p v-if="!visits.length">还没有实际到访记录。</p>
      <ol v-else>
        <li v-for="visit in visits" :key="visit.id">
          {{ visit.localDate }} {{ visit.localTime }} · {{ visit.placeName }}
          <p v-if="visit.experience">{{ visit.experience }}</p>
          <p v-if="visit.actualCost != null">实际费用 {{ visit.actualCost }} {{ visit.currency }}</p>
        </li>
      </ol>
      <div v-if="status === 'COMPLETED'">
        <p>计划预计费用 {{ data.plannedCost }}</p>
        <p v-for="(amount, currency) in data.actualCosts" :key="currency">可见实际费用 {{ amount }} {{ currency }}</p>
      </div>
      <form v-if="data.inProgress && !disabled" aria-label="记录实际到访" @submit.prevent="submit">
        <h3>记录实际到访</h3>
        <fieldset :disabled="saving">
          <div class="itinerary-field">
            <label for="execution-plan">关联今日安排（可选）</label>
            <select id="execution-plan" v-model="draft.plannedItemId">
              <option value="">临时到访</option>
              <option v-for="stop in data.planned" :key="stop.itemId" :value="stop.itemId">{{ stop.title }}</option>
            </select>
          </div>
          <div class="itinerary-field">
            <label for="execution-place">实际地点</label>
            <input id="execution-place" v-model.trim="draft.placeName" maxlength="200" required>
          </div>
          <div class="itinerary-field">
            <label for="execution-visited">到访时间（当前设备时区）</label>
            <input id="execution-visited" v-model="draft.visitedAt" type="datetime-local" required>
          </div>
          <div class="itinerary-field">
            <label for="execution-experience">体验（可选）</label>
            <textarea id="execution-experience" v-model.trim="draft.experience" maxlength="2000" />
          </div>
          <label><input v-model="includeCost" type="checkbox"> 同时记录个人实际费用</label>
          <template v-if="includeCost && expenseMetadata">
            <div class="itinerary-field">
              <label for="execution-category">费用类别</label>
              <select id="execution-category" v-model="draft.category" required>
                <option v-for="category in expenseMetadata.categories" :key="category.value" :value="category.value">{{ category.label }}</option>
              </select>
            </div>
            <div class="itinerary-field">
              <label for="execution-cost">费用（{{ expenseMetadata.baseCurrency }}）</label>
              <input id="execution-cost" v-model.trim="draft.cost" inputmode="decimal" required>
            </div>
          </template>
          <p v-if="includeCost && !expenseMetadata" role="alert">费用选项暂不可用，请稍后重试或取消勾选。</p>
          <button class="travel-primary-button" type="submit" :disabled="includeCost && !expenseMetadata">
            {{ saving ? '正在保存…' : '保存到访' }}
          </button>
        </fieldset>
      </form>
    </template>
  </section>
</template>

<script setup>
import { computed, onUnmounted, reactive, ref, watch } from 'vue'
import { itineraryExecutionHttp } from './itineraryExecutionHttp.js'
import { itineraryExpenseHttp } from '../itinerary-expense/itineraryExpenseHttp.js'

const props = defineProps({
  itineraryId: { type: String, required: true },
  status: { type: String, required: true },
  disabled: Boolean,
  api: { type: Object, default: () => itineraryExecutionHttp },
  expenseApi: { type: Object, default: () => itineraryExpenseHttp },
})
const emit = defineEmits(['close', 'expense-changed', 'saving-change'])
const loading = ref(false)
const saving = ref(false)
const error = ref('')
const notice = ref('')
const data = ref(null)
const expenseMetadata = ref(null)
const includeCost = ref(false)
const draft = reactive({ plannedItemId: '', placeName: '', visitedAt: '', experience: '', category: '', cost: '' })
let pending = null
let loadVersion = 0
let active = true
const visits = computed(() => data.value?.actual || data.value?.visits || [])

const load = async () => {
  const version = ++loadVersion
  const itineraryId = props.itineraryId
  const status = props.status
  loading.value = true
  error.value = ''
  try {
    const result = status === 'COMPLETED'
      ? await props.api.comparison(itineraryId)
      : await props.api.overview(itineraryId)
    if (!active || version !== loadVersion) return
    data.value = result
    if (result.inProgress && !props.disabled) {
      try {
        const metadata = await props.expenseApi.overview(itineraryId)
        if (!active || version !== loadVersion) return
        expenseMetadata.value = metadata
        draft.category ||= expenseMetadata.value.categories[0]?.value || ''
      } catch {
        if (active && version === loadVersion) expenseMetadata.value = null
      }
    }
  } catch (failure) {
    if (active && version === loadVersion) error.value = failure.message || '暂时无法读取旅行记录。'
  } finally {
    if (active && version === loadVersion) loading.value = false
  }
}
const submit = async () => {
  if (saving.value || props.disabled) return
  const itineraryId = props.itineraryId
  const status = props.status
  error.value = ''
  if (includeCost.value && (!expenseMetadata.value || !/^[0-9]{1,12}(\.[0-9]{1,2})?$/.test(draft.cost))) {
    error.value = '请输入有效费用，最多两位小数。'
    return
  }
  const visited = new Date(draft.visitedAt)
  if (Number.isNaN(visited.getTime())) {
    error.value = '请输入有效到访时间。'
    return
  }
  const payload = { plannedItemId: draft.plannedItemId || null, placeName: draft.placeName,
    experience: draft.experience, visitedAt: visited.toISOString() }
  if (includeCost.value) payload.cost = { category: draft.category, amount: draft.cost, currency: expenseMetadata.value.baseCurrency }
  const key = JSON.stringify(payload)
  if (!pending || pending.key !== key) {
    const commandId = crypto.randomUUID()
    const expense = payload.cost ? { commandId, type: 'ACTUAL', visibility: 'PERSONAL', description: draft.placeName,
      category: payload.cost.category, amount: payload.cost.amount, currency: payload.cost.currency, participantMemberIds: [] } : null
    const { cost, ...visit } = payload
    pending = { key, command: { ...visit, commandId, expense } }
  }
  saving.value = true
  emit('saving-change', true)
  const command = pending.command
  try {
    await props.api.create(itineraryId, command)
    if (active && itineraryId === props.itineraryId && command.expense) emit('expense-changed')
    if (!active || itineraryId !== props.itineraryId || status !== props.status) return
    pending = null
    Object.assign(draft, { plannedItemId: '', placeName: '', visitedAt: '', experience: '', cost: '' })
    includeCost.value = false
    notice.value = '到访已记录。'
    await load()
  } catch (failure) {
    if (active && itineraryId === props.itineraryId && status === props.status) error.value = failure.message || '保存失败，请重试。'
  } finally {
    saving.value = false
    emit('saving-change', false)
  }
}
watch(() => [props.itineraryId, props.status], () => {
  data.value = null
  expenseMetadata.value = null
  notice.value = ''
  pending = null
  load()
}, { immediate: true })
onUnmounted(() => { active = false; loadVersion++ })
</script>

<style scoped>
.execution-panel { padding: 1.25rem; margin-block-end: 1.5rem; overflow-wrap: anywhere; }
header { display: flex; justify-content: space-between; align-items: center; gap: 1rem; flex-wrap: wrap; }
fieldset { border: 0; display: grid; gap: .75rem; padding: 0; min-inline-size: 0; }
button { min-height: 44px; }
li { margin-block: .5rem; }
</style>
