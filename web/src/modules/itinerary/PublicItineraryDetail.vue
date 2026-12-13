<template>
  <main class="travel-page itinerary-page itinerary-page--narrow public-itinerary">
    <RouterLink class="itinerary-back-link" to="/CardList">返回旅行社区</RouterLink>
    <p v-if="loading" class="itinerary-state" role="status">正在打开公开行程…</p>
    <section v-else-if="!plan" class="itinerary-state">
      <h1>公开行程</h1>
      <p role="alert">{{ loadError }}</p>
      <button v-if="retryable" class="travel-secondary-button" type="button" @click="load">重试</button>
    </section>
    <template v-else>
      <header class="itinerary-editor-header">
        <div>
          <p class="itinerary-card__destination">公开行程</p>
          <h1>{{ plan.title }}</h1>
          <p>{{ plan.destinations.map((destination) => destination.name).join(' · ') }}</p>
          <p>{{ formatDateRange(plan.startDate, plan.endDate) }} · {{ plan.timeZone }}</p>
        </div>
        <button class="travel-primary-button" type="button" :disabled="copying" @click="copy">
          {{ copying ? '正在创建副本…' : signedIn ? '复制为独立草稿' : '登录后复制' }}
        </button>
      </header>
      <ReportAction v-if="signedIn" :key="publicId + ':' + store.state.member.id" :target="{ publicId }" />
      <p v-if="copyError" class="itinerary-operation-error" role="alert">{{ copyError }}</p>
      <section class="itinerary-days" aria-labelledby="public-schedule">
        <h2 id="public-schedule">按日安排</h2>
        <article v-for="day in plan.days" :key="day.date" class="travel-panel itinerary-day">
          <header class="itinerary-day__header"><h3>{{ formatDate(day.date) }}</h3></header>
          <ol v-if="day.items.length" class="itinerary-items">
            <li v-for="(item, index) in day.items" :key="index" class="itinerary-item">
              <span class="itinerary-item__time">
                {{ item.startTime ? `${item.startTime.slice(0, 5)}–${item.endTime.slice(0, 5)}` : '未定时间' }}
              </span>
              <div class="itinerary-item__body"><strong>{{ item.title }}</strong></div>
            </li>
          </ol>
          <p v-else class="itinerary-day__empty">当天暂无公开安排</p>
        </article>
      </section>
    </template>
  </main>
</template>

<script setup>
import ReportAction from '../governance/ReportAction.vue'
import { computed, inject, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import store from '../../store/index.js'
import { formatDate, formatDateRange } from './itineraryFormatters.js'
import { itineraryHttp, itineraryHttpKey } from './itineraryHttp.js'
import './itinerary.css'

const route = useRoute()
const router = useRouter()
const api = inject(itineraryHttpKey, itineraryHttp)
const publicId = computed(() => String(route.params.publicId))
const signedIn = computed(() => Boolean(store.state.member?.id))
const plan = ref(null)
const loading = ref(true)
const loadError = ref('')
const retryable = ref(false)
const copying = ref(false)
const copyError = ref('')
let copyCommandId
let readSequence = 0

const load = async () => {
  const sequence = ++readSequence
  plan.value = null
  loading.value = true
  loadError.value = ''
  retryable.value = false
  try {
    const result = await api.getPublic(publicId.value)
    if (sequence === readSequence) plan.value = result.plan
  } catch (error) {
    if (sequence !== readSequence) return
    retryable.value = ![400, 404].includes(error.status)
    loadError.value = retryable.value ? '暂时无法加载公开行程，请重试。' : '该公开行程已撤回或不存在。'
  } finally {
    if (sequence === readSequence) loading.value = false
  }
}

const copy = async () => {
  if (!signedIn.value) {
    window.showLogin?.()
    return
  }
  if (copying.value || !plan.value) return
  const sequence = readSequence
  copying.value = true
  copyError.value = ''
  copyCommandId ??= crypto.randomUUID()
  try {
    const result = await api.copyPublic(publicId.value, copyCommandId)
    if (sequence === readSequence) {
      await router.push({ name: 'itinerary-editor', params: { itineraryId: result.itineraryId } })
    }
  } catch (error) {
    if (sequence !== readSequence) return
    if (error.status === 404) {
      plan.value = null
      loadError.value = '该公开行程已撤回或不存在。'
    } else {
      copyError.value = '暂时无法复制行程，请重试。'
    }
  } finally {
    if (sequence === readSequence) copying.value = false
  }
}

watch(publicId, () => {
  copyCommandId = undefined
  copying.value = false
  copyError.value = ''
  void load()
}, { immediate: true })
</script>

<style scoped>
.public-itinerary h1,
.public-itinerary strong {
  overflow-wrap: anywhere;
}

.public-itinerary .itinerary-editor-header {
  flex-wrap: wrap;
}
</style>
