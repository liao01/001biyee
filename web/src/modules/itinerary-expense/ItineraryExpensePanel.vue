<template>
  <section class="travel-panel itinerary-expense-panel" aria-labelledby="expense-title" :aria-busy="loading || saving">
    <header class="expense-panel-header">
      <div>
        <h2 id="expense-title">预算与费用</h2>
        <p>仅计算结算建议，不会发起付款。</p>
      </div>
      <button class="travel-secondary-button" type="button" :disabled="saving" @click="emit('close')">收起</button>
    </header>
    <p v-if="loading" role="status">正在读取行程费用…</p>
    <div v-if="loadError" role="alert">
      <p>{{ loadError }}</p>
      <button type="button" class="travel-secondary-button" @click="load(true)">重新读取</button>
    </div>
    <p v-if="notice" role="status">{{ notice }}</p>

    <template v-if="overview">
      <div class="expense-panel-grid">
        <section aria-labelledby="expense-totals-title">
          <h3 id="expense-totals-title">分类汇总</h3>
          <p v-if="!overview.totals.length">还没有费用记录。</p>
          <ul v-else class="expense-rows">
            <li v-for="total in overview.totals" :key="[total.currency, total.type, total.category, total.visibility].join(':')">
              <span>{{ typeLabel(total.type) }} · {{ categoryLabel(total.category) }} · {{ visibilityLabel(total.visibility) }}</span>
              <strong>{{ total.amount }} {{ total.currency }}</strong>
            </li>
          </ul>
        </section>
        <section aria-labelledby="expense-settlements-title">
          <h3 id="expense-settlements-title">与我相关的结算建议</h3>
          <p>仅根据你参与或垫付的实际共同费用，按成员双方分别抵消。</p>
          <p v-if="!overview.settlements.length">当前没有需要结算的金额。</p>
          <ul v-else class="expense-rows">
            <li v-for="item in overview.settlements" :key="[item.currency, item.fromMemberId, item.toMemberId].join(':')">
              <span>{{ memberName(item.fromMemberId) }} 向 {{ memberName(item.toMemberId) }} 结算</span>
              <strong>{{ item.amount }} {{ item.currency }}</strong>
            </li>
          </ul>
        </section>
      </div>

      <section aria-labelledby="expense-entries-title">
        <h3 id="expense-entries-title">费用记录</h3>
        <ul v-if="overview.entries.length" class="expense-entries">
          <li v-for="entry in overview.entries" :key="entry.id" class="expense-entry">
            <div class="expense-entry-title">
              <span>{{ categoryLabel(entry.category) }} · {{ typeLabel(entry.type) }} · {{ visibilityLabel(entry.visibility) }}</span>
              <strong>{{ entry.amount }} {{ entry.currency }}</strong>
            </div>
            <p v-if="entry.description">{{ entry.description }}</p>
            <p>付款成员 {{ memberName(entry.paidByMemberId) }}</p>
            <ul v-if="entry.shares.length" class="expense-shares" aria-label="成员分摊金额">
              <li v-for="share in entry.shares" :key="share.memberId">
                <span>{{ memberName(share.memberId) }}</span><span>{{ share.amount }} {{ entry.currency }}</span>
              </li>
            </ul>
            <div v-if="entry.paidByMemberId === memberId" class="expense-entry-actions">
              <button v-if="writable && !disabled && overview.writableTypes.includes(entry.type)"
                class="travel-secondary-button" type="button" data-expense-correct :disabled="saving"
                @click="startCorrection(entry)">更正</button>
              <button v-if="entry.replacesExpenseId" class="travel-secondary-button" type="button" :disabled="historyLoading"
                :aria-expanded="historyFor === entry.id" @click="toggleHistory(entry.id)">更正历史</button>
            </div>
            <template v-if="historyFor === entry.id">
              <p v-if="historyLoading" role="status">正在读取更正历史…</p>
              <p v-if="historyError" role="alert">{{ historyError }}</p>
              <ol v-if="history.length" class="expense-history" aria-label="更正版本">
                <li v-for="version in history" :key="version.id">
                  {{ categoryLabel(version.category) }} · {{ typeLabel(version.type) }} ·
                  {{ visibilityLabel(version.visibility) }} · {{ version.amount }} {{ version.currency }}
                  <p v-if="version.description">{{ version.description }}</p>
                  <ul v-if="version.shares.length" class="expense-shares" aria-label="该版本成员分摊金额">
                    <li v-for="share in version.shares" :key="share.memberId">
                      <span>{{ memberName(share.memberId) }}</span><span>{{ share.amount }} {{ version.currency }}</span>
                    </li>
                  </ul>
                </li>
              </ol>
            </template>
          </li>
        </ul>
        <p v-else>尚未登记预计或实际费用。</p>
      </section>

      <form v-if="writable" :aria-label="correctionId ? '更正行程费用' : '新增行程费用'" @submit.prevent="submit">
        <h3 ref="formHeading" tabindex="-1">{{ correctionId ? '更正行程费用' : '新增行程费用' }}</h3>
        <div v-if="writeError" ref="errorSummary" role="alert" class="expense-error" tabindex="-1">
          <p>{{ writeError }}</p>
          <a v-if="amountInvalid" href="#expense-amount">检查金额</a>
          <a v-if="participantsInvalid" href="#expense-participants">选择参与成员</a>
        </div>
        <p v-if="pendingCurrency && pendingCurrency !== overview.baseCurrency" role="status">
          上次提交结果尚未确认。重试相同费用将继续使用 {{ pendingCurrency }}，修改费用内容后将使用 {{ overview.baseCurrency }}。
        </p>
        <fieldset class="expense-form-fields" :disabled="saving || disabled">
          <legend class="expense-sr-only">费用信息</legend>
          <div class="expense-panel-grid">
            <div class="itinerary-field">
              <label for="expense-type">费用种类</label>
              <select id="expense-type" v-model="draft.type" required>
                <option v-for="type in writableTypes" :key="type.value" :value="type.value">{{ type.label }}</option>
              </select>
            </div>
            <div class="itinerary-field">
              <label for="expense-category">费用类别</label>
              <select id="expense-category" v-model="draft.category" required>
                <option v-for="category in overview.categories" :key="category.value" :value="category.value">{{ category.label }}</option>
              </select>
            </div>
            <div class="itinerary-field">
              <label for="expense-visibility">可见范围</label>
              <select id="expense-visibility" v-model="draft.visibility" required aria-describedby="expense-visibility-help">
                <option v-for="visibility in overview.visibilities" :key="visibility.value" :value="visibility.value">{{ visibility.label }}</option>
              </select>
              <small id="expense-visibility-help">{{ shared ? '仅付款人与参与分摊的行程成员可见。' : '仅你本人可见。' }}</small>
            </div>
            <div class="itinerary-field">
              <label for="expense-amount">金额（{{ overview.baseCurrency }}）</label>
              <input id="expense-amount" v-model.trim="draft.amount" type="text" inputmode="decimal" required
                :aria-invalid="amountInvalid" :aria-describedby="amountInvalid ? 'expense-amount-error' : undefined">
              <small v-if="amountInvalid" id="expense-amount-error">请输入非负金额，最多两位小数。</small>
            </div>
          </div>
          <fieldset v-if="shared" id="expense-participants" class="expense-participant-group"
            :aria-describedby="participantsInvalid ? 'expense-participants-error' : undefined">
            <legend>共同费用参与成员</legend>
            <label v-for="member in overview.participants" :key="member.memberId" class="expense-participant">
              <input v-model="draft.participantMemberIds" type="checkbox" :value="member.memberId">
              <span>{{ member.displayName || memberName(member.memberId) }}</span>
            </label>
            <p v-if="participantsInvalid" id="expense-participants-error">至少选择一名参与成员。</p>
          </fieldset>
          <div class="itinerary-field">
            <label for="expense-description">说明（可选）</label>
            <input id="expense-description" v-model.trim="draft.description" type="text" maxlength="200">
          </div>
          <p>付款成员 {{ memberName(memberId) }}</p>
          <div class="expense-entry-actions">
            <button type="submit" class="travel-primary-button">{{ saving ? '正在保存…' : '保存费用' }}</button>
            <button v-if="correctionId" type="button" class="travel-secondary-button" @click="resetDraft">取消更正</button>
          </div>
        </fieldset>
      </form>
      <p v-else>当前行程状态或成员权限仅允许查看费用。</p>
    </template>
  </section>
</template>

<script setup>
import { computed, inject, nextTick, onMounted, onUnmounted, reactive, ref } from 'vue'
import { itineraryExpenseHttp, itineraryExpenseHttpKey } from './itineraryExpenseHttp.js'

const props = defineProps({
  itineraryId: { type: String, required: true },
  memberId: { type: String, required: true },
  disabled: Boolean,
  api: Object,
})
const emit = defineEmits(['close'])
const injectedApi = inject(itineraryExpenseHttpKey, itineraryExpenseHttp)
const api = props.api || injectedApi

const overview = ref(null)
const loading = ref(false)
const saving = ref(false)
const loadError = ref('')
const writeError = ref('')
const amountInvalid = ref(false)
const participantsInvalid = ref(false)
const notice = ref('')
const correctionId = ref(null)
const historyFor = ref(null)
const historyLoading = ref(false)
const historyError = ref('')
const history = ref([])
const errorSummary = ref(null)
const formHeading = ref(null)
const draft = reactive({ type: '', category: '', visibility: '', amount: '', description: '', participantMemberIds: [] })
const pendingCurrency = ref(null)
let pendingCommand = null
let loadVersion = 0
let active = true
let initialized = false

const writable = computed(() => Boolean(overview.value?.writableTypes.length))
const writableTypes = computed(() =>
  overview.value?.types.filter((type) => overview.value.writableTypes.includes(type.value)) || [],
)
const shared = computed(() => draft.visibility === 'SHARED')
const memberName = (id) => id === props.memberId ? '你'
  : overview.value?.participants.find((member) => member.memberId === id)?.displayName || `成员 ${id}`
const choiceLabel = (choices, value) => choices.find((choice) => choice.value === value)?.label || value
const typeLabel = (value) => choiceLabel(overview.value.types, value)
const categoryLabel = (value) => choiceLabel(overview.value.categories, value)
const visibilityLabel = (value) => choiceLabel(overview.value.visibilities, value)

const resetDraft = () => {
  Object.assign(draft, { type: writableTypes.value[0]?.value || '',
    category: overview.value?.categories[0]?.value || '', visibility: overview.value?.visibilities[0]?.value || '',
    amount: '', description: '', participantMemberIds: [] })
  correctionId.value = null
  pendingCommand = null
  pendingCurrency.value = null
  writeError.value = ''
  amountInvalid.value = false
  participantsInvalid.value = false
}

const load = async (preserveDraft = false) => {
  const version = ++loadVersion
  loading.value = true
  loadError.value = ''
  try {
    const result = await api.overview(props.itineraryId)
    if (!active || version !== loadVersion) return
    overview.value = result
    if (!preserveDraft || !initialized) resetDraft()
    initialized = true
  } catch (error) {
    if (!active || version !== loadVersion) return
    if (error.status === 401 || error.status === 404) overview.value = null
    loadError.value = error.message || '暂时无法读取行程费用。'
  } finally {
    if (active && version === loadVersion) loading.value = false
  }
}
defineExpose({ refresh: () => load(true) })

const startCorrection = async (entry) => {
  resetDraft()
  notice.value = ''
  correctionId.value = entry.id
  const activeIds = new Set(overview.value.participants.map((member) => member.memberId))
  const currentCurrency = overview.value.baseCurrency === entry.currency
  if (!currentCurrency) notice.value = '行程币种已变更，请重新输入更正后的金额。'
  Object.assign(draft, { type: entry.type, category: entry.category, visibility: entry.visibility,
    amount: currentCurrency ? entry.amount : '', description: entry.description,
    participantMemberIds: entry.shares.map((share) => share.memberId).filter((memberId) => activeIds.has(memberId)) })
  await nextTick()
  formHeading.value?.focus()
}

const reportError = async (message) => {
  writeError.value = message
  await nextTick()
  errorSummary.value?.focus()
}
const submit = async () => {
  if (!writable.value || saving.value || props.disabled) return
  notice.value = ''
  writeError.value = ''
  amountInvalid.value = !/^[0-9]{1,12}(\.[0-9]{1,2})?$/.test(draft.amount)
  participantsInvalid.value = shared.value && !draft.participantMemberIds.length
  if (amountInvalid.value || participantsInvalid.value) {
    await reportError('请检查标出的费用信息。')
    return
  }
  const payload = { type: draft.type, category: draft.category, visibility: draft.visibility,
    description: draft.description, amount: draft.amount, currency: overview.value.baseCurrency,
    participantMemberIds: shared.value ? [...draft.participantMemberIds].sort() : [] }
  const key = JSON.stringify([correctionId.value, { ...payload, currency: undefined }])
  if (pendingCommand?.key !== key) {
    pendingCommand = { key, command: { ...payload, commandId: crypto.randomUUID() } }
    pendingCurrency.value = payload.currency
  }
  saving.value = true
  try {
    if (correctionId.value) await api.correct(props.itineraryId, correctionId.value, pendingCommand.command)
    else await api.create(props.itineraryId, pendingCommand.command)
    notice.value = '费用已保存。'
    historyFor.value = null
    await load()
  } catch (error) {
    if (error.status === 401 || error.status === 404) await load(true)
    await reportError(error.message || '保存失败，请重试。')
  } finally {
    saving.value = false
  }
}

const toggleHistory = async (entryId) => {
  history.value = []
  historyError.value = ''
  if (historyFor.value === entryId) {
    historyFor.value = null
    return
  }
  historyFor.value = entryId
  historyLoading.value = true
  try {
    history.value = await api.history(props.itineraryId, entryId)
  } catch (error) {
    historyError.value = error.message || '暂时无法读取更正历史。'
  } finally {
    historyLoading.value = false
  }
}

onMounted(() => load())
onUnmounted(() => { active = false; loadVersion++ })
</script>

<style scoped>
.itinerary-expense-panel {
  display: grid;
  gap: 1.25rem;
  margin-block-end: 1.5rem;
  padding: 1.25rem;
  overflow-wrap: anywhere;
}

.expense-panel-header, .expense-entry-title, .expense-entry-actions, .expense-rows li, .expense-shares li {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: .5rem 1rem;
}

.expense-panel-header, .expense-entry-title, .expense-rows li, .expense-shares li {
  justify-content: space-between;
}

h2, h3, p { margin-block: 0 .5rem; }

.expense-panel-grid {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(min(100%, 15rem), 1fr));
  gap: 1rem;
}

.expense-rows, .expense-entries, .expense-shares {
  list-style: none;
  margin: 0;
  padding: 0;
}

.expense-entry, .expense-rows li {
  border-top: 1px solid var(--travel-color-border);
  padding-block: .75rem;
}

.expense-entry strong, .expense-rows strong, .expense-shares { font-variant-numeric: tabular-nums; }
.expense-entry-actions { margin-block-start: .5rem; }
.expense-history { margin-block: .75rem 0; padding-inline-start: 1.5rem; }
.expense-history > li { margin-block-end: .5rem; }
.expense-form-fields { border: 0; display: grid; gap: .75rem; margin: 0; padding: 0; min-inline-size: 0; }
.expense-participant-group { border: 1px solid var(--travel-color-border); margin: 0; min-inline-size: 0; }
.expense-participant { display: flex; align-items: center; gap: .5rem; min-height: 44px; }
button { min-height: 44px; }
.expense-sr-only { position: absolute; width: 1px; height: 1px; clip-path: inset(50%); overflow: hidden; }
</style>
