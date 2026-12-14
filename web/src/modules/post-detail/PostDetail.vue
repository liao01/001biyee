<template>
  <div
    v-if="open"
    class="post-detail-backdrop"
    @click.self="emit('update:open', false)"
  >
    <section
      class="post-detail"
      role="dialog"
      aria-modal="true"
      aria-labelledby="post-detail-title"
    >
      <button
        class="post-detail__close"
        type="button"
        aria-label="关闭帖子详情"
        @click="emit('update:open', false)"
      >
        <CloseOutlined />
      </button>

      <div v-if="loading" class="post-detail__state">加载中…</div>

      <div v-else-if="errorMessage" class="post-detail__state" role="alert">
        <p>{{ errorMessage }}</p>
        <button class="travel-primary-button" type="button" aria-label="重试帖子详情" @click="loadDetail">重试</button>
      </div>

      <article v-else-if="detail" class="post-detail__layout post-detail__layout--two-column">
        <section v-if="detail.images?.length" class="post-detail__gallery" aria-label="旅行图片">
          <div class="post-detail__gallery-main">
            <img
              :src="detail.images[activeImageIndex]"
              :alt="`${detail.post.title} 图片 ${activeImageIndex + 1}`"
            >
            <template v-if="detail.images.length > 1">
              <button class="post-detail__gallery-control post-detail__gallery-control--previous" type="button" aria-label="上一张图片" @click="showPreviousImage">
                <LeftOutlined />
              </button>
              <button class="post-detail__gallery-control post-detail__gallery-control--next" type="button" aria-label="下一张图片" @click="showNextImage">
                <RightOutlined />
              </button>
            </template>
          </div>
          <div v-if="detail.images.length > 1" class="post-detail__gallery-footer">
            <span>{{ activeImageIndex + 1 }} / {{ detail.images.length }}</span>
            <div class="post-detail__gallery-dots" aria-label="选择图片">
              <button
                v-for="(_, index) in detail.images"
                :key="index"
                type="button"
                :class="{ 'is-active': activeImageIndex === index }"
                :aria-label="`查看第 ${index + 1} 张图片`"
                :aria-pressed="activeImageIndex === index"
                @click="activeImageIndex = index"
              />
            </div>
          </div>
        </section>
        <div v-else class="post-detail__gallery post-detail__gallery--empty">
          <span>这篇旅行记录暂未添加图片</span>
        </div>

        <main class="post-detail__reader">
          <header class="post-detail__heading">
            <span class="post-detail__back-label">{{ detail.post.categoryName || '待分类' }}</span>
            <h2 id="post-detail-title">{{ detail.post.title }}</h2>

            <div class="post-detail__byline">
              <div class="post-detail__byline-meta">
                <button
                  type="button"
                  class="post-detail__author"
                  :aria-label="`查看作者 ${detail.author.name}`"
                  @click="navigation.openAuthor(detail.author.id)"
                >
                  <img
                    v-if="detail.author.avatar"
                    :src="detail.author.avatar"
                    :alt="`${detail.author.name}的头像`"
                  >
                  <span>{{ detail.author.name }}</span>
                </button>
                <time v-if="detail.post.postTime" :datetime="detail.post.postTime">
                  {{ formatDisplayDate(detail.post.postTime) }}
                </time>
              </div>
              <div class="post-detail__byline-actions">
                <div class="post-detail__interactions">
                  <button type="button" aria-label="点赞" :aria-pressed="viewerState?.liked ?? false" :disabled="likePending" @click="handleLike">
                    <HeartOutlined />
                    <span>点赞</span>
                    <strong>{{ detail.interactionCounts.like }}</strong>
                  </button>
                  <button type="button" aria-label="收藏" :aria-pressed="viewerState?.favorited ?? false" :disabled="favoritePending" @click="handleFavorite">
                    <StarOutlined />
                    <span>收藏</span>
                    <strong>{{ detail.interactionCounts.favorite }}</strong>
                  </button>
                </div>
                <button
                  v-if="!viewerState?.selfAuthor"
                  class="post-detail__follow"
                  type="button"
                  aria-label="关注作者"
                  :aria-pressed="viewerState?.followed ?? false"
                  :disabled="followPending"
                  @click="handleFollow"
                >{{ viewerState?.followed ? '已关注' : '关注' }}</button>
              </div>
            </div>
            <ReportAction v-if="viewerState && !viewerState.selfAuthor" :key="viewerState.viewerId + ':' + postId" :target="{ postId: String(postId) }" />
          </header>

          <p v-if="viewerStateUnavailable || interactionMessage" class="post-detail__status" role="status">
            {{ interactionMessage || '登录后可查看个人互动状态' }}
          </p>

          <div class="post-detail__copy">
            <h3>旅行正文</h3>
            <p>{{ detail.post.description }}</p>
          </div>

          <section class="post-detail__comments" aria-labelledby="post-detail-comments-title">
            <div class="post-detail__section-heading">
              <h3 id="post-detail-comments-title">评论</h3>
              <span>{{ detail.comments.length }} 条讨论</span>
            </div>
            <div v-if="viewerState" class="post-detail__comment-form">
              <textarea v-model="commentDraft" aria-label="添加评论内容" placeholder="说说你的旅行感受…" />
              <button
                class="travel-primary-button"
                type="button"
                aria-label="发布评论"
                :disabled="commentPending || !commentDraft.trim()"
                @click="handleCreateComment"
              >发布</button>
            </div>
            <p v-if="commentMessage" role="alert" aria-label="评论操作反馈">{{ commentMessage }}</p>
            <ul class="post-detail__comment-list">
              <li v-for="comment in detail.comments" :key="comment.id" :data-comment-id="comment.id">
                <img v-if="comment.avatar" :src="comment.avatar" :alt="`${comment.membername}的头像`">
                <div class="post-detail__comment-content">
                  <div class="post-detail__comment-meta">
                    <strong>{{ comment.membername }}</strong>
                  </div>
                  <span>{{ comment.commentContent }}</span>
                  <ReportAction v-if="viewerState && !ownsComment(comment)" :key="viewerState.viewerId + ':' + comment.id + ':' + comment.commentContent" :target="{ commentId: String(comment.id) }" />
                  <div v-if="editingCommentId === String(comment.id)" class="post-detail__comment-edit">
                    <textarea v-model="editCommentDraft" :aria-label="`编辑评论内容 ${comment.id}`" />
                    <button type="button" :aria-label="`保存评论 ${comment.id}`" :disabled="commentPendingId !== null || !editCommentDraft.trim()" @click="handleUpdateComment(comment)">保存</button>
                    <button type="button" :aria-label="`取消编辑评论 ${comment.id}`" :disabled="commentPendingId !== null" @click="cancelCommentEdit">取消</button>
                  </div>
                  <div v-if="ownsComment(comment)" class="post-detail__comment-actions">
                    <button v-if="editingCommentId !== String(comment.id)" type="button" :aria-label="`编辑评论 ${comment.id}`" :disabled="commentPendingId !== null" @click="startCommentEdit(comment)">编辑</button>
                    <button type="button" :aria-label="`删除评论 ${comment.id}`" :disabled="commentPendingId !== null" @click="handleDeleteComment(comment)">删除</button>
                  </div>
                </div>
              </li>
            </ul>
          </section>
        </main>
      </article>
    </section>
  </div>
</template>

<script setup>
import ReportAction from '../governance/ReportAction.vue'
import { inject, ref, watch } from 'vue'
import { v4 as uuidv4 } from 'uuid'
import { CloseOutlined, HeartOutlined, LeftOutlined, RightOutlined, StarOutlined } from '@ant-design/icons-vue'

import { postDetailHttp, postDetailHttpKey } from './postDetailHttp.js'
import { postDetailNavigationKey } from './postDetailNavigation.js'

const props = defineProps({
  open: {
    type: Boolean,
    required: true,
  },
  postId: {
    type: [String, Number],
    default: null,
  },
})
const emit = defineEmits(['update:open'])

const http = inject(postDetailHttpKey, postDetailHttp)
const navigation = inject(postDetailNavigationKey, { openAuthor: () => {} })
const detail = ref(null)
const activeImageIndex = ref(0)
const viewerState = ref(null)
const viewerStateUnavailable = ref(false)
const interactionMessage = ref('')
const likePending = ref(false)
const favoritePending = ref(false)
const followPending = ref(false)
const commentDraft = ref('')
const commentPending = ref(false)
const commentMessage = ref('')
const editingCommentId = ref(null)
const editCommentDraft = ref('')
const commentPendingId = ref(null)
const loading = ref(false)
const errorMessage = ref('')
let requestVersion = 0

const formatDisplayDate = (value) => {
  if (!value) return ''
  const date = new Date(value)
  return Number.isNaN(date.getTime()) ? value : date.toLocaleDateString('zh-CN', {
    year: 'numeric',
    month: 'long',
    day: 'numeric',
  })
}

const resetPostState = () => {
  loading.value = false
  errorMessage.value = ''
  detail.value = null
  activeImageIndex.value = 0
  viewerState.value = null
  viewerStateUnavailable.value = false
  interactionMessage.value = ''
  likePending.value = false
  favoritePending.value = false
  followPending.value = false
  commentDraft.value = ''
  commentPending.value = false
  commentMessage.value = ''
  editingCommentId.value = null
  editCommentDraft.value = ''
  commentPendingId.value = null
}

const requestLogin = () => {
  interactionMessage.value = '请先登录后再互动'
  window.showLogin?.()
}

const runViewerMutation = async ({ pending, currentActive, write, apply, failureMessage }) => {
  if (!viewerState.value) {
    requestLogin()
    return
  }
  if (pending.value) return

  const currentRequestVersion = requestVersion
  pending.value = true
  interactionMessage.value = ''
  try {
    const result = await write(!currentActive())
    if (currentRequestVersion !== requestVersion) return
    apply(result)
  } catch {
    if (currentRequestVersion === requestVersion) {
      interactionMessage.value = failureMessage
    }
  } finally {
    if (currentRequestVersion === requestVersion) pending.value = false
  }
}

const handleLike = () => runViewerMutation({
  pending: likePending,
  currentActive: () => viewerState.value.liked,
  write: (active) => http.setLike(props.postId, active),
  apply: (result) => {
    viewerState.value.liked = result.active
    detail.value.interactionCounts.like = result.count
  },
  failureMessage: '点赞失败，请重试',
})

const handleFavorite = () => runViewerMutation({
  pending: favoritePending,
  currentActive: () => viewerState.value.favorited,
  write: (active) => http.setFavorite(props.postId, active),
  apply: (result) => {
    viewerState.value.favorited = result.active
    detail.value.interactionCounts.favorite = result.count
  },
  failureMessage: '收藏失败，请重试',
})

const handleFollow = () => {
  if (viewerState.value?.selfAuthor) return
  return runViewerMutation({
    pending: followPending,
    currentActive: () => viewerState.value.followed,
    write: (active) => http.setFollow(props.postId, active),
    apply: (result) => {
      viewerState.value.followed = result.followed
    },
    failureMessage: '关注失败，请重试',
  })
}

const showPreviousImage = () => {
  const imageCount = detail.value?.images?.length || 0
  if (!imageCount) return
  activeImageIndex.value = (activeImageIndex.value - 1 + imageCount) % imageCount
}

const showNextImage = () => {
  const imageCount = detail.value?.images?.length || 0
  if (!imageCount) return
  activeImageIndex.value = (activeImageIndex.value + 1) % imageCount
}

const handleCreateComment = async () => {
  const content = commentDraft.value.trim()
  if (!viewerState.value || !content || commentPending.value) return

  const currentRequestVersion = requestVersion
  commentPending.value = true
  commentMessage.value = ''
  try {
    const key = `${viewerState.value.viewerId}:${props.postId}:${content}`
    if (!createCommentAttempt || createCommentAttempt.key !== key) createCommentAttempt = { key, id: uuidv4() }
    const comment = await http.createComment(props.postId, content, createCommentAttempt.id)
    if (currentRequestVersion !== requestVersion) return
    createCommentAttempt = null
    if (comment.pendingReview) commentMessage.value = '评论已提交审核，通过后公开。'
    else detail.value.comments.push(comment)
    commentDraft.value = ''
  } catch {
    if (currentRequestVersion === requestVersion) {
      commentMessage.value = '评论发布失败，请重试'
    }
  } finally {
    if (currentRequestVersion === requestVersion) commentPending.value = false
  }
}

const ownsComment = (comment) => viewerState.value
  && String(comment.userId) === String(viewerState.value.viewerId)

const startCommentEdit = (comment) => {
  editingCommentId.value = String(comment.id)
  editCommentDraft.value = comment.commentContent
  commentMessage.value = ''
}

const cancelCommentEdit = () => {
  editingCommentId.value = null
  editCommentDraft.value = ''
  updateCommentAttempt = null
}

let createCommentAttempt = null
let updateCommentAttempt = null

const handleUpdateComment = async (comment) => {
  const content = editCommentDraft.value.trim()
  if (!ownsComment(comment) || !content || commentPendingId.value !== null) return

  const currentRequestVersion = requestVersion
  commentPendingId.value = String(comment.id)
  commentMessage.value = ''
  try {
    const key = `${viewerState.value.viewerId}:${comment.id}:${content}`
    if (!updateCommentAttempt || updateCommentAttempt.key !== key) updateCommentAttempt = { key, id: uuidv4() }
    const updated = await http.updateComment(comment.id, content, updateCommentAttempt.id)
    if (currentRequestVersion !== requestVersion) return
    updateCommentAttempt = null
    if (updated.pendingReview) commentMessage.value = '修改已提交审核，原评论在审核通过前保持不变。'
    else {
      const index = detail.value.comments.findIndex((item) => String(item.id) === String(updated.id))
      if (index >= 0) detail.value.comments.splice(index, 1, updated)
    }
    cancelCommentEdit()
  } catch {
    if (currentRequestVersion === requestVersion) {
      commentMessage.value = '评论修改失败或无权操作'
    }
  } finally {
    if (currentRequestVersion === requestVersion) commentPendingId.value = null
  }
}

const handleDeleteComment = async (comment) => {
  if (!ownsComment(comment) || commentPendingId.value !== null) return

  const currentRequestVersion = requestVersion
  commentPendingId.value = String(comment.id)
  commentMessage.value = ''
  try {
    const deletedId = await http.deleteComment(comment.id)
    if (currentRequestVersion !== requestVersion) return
    detail.value.comments = detail.value.comments
      .filter((item) => String(item.id) !== String(deletedId))
    if (editingCommentId.value === String(deletedId)) cancelCommentEdit()
  } catch {
    if (currentRequestVersion === requestVersion) {
      commentMessage.value = '评论删除失败或无权操作'
    }
  } finally {
    if (currentRequestVersion === requestVersion) commentPendingId.value = null
  }
}

const loadDetail = async () => {
  const postId = props.postId
  if (!props.open || postId === null || postId === undefined) return
  const currentRequestVersion = ++requestVersion
  const isCurrentRequest = () => currentRequestVersion === requestVersion

  resetPostState()
  loading.value = true

  const viewerStateRequest = http.getViewerState(postId)
    .then((currentViewerState) => {
      if (isCurrentRequest()) viewerState.value = currentViewerState
      return true
    })
    .catch(() => {
      if (isCurrentRequest()) viewerStateUnavailable.value = true
      return false
    })

  try {
    const publicDetail = await http.getPublicDetail(postId)
    if (isCurrentRequest()) detail.value = publicDetail
  } catch {
    if (isCurrentRequest()) errorMessage.value = '帖子详情加载失败'
  } finally {
    if (isCurrentRequest()) loading.value = false
  }

  const authenticatedViewer = await viewerStateRequest
  if (authenticatedViewer && detail.value && isCurrentRequest() && http.recordView) {
    try {
      await http.recordView(postId)
    } catch {
      // 浏览记录是详情成功后的附属事实，失败不能阻断阅读。
    }
  }
}

watch(
  () => [props.open, props.postId],
  ([open, postId]) => {
    if (!open) {
      requestVersion += 1
      resetPostState()
      return
    }
    if (postId === null || postId === undefined) return
    loadDetail()
  },
  { immediate: true },
)
</script>

<style scoped>
.post-detail-backdrop {
  background: rgb(17 19 23 / 46%);
  inset: 0;
  padding: 7vh 32px;
  position: fixed;
  z-index: 1000;
}

.post-detail {
  background: #fff;
  border-radius: var(--travel-radius-lg);
  box-shadow: var(--travel-shadow-float);
  height: 86vh;
  margin: 0 auto;
  max-width: 1180px;
  overflow-y: auto;
  position: relative;
  width: min(1180px, calc(100vw - 64px));
}

.post-detail__close {
  align-items: center;
  background: #fff;
  border: 1px solid var(--travel-color-border);
  border-radius: 50%;
  color: var(--travel-color-text);
  cursor: pointer;
  display: flex;
  font-size: 16px;
  height: 38px;
  justify-content: center;
  float: right;
  position: sticky;
  right: 20px;
  top: 18px;
  width: 38px;
  z-index: 8;
}

.post-detail__state {
  align-items: center;
  color: var(--travel-color-text-secondary);
  display: flex;
  flex-direction: column;
  gap: 12px;
  justify-content: center;
  min-height: 60vh;
}

.post-detail__layout {
  align-items: stretch;
  display: grid;
  grid-template-columns: minmax(0, 54fr) minmax(400px, 46fr);
  min-height: 100%;
}

.post-detail__reader {
  min-width: 0;
  padding: 34px 34px 52px;
}

.post-detail__gallery {
  align-self: stretch;
  background: #fff;
  border-right: 1px solid var(--travel-color-border);
  box-sizing: border-box;
  display: flex;
  flex-direction: column;
  height: 86vh;
  min-width: 0;
  padding: 24px;
  position: sticky;
  top: 0;
}

.post-detail__gallery-main {
  align-items: center;
  background: #e9ecef;
  border-radius: var(--travel-radius-md);
  display: flex;
  flex: 1;
  justify-content: center;
  min-height: 0;
  overflow: hidden;
  position: relative;
}

.post-detail__gallery-main img {
  display: block;
  height: 100%;
  object-fit: cover;
  width: 100%;
}

.post-detail__gallery-control {
  align-items: center;
  background: rgb(17 19 23 / 58%);
  border: 0;
  border-radius: 50%;
  color: #fff;
  cursor: pointer;
  display: flex;
  height: 42px;
  justify-content: center;
  position: absolute;
  top: 50%;
  transform: translateY(-50%);
  width: 42px;
}

.post-detail__gallery-control--previous { left: 16px; }
.post-detail__gallery-control--next { right: 16px; }

.post-detail__gallery-footer {
  align-items: center;
  background: rgb(17 19 23 / 48%);
  border-radius: 999px;
  bottom: 40px;
  color: #fff;
  display: flex;
  font-size: 12px;
  justify-content: space-between;
  left: 40px;
  padding: 7px 10px;
  position: absolute;
  right: 40px;
}

.post-detail__gallery-dots { display: flex; gap: 7px; }
.post-detail__gallery-dots button {
  background: #c6cbd2;
  border: 0;
  border-radius: 999px;
  cursor: pointer;
  height: 7px;
  padding: 0;
  transition: background var(--travel-transition), width var(--travel-transition);
  width: 7px;
}
.post-detail__gallery-dots button.is-active { background: var(--travel-color-brand); width: 22px; }

.post-detail__gallery--empty {
  align-items: center;
  color: var(--travel-color-text-muted);
  justify-items: center;
}

.post-detail__back-label {
  color: var(--travel-color-brand);
  font-size: 13px;
  font-weight: 650;
}

.post-detail__heading h2 {
  color: var(--travel-color-text);
  font-size: clamp(26px, 2.4vw, 32px);
  letter-spacing: -.045em;
  line-height: 1.16;
  margin: 10px 0 18px;
}

.post-detail__heading {
  margin-bottom: 30px;
}

.post-detail__byline,
.post-detail__byline-meta,
.post-detail__byline-actions,
.post-detail__author {
  align-items: center;
  display: flex;
}

.post-detail__byline {
  color: var(--travel-color-text-muted);
  font-size: 13px;
  gap: 16px;
  justify-content: space-between;
  min-width: 0;
}

.post-detail__byline-meta,
.post-detail__byline-actions {
  gap: 12px;
}

.post-detail__byline-meta time {
  white-space: nowrap;
}

.post-detail__author {
  background: transparent;
  border: 0;
  color: var(--travel-color-text);
  cursor: pointer;
  font: inherit;
  font-weight: 650;
  gap: 9px;
  padding: 0;
}

.post-detail__author img {
  border-radius: 50%;
  height: 36px;
  object-fit: cover;
  width: 36px;
}

.post-detail__copy h3,
.post-detail__section-heading h3 {
  font-size: 20px;
  margin: 0;
}

.post-detail__copy p {
  color: var(--travel-color-text-secondary);
  font-size: 16px;
  line-height: 1.9;
  margin: 14px 0 0;
  white-space: pre-wrap;
}

.post-detail__interactions {
  align-items: center;
  background: var(--travel-color-bg-subtle);
  border-radius: 999px;
  display: flex;
  flex: 0 0 auto;
  gap: 2px;
  padding: 3px;
}

.post-detail__follow {
  background: var(--travel-color-brand);
  border: 1px solid var(--travel-color-brand);
  border-radius: 9px;
  color: #fff;
  cursor: pointer;
  font-size: 13px;
  font-weight: 650;
  height: 36px;
  padding: 0 14px;
  margin-left: 0;
  flex: 0 0 auto;
}

.post-detail__follow[aria-pressed="true"] {
  background: var(--travel-color-brand-soft);
  color: var(--travel-color-brand);
}

.post-detail__interactions button {
  align-items: center;
  background: transparent;
  border: 0;
  border-radius: 8px;
  color: var(--travel-color-text);
  cursor: pointer;
  display: flex;
  font: inherit;
  font-size: 13px;
  gap: 6px;
  min-height: 30px;
  padding: 6px 9px;
  white-space: nowrap;
}

.post-detail__interactions button:hover,
.post-detail__interactions button[aria-pressed="true"] {
  background: var(--travel-color-brand-soft);
  color: var(--travel-color-brand);
}

.post-detail__status {
  color: var(--travel-color-brand-strong);
  font-size: 13px;
  margin: -16px 0 30px;
}

.post-detail__comments {
  border-top: 1px solid var(--travel-color-border);
  margin-top: 44px;
  padding-top: 30px;
}

.post-detail__section-heading {
  align-items: center;
  display: flex;
  justify-content: space-between;
}

.post-detail__section-heading span {
  color: var(--travel-color-text-muted);
  font-size: 13px;
}

.post-detail__comment-form {
  align-items: flex-end;
  background: var(--travel-color-bg-subtle);
  border: 1px solid var(--travel-color-border);
  border-radius: var(--travel-radius-md);
  display: flex;
  gap: 12px;
  margin-top: 20px;
  padding: 12px;
}

.post-detail__comment-form textarea,
.post-detail__comment-edit textarea {
  background: transparent;
  border: 0;
  flex: 1;
  min-height: 54px;
  outline: none;
  resize: vertical;
}

.post-detail__comment-list {
  list-style: none;
  margin: 22px 0 0;
  padding: 0;
}

.post-detail__comment-list li {
  border-top: 1px solid var(--travel-color-border);
  display: flex;
  gap: 12px;
  padding: 18px 0;
}

.post-detail__comment-list li > img {
  border-radius: 50%;
  height: 36px;
  object-fit: cover;
  width: 36px;
}

.post-detail__comment-content {
  display: grid;
  flex: 1;
  gap: 8px;
}

.post-detail__comment-meta {
  align-items: center;
  color: var(--travel-color-text-muted);
  display: flex;
  flex-wrap: wrap;
  font-size: 12px;
  gap: 8px;
}

.post-detail__comment-meta strong {
  color: var(--travel-color-text);
}

.post-detail__comment-actions button,
.post-detail__comment-edit button {
  background: transparent;
  border: 0;
  color: var(--travel-color-text-muted);
  cursor: pointer;
  font-size: 12px;
  padding: 0 12px 0 0;
}

@media (max-width: 899px) {
  .post-detail-backdrop {
    padding: 0;
  }

  .post-detail {
    border-radius: 0;
    height: 100vh;
    overflow-y: auto;
    width: 100%;
  }

  .post-detail__layout {
    display: block;
    height: auto;
  }

  .post-detail__gallery {
    height: auto;
    padding: 12px;
    position: relative;
  }

  .post-detail__gallery-main {
    aspect-ratio: 4 / 3;
    flex: none;
  }

  .post-detail__gallery-footer {
    bottom: 24px;
    left: 24px;
    right: 24px;
  }

  .post-detail__reader {
    overflow: visible;
    padding: 38px 20px 80px;
  }

}

@media (max-width: 560px) {
  .post-detail__byline {
    align-items: flex-start;
    flex-wrap: wrap;
  }

  .post-detail__byline-actions {
    justify-content: flex-start;
    width: 100%;
  }

  .post-detail__follow {
    margin-left: 0;
  }

}
</style>
