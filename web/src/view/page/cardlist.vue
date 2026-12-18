<template>
  <div class="travel-page discovery-page">
    <header class="discovery-heading">
      <h1 class="travel-page__title">发现旅行</h1>
      <nav class="travel-tabs discovery-page__types" aria-label="发现内容类型">
        <button v-for="kind in kinds" :key="kind.key" type="button"
          :class="['travel-tab', { 'is-active': !showRecommendations && contentType === kind.key }]"
          :aria-pressed="!showRecommendations && contentType === kind.key" @click="selectType(kind.key)">{{ kind.label }}</button>
        <button type="button" :class="['travel-tab', { 'is-active': showRecommendations }]"
          :aria-pressed="showRecommendations" @click="selectRecommendations">为你推荐</button>
      </nav>
    </header>
    <div v-if="kindsError" class="travel-empty" role="alert">
      <p>{{ kindsError }}</p><button type="button" :disabled="kindsLoading" @click="loadDiscoveryKinds">{{ kindsLoading ? '正在加载类型…' : '重试加载类型' }}</button>
    </div>
    <RecommendationPanel v-if="showRecommendations" :kinds="discoveryKinds" @open-post="showPostId" />
    <template v-else-if="contentType !== 'post'">
      <p v-if="discoveryLoading && !discoveryItems.length" class="travel-empty" role="status">正在查找旅行灵感…</p>
      <div v-else-if="discoveryError" class="travel-empty" role="alert">
        <p>{{ discoveryError }}</p><button type="button" @click="loadDiscovery()">重试</button>
      </div>
      <p v-else-if="!discoveryItems.length && !nextCursor" class="travel-empty">没有找到相关内容，换个关键词试试。</p>
      <section v-else aria-label="发现结果" class="discovery-results">
        <article v-for="item in discoveryItems" :key="item.id" class="discovery-result">
          <h2>{{ item.title }}</h2>
          <p v-if="activeKind?.hasSource">来自公开行程：{{ item.sourceTitle }}</p>
          <p v-else-if="item.destinations?.length">{{ item.destinations.join(' · ') }}</p>
          <button v-if="activeKind?.opensPost" type="button" @click="showPostDetail(item)">查看游记</button>
          <router-link v-else :to="{ name: 'public-itinerary', params: { publicId: item.id.slice(0, 36) } }">查看公开行程</router-link>
        </article>
      </section>
      <button v-if="nextCursor && !discoveryError" type="button" :disabled="discoveryLoading" @click="loadDiscovery(true)">
        {{ discoveryLoading ? '正在加载…' : '加载更多' }}
      </button>
    </template>
    <template v-else>
    <div class="travel-tabs discovery-page__tabs" aria-label="内容分类">
      <button
        v-for="tab in tabs"
        :key="tab.key"
        :class="['travel-tab', { 'is-active': activeTabKey === tab.key }]"
        type="button"
        :aria-pressed="activeTabKey === tab.key"
        @click="selectTab(tab)"
      >
        {{ tab.label }}
      </button>
    </div>

    <div v-if="loading" class="travel-empty">正在整理旅行灵感…</div>
    <div v-else-if="postError" class="travel-empty" role="alert">
      <p>{{ postError }}</p><button type="button" @click="loadPosts(searchStore.keyword)">重试加载帖子</button>
    </div>
    <div v-else-if="!postPreviews.length" class="travel-empty">
      <CompassOutlined />
      <p>暂时没有找到相关旅行记录，换个关键词试试。</p>
    </div>
    <section v-else class="discovery-grid" aria-label="旅行帖子列表">
      <PostPreview
        v-for="item in postPreviews"
        :key="item.id"
        :post="item"
        compact
        @open="showPostDetail"
      />
    </section>
    </template>

    <PostDetail v-model:open="detailOpen" :post-id="selectedPostId" />
  </div>
</template>

<script setup>
import { computed, ref, onMounted, onBeforeUnmount, watch } from 'vue'
import { CompassOutlined } from '@ant-design/icons-vue'
import PostDetail from "../../modules/post-detail/PostDetail.vue"
import PostPreview from '../../components/travel/PostPreview.vue'
import RecommendationPanel from '../../modules/recommendation/RecommendationPanel.vue'
import { toPostPreview } from '../../components/travel/postPreviewAdapter.js'
import { buildDiscoveryParams, fetchPostCategories } from '../../api/postCategories.js'
import axios from "axios"
import {notification} from "ant-design-vue"
import { useSearchStore } from "../../store/search.js"
import { BASE_URL } from "../../utils/baseUrl";

const selectedPostId = ref(null)
const detailOpen = ref(false)
const baseUrl = BASE_URL+'/lyw'
const postPreviews = ref([])
const loading = ref(false)
const postError = ref('')
let postRequestSequence = 0
const activeTabKey = ref('RECOMMENDED')
const contentType = ref('post')
const showRecommendations = ref(false)
const discoveryKinds = ref([])
const kindsError = ref('')
const kindsLoading = ref(false)
const kinds = computed(() => [{ key: 'post', label: '社区帖子' },
  ...discoveryKinds.value.map(kind => ({ ...kind, key: kind.code }))])
const activeKind = computed(() => kinds.value.find(kind => kind.key === contentType.value))
const discoveryItems = ref([])
const nextCursor = ref(null)
const discoveryLoading = ref(false)
const discoveryError = ref('')
let requestSequence = 0
let disposed = false
const categoryOptions = ref([])
const viewTabs = [
  { key: 'RECOMMENDED', label: '推荐', view: 'RECOMMENDED' },
  { key: 'LATEST', label: '最新', view: 'LATEST' },
]
const tabs = computed(() => [
  ...viewTabs,
  ...categoryOptions.value.map(category => ({
    key: category.code,
    label: category.name,
    categoryCode: category.code,
  })),
])

const searchStore = useSearchStore()

const releaseCursor = (cursor) => {
  if (cursor) axios.delete(`${baseUrl}/web/discovery/cursor`, { data: { cursor } }).catch(() => {})
}

const loadDiscovery = async (append = false) => {
  const sequence = ++requestSequence
  const cursor = append ? nextCursor.value : null
  if (!append) { releaseCursor(nextCursor.value); discoveryItems.value = []; nextCursor.value = null }
  discoveryLoading.value = true
  discoveryError.value = ''
  try {
    const params = { type: contentType.value, keyword: searchStore.keyword || '', limit: 20 }
    if (cursor) params.cursor = cursor
    const { data } = await axios.get(`${baseUrl}/web/discovery`, { params })
    if (sequence !== requestSequence) { releaseCursor(data?.content?.nextCursor); return }
    if (!data.success) throw new Error('搜索服务暂时不可用，请稍后重试。')
    discoveryItems.value = append ? [...discoveryItems.value, ...data.content.items] : data.content.items
    nextCursor.value = data.content.nextCursor
  } catch (error) {
    releaseCursor(cursor)
    if (sequence === requestSequence) {
      nextCursor.value = null
      discoveryError.value = error.response?.status === 410 ? '搜索结果已过期，请重新搜索。' : '搜索服务暂时不可用，请稍后重试。'
    }
  } finally {
    if (sequence === requestSequence) discoveryLoading.value = false
  }
}
const selectType = (type) => {
  showRecommendations.value = false
  contentType.value = type
  if (type === 'post') { requestSequence++; releaseCursor(nextCursor.value); nextCursor.value = null; loadPosts(searchStore.keyword) }
  else loadDiscovery()
}
const selectRecommendations = () => {
  requestSequence++; releaseCursor(nextCursor.value); nextCursor.value = null
  showRecommendations.value = true
}

const activeTab = () => tabs.value.find(tab => tab.key === activeTabKey.value) || viewTabs[0]

const loadPosts = async (keyword = '') => {
  const sequence = ++postRequestSequence
  loading.value = true
  postError.value = ''
  try {
    const url = keyword ? `${baseUrl}/web/post/post-search` : `${baseUrl}/web/post/post-findAll`
    const params = keyword ? { keyword } : buildDiscoveryParams(activeTab())
    const { data } = await axios.get(url, { params })
    if (disposed || sequence !== postRequestSequence) return
    if (data.success) {
      postPreviews.value = (data.content || []).map(post => toPostPreview(post, { baseUrl }))
    } else {
      postError.value = '帖子加载失败，请重试。'
    }
  } catch (e) {
    if (!disposed && sequence === postRequestSequence) postError.value = '帖子加载失败，请重试。'
  } finally {
    if (!disposed && sequence === postRequestSequence) loading.value = false
  }
}

const loadCategories = async () => {
  try {
    const categories = await fetchPostCategories(axios, baseUrl)
    if (!disposed) categoryOptions.value = categories
  } catch (error) {
    if (!disposed) notification.error({ description: error.message || '分类加载失败' })
  }
}

const loadDiscoveryKinds = async () => {
  kindsLoading.value = true
  try {
    const { data } = await axios.get(`${baseUrl}/web/discovery/types`)
    if (disposed) return
    if (!data.success || !Array.isArray(data.content)) throw new Error('invalid discovery types')
    discoveryKinds.value = data.content
    kindsError.value = ''
  } catch (error) {
    if (!disposed) kindsError.value = '发现类型加载失败，请重试。'
  } finally {
    if (!disposed) kindsLoading.value = false
  }
}

const selectTab = (tab) => {
  activeTabKey.value = tab.key
  loadPosts(searchStore.keyword)
}

onMounted(() => {
  loadDiscoveryKinds()
  loadCategories()
  loadPosts()
})
onBeforeUnmount(() => { disposed = true; postRequestSequence++; requestSequence++; releaseCursor(nextCursor.value); nextCursor.value = null })
watch(() => searchStore.keyword, (newKeyword) => {
  if (showRecommendations.value) return
  if (contentType.value === 'post') loadPosts(newKeyword)
  else loadDiscovery()
})

const showPostDetail = (item) => {
  selectedPostId.value = item.id || item.raw?.postId
  detailOpen.value = true
}
const showPostId = (id) => { selectedPostId.value = id; detailOpen.value = true }
</script>

<style scoped>
.discovery-heading {
  align-items: center;
  display: flex;
  flex-wrap: wrap;
  gap: 16px;
  justify-content: space-between;
  margin-bottom: 20px;
}

.discovery-page__types { border: 0; gap: 20px; }
.discovery-page__tabs { border: 0; gap: 6px; margin-bottom: 24px; }
.discovery-page__tabs .travel-tab { border-radius: 24px; padding: 9px 17px; font-size: 14px; }
.discovery-page__tabs .travel-tab::after { display: none; }
.discovery-page__tabs .is-active { background: var(--travel-color-brand-strong); color: white; }

.discovery-results { display: grid; grid-template-columns: repeat(auto-fit, minmax(min(100%, 240px), 1fr)); gap: 16px; }
.discovery-result { border: 1px solid var(--travel-color-border, #ddd); border-radius: 12px; padding: 20px; }
.discovery-result h2 { font-size: 18px; overflow-wrap: anywhere; }

.discovery-grid {
  column-count: 4;
  column-gap: 20px;
}

.travel-empty :deep(.anticon) {
  color: var(--travel-color-brand);
  font-size: 28px;
}

@media (max-width: 1239px) {
  .discovery-grid {
    column-count: 3;
  }
}

@media (max-width: 959px) {
  .discovery-grid {
    column-count: 2;
  }
}

@media (max-width: 600px) {
  .discovery-heading { gap: 6px; margin-bottom: 12px; }
  .discovery-grid { column-gap: 12px; }
  .discovery-page__tabs .travel-tab { padding: 8px 12px; }
}

@media (max-width: 359px) {
  .discovery-grid { column-count: 1; }
}
</style>
