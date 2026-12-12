<template>
  <section class="travel-panel itinerary-compact-form publication-panel" aria-labelledby="publication-title">
    <div class="itinerary-section-heading">
      <h2 id="publication-title">公开与分享</h2>
      <span v-if="ready">{{ publicId ? '已公开' : '私有' }}</span>
    </div>
    <p v-if="loading" role="status">正在读取公开状态…</p>
    <p v-if="error" class="itinerary-operation-error" role="alert">{{ error }}</p>
    <p v-if="notice" role="status">{{ notice }}</p>
    <button v-if="!ready && !loading" class="travel-secondary-button" type="button" @click="load">重试</button>
    <div v-if="ready && publicId" class="itinerary-inline-actions">
      <RouterLink class="travel-secondary-button" :to="{ name: 'public-itinerary', params: { publicId } }">
        查看公开行程
      </RouterLink>
      <button class="travel-secondary-button" type="button" :disabled="disabled || busy" @click="withdraw">撤回公开</button>
    </div>
    <template v-if="ready">
      <button v-if="!review" class="travel-primary-button" type="button" :disabled="disabled || busy" @click="reviewLatest">
        {{ publicId ? '更新公开内容' : '预览并公开' }}
      </button>
      <form v-else aria-label="确认公开内容" @submit.prevent="save(true)">
        <p>以下名称和计划日期、安排时间会发布到公开页。请删去姓名、地址等不宜公开的文字。私人备注、费用和精确地点不会发布。</p>
        <p v-if="publicId">更新后会生成新的公开链接，旧链接随即失效。</p>
        <p>{{ formatDateRange(review.startDate, review.endDate) }} · {{ review.timeZone }}</p>
        <fieldset class="publication-panel__fields" :disabled="disabled || busy">
          <div class="itinerary-field">
            <label for="publication-plan-title">公开标题</label>
            <input id="publication-plan-title" v-model.trim="review.labels.title" maxlength="100" required>
          </div>
          <div v-for="(_, index) in review.labels.destinationNames" :key="index" class="itinerary-field">
            <label :for="`publication-destination-${index}`">公开目的地 {{ index + 1 }}</label>
            <input :id="`publication-destination-${index}`" v-model.trim="review.labels.destinationNames[index]" maxlength="100" required>
          </div>
          <div v-for="(item, index) in review.items" :key="index" class="itinerary-field">
            <label :for="`publication-item-${index}`">
              公开安排 {{ index + 1 }} · {{ formatDate(item.date) }}{{ item.time ? ` · ${item.time}` : '' }}
            </label>
            <input :id="`publication-item-${index}`" v-model.trim="review.labels.itemTitles[index]" maxlength="120" required>
          </div>
          <label class="publication-panel__confirm">
            <input v-model="review.confirmed" type="checkbox" required>
            我已核对这些内容，同意其他用户查看并复制。
          </label>
        </fieldset>
        <p v-if="stale" role="status">行程已有新版本，请再次预览后发布。</p>
        <div class="itinerary-inline-actions">
          <button v-if="stale" class="travel-secondary-button" type="button" :disabled="busy" @click="reviewLatest">预览最新版本</button>
          <button v-else class="travel-primary-button" type="submit" :disabled="disabled || busy || !review.confirmed">
            {{ busy ? '正在发布…' : '确认公开' }}
          </button>
          <button class="travel-secondary-button" type="button" :disabled="busy" @click="review = null">取消</button>
        </div>
      </form>
    </template>
  </section>
</template>

<script setup>
import { computed, inject, onMounted, ref } from 'vue'
import { formatDate, formatDateRange } from './itineraryFormatters.js'
import { itineraryHttp, itineraryHttpKey } from './itineraryHttp.js'

const props = defineProps({
  itinerary: { type: Object, required: true },
  disabled: { type: Boolean, default: false },
})
const emit = defineEmits(['busy', 'changed'])
const api = inject(itineraryHttpKey, itineraryHttp)
const publicId = ref(null)
const loading = ref(false)
const ready = ref(false)
const busy = ref(false)
const error = ref('')
const notice = ref('')
const review = ref(null)
const stale = computed(() => review.value && review.value.version !== props.itinerary.version)
let pendingCommand

const load = async () => {
  loading.value = true
  error.value = ''
  try {
    const status = await api.publicationStatus(props.itinerary.id)
    publicId.value = status.publicId
    ready.value = true
  } catch {
    ready.value = false
    error.value = '暂时无法读取公开状态，请重试。'
  } finally {
    loading.value = false
  }
}

const reviewLatest = () => {
  const { title, version, startDate, endDate, timeZone, destinations, days } = props.itinerary
  const items = days.flatMap(({ date, items }) => items.map((item) => ({
    date, time: item.startTime ? `${item.startTime.slice(0, 5)}–${item.endTime.slice(0, 5)}` : '', title: item.title,
  })))
  review.value = {
    version, startDate, endDate, timeZone, items, confirmed: false,
    labels: { title, destinationNames: destinations.map(({ name }) => name), itemTitles: items.map(({ title }) => title) },
  }
}

const save = async (published) => {
  if (busy.value || props.disabled || (published && (!review.value?.confirmed || stale.value))) return
  const expectedVersion = published ? review.value.version : props.itinerary.version
  const payload = published ? { published, labels: review.value.labels } : { published }
  const key = JSON.stringify({ expectedVersion, payload })
  if (pendingCommand?.key !== key) pendingCommand = { key, commandId: crypto.randomUUID() }
  busy.value = true
  emit('busy', true)
  error.value = ''
  notice.value = ''
  try {
    const result = await api.setPublication(props.itinerary.id, { expectedVersion, payload, commandId: pendingCommand.commandId })
    pendingCommand = undefined
    review.value = null
    if (result?.pendingReview) {
      notice.value = '已提交人工审核，审核通过前不会更新公开内容。'
      return
    }
    emit('changed')
    await load()
  } catch (cause) {
    error.value = cause.status === 409 ? '行程已更新，请重新加载行程后再操作。' : '未能更新公开状态，请重试。'
  } finally {
    busy.value = false
    emit('busy', false)
  }
}

const withdraw = () => {
  if (window.confirm('撤回后公开链接将失效。其他用户此前创建的草稿会保留。')) void save(false)
}

onMounted(load)
</script>

<style scoped>
.publication-panel form,
.publication-panel__fields {
  display: grid;
  gap: var(--travel-space-3);
  margin-top: var(--travel-space-3);
}

.publication-panel__fields {
  margin-inline: 0;
  padding: 0;
  border: 0;
  min-width: 0;
}

.publication-panel__confirm {
  display: flex;
  align-items: center;
  gap: var(--travel-space-2);
  min-height: 44px;
}

.publication-panel > .itinerary-inline-actions {
  margin-top: var(--travel-space-3);
}
</style>
