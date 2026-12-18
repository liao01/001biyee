<template>
  <div class="travel-page content-list-page">
    <header class="travel-page__header">
      <div>
        <h1 class="travel-page__title">{{ title }}</h1>
        <p v-if="subtitle" class="travel-page__subtitle">{{ subtitle }}</p>
      </div>
      <input v-if="posts?.length" v-model="keyword" class="list-search" type="search"
        :aria-label="'搜索' + title" :placeholder="'搜索' + title">
    </header>

    <div v-if="loading" class="travel-empty">{{ loadingText }}</div>
    <div v-else-if="!hasContent" class="travel-empty">{{ emptyText }}</div>
    <p v-else-if="usesPostPreviews && !visiblePosts.length" class="travel-empty">没有匹配的旅行记录。</p>
    <section v-else-if="usesPostPreviews" class="travel-feed" :aria-label="listLabel">
      <PostPreview compact
        v-for="post in visiblePosts"
        :key="post.id"
        :post="post"
        @open="openPostDetail"
      />
    </section>
    <slot v-else />

    <PostDetail v-if="usesPostPreviews" v-model:open="detailOpen" :post-id="selectedPostId" />
  </div>
</template>

<script setup>
import { computed, ref } from 'vue'

import PostDetail from '../../modules/post-detail/PostDetail.vue'
import PostPreview from './PostPreview.vue'

const props = defineProps({
  title: { type: String, required: true },
  subtitle: { type: String, default: '' },
  loading: { type: Boolean, default: false },
  loadingText: { type: String, default: '正在加载旅行内容…' },
  emptyText: { type: String, required: true },
  listLabel: { type: String, default: '帖子列表' },
  posts: { type: Array, default: null },
  hasCustomContent: { type: Boolean, default: false },
})

const usesPostPreviews = computed(() => Array.isArray(props.posts))
const hasContent = computed(() => (
  usesPostPreviews.value ? props.posts.length > 0 : props.hasCustomContent
))

const keyword = ref('')
const visiblePosts = computed(() => {
  const query = keyword.value.trim().toLowerCase()
  if (!query) return props.posts
  return props.posts.filter(post => [post.title, post.author, post.raw?.postContent]
    .some(value => value?.toLowerCase().includes(query)))
})

const selectedPostId = ref(null)
const detailOpen = ref(false)

const openPostDetail = (post) => {
  selectedPostId.value = post.id
  detailOpen.value = true
}
</script>

<style scoped>
.list-search { min-width: 0; width: min(100%, 290px); background: var(--travel-color-bg-subtle); border: 0; border-radius: 24px; padding: 12px 18px; }
</style>
