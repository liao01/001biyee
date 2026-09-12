<template>
  <aside class="travel-panel booking-reference-panel" aria-labelledby="booking-reference-title">
    <header class="booking-reference-panel__header">
      <div>
        <p class="travel-page__eyebrow">BOOKING REFERENCE</p>
        <h2 id="booking-reference-title">预订参考</h2>
        <p>先比较酒店、火车或航班参考；确认后才会加入每日行程。</p>
      </div>
      <button class="itinerary-text-button" type="button" aria-label="关闭预订参考" @click="$emit('close')">关闭</button>
    </header>

    <form class="booking-reference-search" aria-label="检索预订参考" @submit.prevent="search">
      <div class="itinerary-form__grid">
        <div class="itinerary-field">
          <label for="booking-reference-type">类别</label>
          <select id="booking-reference-type" v-model="state.query.type" :disabled="blocked">
            <option value="HOTEL">酒店</option>
            <option value="TRAIN">火车</option>
            <option value="FLIGHT">航班</option>
          </select>
        </div>
        <div class="itinerary-field">
          <label for="booking-reference-day">加入日期</label>
          <select id="booking-reference-day" v-model="state.query.dayId" :disabled="blocked">
            <option v-for="(day, index) in itinerary.days" :key="day.id" :value="String(day.id)">第 {{ index + 1 }} 天 · {{ formatDate(day.date) }}</option>
          </select>
        </div>
        <div v-if="requiresOrigin" class="itinerary-field">
          <label for="booking-reference-origin">出发地</label>
          <input id="booking-reference-origin" v-model.trim="state.query.origin" :disabled="blocked" type="text" maxlength="80" required>
        </div>
        <div class="itinerary-field">
          <label for="booking-reference-destination">目的地</label>
          <input id="booking-reference-destination" v-model.trim="state.query.destination" :disabled="blocked" type="text" maxlength="80" required>
        </div>
        <div class="itinerary-field">
          <label for="booking-reference-start-date">开始日期</label>
          <input id="booking-reference-start-date" v-model="state.query.startDate" :disabled="blocked" type="date" required>
        </div>
        <div class="itinerary-field">
          <label for="booking-reference-end-date">结束日期（可选）</label>
          <input id="booking-reference-end-date" v-model="state.query.endDate" :disabled="blocked" type="date">
        </div>
      </div>
      <p v-if="state.searchError" class="booking-reference-panel__error" role="alert">{{ state.searchError }}</p>
      <button class="travel-secondary-button" type="submit" :disabled="blocked">{{ state.searching ? '正在检索…' : '检索参考' }}</button>
    </form>

    <p v-if="state.searching" class="booking-reference-panel__notice" role="status" aria-busy="true">正在检索参考，请稍候…</p>
    <p v-else-if="state.response?.status === 'CACHED'" class="booking-reference-panel__notice" role="status" aria-live="polite">
      缓存结果{{ state.response.stale ? '，实时来源暂不可用' : '' }}；确认前请核对来源更新时间。
    </p>
    <p v-else-if="state.response?.status === 'MANUAL_REQUIRED'" class="booking-reference-panel__notice" role="status" aria-live="polite">
      暂无可用外部参考；你仍可手工录入，确认后才会写入行程。
    </p>

    <ul v-if="state.response?.items?.length" class="booking-reference-candidates" aria-label="预订参考结果">
      <li v-for="candidate in state.response.items" :key="candidate.candidateToken">
        <article class="booking-reference-card">
          <div class="booking-reference-card__title"><span>{{ typeLabel(candidate.type) }}</span><h3>{{ candidate.title }}</h3></div>
          <p v-if="candidate.summary">{{ candidate.summary }}</p>
          <dl class="booking-reference-card__meta">
            <div><dt>来源</dt><dd>来源：{{ candidate.sourceName }}</dd></div>
            <div><dt>更新时间</dt><dd>{{ formatTimestamp(candidate.sourceUpdatedAt) }}</dd></div>
            <div v-if="candidate.referencePrice != null"><dt>参考价</dt><dd>参考价：{{ formatMoney(candidate.referencePrice, candidate.currency) }}</dd></div>
            <div v-if="candidate.placeName"><dt>地点</dt><dd>{{ candidate.placeName }}</dd></div>
          </dl>
          <a v-if="safeUrl(candidate.externalUrl)" :href="candidate.externalUrl" target="_blank" rel="noopener noreferrer">查看来源</a>
          <button class="travel-primary-button" type="button" :disabled="blocked" :aria-label="`加入第 ${dayLabel} 天：${candidate.title}`" @click="confirm(candidate)">
            {{ state.confirming ? '正在确认…' : `加入第 ${dayLabel} 天` }}
          </button>
        </article>
      </li>
    </ul>
    <p v-else-if="state.response?.status === 'LIVE' || state.response?.status === 'CACHED'" class="booking-reference-panel__notice" role="status">没有找到匹配参考，请调整条件后重试。</p>

    <form v-if="state.response?.status === 'MANUAL_REQUIRED'" class="booking-reference-manual" aria-label="手工录入预订参考" @submit.prevent="confirmManual">
      <h3>手工录入参考</h3>
      <p>只保存你填写的供应商无关信息，不会假装为实时外部结果。</p>
      <div class="itinerary-form__grid">
        <div class="itinerary-field"><label for="booking-reference-manual-type">类别</label><select id="booking-reference-manual-type" v-model="state.manual.type" :disabled="blocked"><option value="HOTEL">酒店</option><option value="TRAIN">火车</option><option value="FLIGHT">航班</option></select></div>
        <div class="itinerary-field"><label for="booking-reference-manual-title">标题</label><input id="booking-reference-manual-title" v-model.trim="state.manual.title" :disabled="blocked" type="text" maxlength="200" required></div>
        <div class="itinerary-field itinerary-field--wide"><label for="booking-reference-manual-place">地点（可选）</label><input id="booking-reference-manual-place" v-model.trim="state.manual.placeName" :disabled="blocked" type="text" maxlength="200"></div>
        <div class="itinerary-field"><label for="booking-reference-manual-price">参考价（可选）</label><input id="booking-reference-manual-price" v-model.trim="state.manual.referencePrice" :disabled="blocked" inputmode="decimal" type="text" maxlength="15"></div>
        <div class="itinerary-field"><label for="booking-reference-manual-currency">币种（与参考价同时填写）</label><input id="booking-reference-manual-currency" v-model.trim="state.manual.currency" :disabled="blocked" type="text" maxlength="3"></div>
        <div class="itinerary-field itinerary-field--wide"><label for="booking-reference-manual-summary">备注（可选）</label><textarea id="booking-reference-manual-summary" v-model.trim="state.manual.summary" :disabled="blocked" maxlength="500" rows="3" /></div>
      </div>
      <p v-if="state.confirmationError" class="booking-reference-panel__error" role="alert">{{ state.confirmationError }}</p>
      <button class="travel-primary-button" type="submit" :disabled="blocked">{{ state.confirming ? '正在确认…' : `加入第 ${dayLabel} 天` }}</button>
    </form>

    <section v-if="state.confirmed.length" class="booking-reference-confirmed" aria-labelledby="booking-reference-confirmed-title">
      <h3 id="booking-reference-confirmed-title">已确认参考</h3>
      <ul>
        <li v-for="reference in state.confirmed" :key="reference.id"><strong>{{ reference.title }}</strong><span>{{ typeLabel(reference.type) }} · {{ reference.sourceName }}</span></li>
      </ul>
    </section>
    <p v-if="state.listError" class="booking-reference-panel__error" role="alert">{{ state.listError }}</p>
  </aside>
</template>

<script setup>
import { computed, onMounted, watch } from 'vue'
import { createBookingReference } from './bookingReference.js'
import { formatDate, formatMoney } from '../itinerary/itineraryFormatters.js'
import './bookingReference.css'

const props = defineProps({
  itinerary: { type: Object, required: true },
  api: { type: Object, required: true },
  disabled: { type: Boolean, default: false },
})
const emit = defineEmits(['close', 'busy-change', 'confirmed'])
const booking = createBookingReference({ itinerary: props.itinerary, api: props.api, uuid: () => crypto.randomUUID() })
const state = booking.state
const requiresOrigin = computed(() => state.query.type === 'TRAIN' || state.query.type === 'FLIGHT')
const blocked = computed(() => props.disabled || state.confirming)
const dayLabel = computed(() => Math.max(0, props.itinerary.days.findIndex((day) => String(day.id) === String(state.query.dayId)) + 1))

const labels = { HOTEL: '酒店', TRAIN: '火车', FLIGHT: '航班' }
const typeLabel = (type) => labels[type] || type
const formatTimestamp = (value) => {
  const instant = new Date(value)
  if (Number.isNaN(instant.getTime())) return '未提供'
  return new Intl.DateTimeFormat('zh-CN', { dateStyle: 'medium', timeStyle: 'short' }).format(instant)
}
const safeUrl = (value) => /^https:\/\//i.test(value || '')
const search = async () => { try { await booking.search() } catch { /* 错误已转为安全文案 */ } }
const confirm = async (candidate) => {
  try {
    await booking.confirmExternal(candidate)
    emit('confirmed')
  } catch { /* 保留命令以支持稳定重试 */ }
}
const confirmManual = async () => {
  try {
    await booking.confirmManual()
    emit('confirmed')
  } catch (error) {
    state.confirmationError = error.message || '手工确认失败。'
  }
}

watch(() => state.confirming, (busy) => emit('busy-change', busy), { immediate: true })
watch(() => [props.itinerary.id, props.itinerary.version], async () => {
  booking.updateItinerary(props.itinerary)
  try { await booking.loadConfirmed() } catch { /* 读取失败仅提示，不影响编辑行程 */ }
})
onMounted(async () => {
  try { await booking.loadConfirmed() } catch { /* 读取失败仅提示，不影响编辑行程 */ }
})
</script>
