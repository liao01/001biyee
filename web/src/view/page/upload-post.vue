<template>
  <div class="travel-page publish-page">
    <header class="travel-page__header publish-page__header">
      <div>
        <span class="publish-page__eyebrow">创作中心</span>
        <h1 class="travel-page__title">发布旅行帖子</h1>
        <p class="travel-page__subtitle">选择首图，写下路线和感受，随时查看帖子效果。</p>
      </div>
      <span class="publish-page__draft-state">内容经审核后公开</span>
    </header>

    <section class="publish-editor">
      <main class="travel-panel publish-editor__main">
        <div class="publish-page__writing">
          <label for="post-title">标题</label>
          <a-input id="post-title" v-model:value="title" class="publish-page__title-input" :bordered="false" :maxlength="80" placeholder="给这段旅程起个标题" />

          <div class="publish-page__field-heading">
            <label for="post-content">旅行正文</label>
            <span>{{ content.length }} 字</span>
          </div>
          <a-textarea id="post-content" v-model:value="content" class="publish-page__content-input" placeholder="写下路线、感受和实用建议……" :rows="8" />
        </div>

        <div class="publish-page__media">
          <div class="publish-page__section-heading">
            <div>
              <strong>旅行图片</strong>
              <p>第一张图片将作为内容封面，建议使用横向高清图片。</p>
            </div>
            <span>{{ fileList.length }}/8</span>
          </div>
          <a-upload v-model:file-list="fileList" :custom-request="handleUpload" list-type="picture-card" :accept="imageTypes.join(',')" :max-count="8" @preview="handlePreview">
            <div v-if="fileList.length < 8">
              <PlusOutlined />
              <div class="publish-page__upload-copy">添加图片</div>
            </div>
          </a-upload>
        </div>
      </main>

      <aside class="travel-panel publish-preview" aria-label="帖子预览">
        <div class="publish-preview__label">帖子预览 <span>{{ selectedCategory || '未选择分类' }}</span></div>
        <img v-if="cover" :src="cover" alt="帖子封面">
        <h2>{{ title.trim() || '你的旅行标题' }}</h2>
        <p>{{ content.trim() || '正文会显示在这里。' }}</p>
      </aside>

      <footer class="publish-editor__settings" aria-label="发布设置">
        <div v-if="categoriesLoading" class="publish-editor__category-status">正在读取分类…</div>
        <fieldset v-else class="publish-editor__categories">
          <legend>内容分类</legend>
          <label v-for="category in categoryOptions" :key="category.code" :class="['publish-editor__category', { 'is-selected': categoryCode === category.code }]">
            <input v-model="categoryCode" type="radio" name="post-category" :value="category.code">
            {{ category.name }}
          </label>
        </fieldset>

        <div class="publish-editor__notice">
          <SafetyCertificateOutlined />
          <span>发布前请确认图片和文字均为你有权分享的内容。</span>
        </div>

        <button class="travel-primary-button publish-page__submit" type="button" :disabled="submitting || categoriesLoading" @click="submitPost">
          {{ submitting ? '正在发布…' : '发布旅行' }}
        </button>
      </footer>
    </section>

    <a-modal :open="previewVisible" :title="previewTitle" :footer="null" @cancel="handleCancel">
      <img alt="图片预览" class="publish-page__preview" :src="previewImage">
    </a-modal>
  </div>
</template>

<script setup>
import { imageTypes, readImage } from './imageUpload.js'
import { computed, onMounted, ref } from 'vue'
import { PlusOutlined, SafetyCertificateOutlined } from '@ant-design/icons-vue'
import { message } from 'ant-design-vue'
import axios from 'axios'

import { fetchPostCategories } from '../../api/postCategories.js'
import { BASE_URL } from '../../utils/baseUrl.js'
import { buildPostPayload, validatePostDraft } from './publishPostForm.js'

const baseUrl = `${BASE_URL}/lyw`
const title = ref('')
const content = ref('')
const categoryCode = ref('')
const categoryOptions = ref([])
const categoriesLoading = ref(true)
const submitting = ref(false)
const fileList = ref([])
const previewVisible = ref(false)
const previewImage = ref('')
const previewTitle = ref('')
let pendingCommand = null
let pendingPayload = null

const selectedCategory = computed(() => categoryOptions.value.find(item => item.code === categoryCode.value)?.name)
const cover = computed(() => {
  const first = fileList.value[0]
  return first?.url || first?.originFileObj?.url
})

const handleCancel = () => {
  previewVisible.value = false
  previewTitle.value = ''
}

const handlePreview = async file => {
  if (!file.url && !file.preview) file.preview = await readImage(file.originFileObj)
  previewImage.value = file.url || file.preview
  previewVisible.value = true
  previewTitle.value = file.name || ''
}

const handleUpload = async ({ file, onSuccess, onError }) => {
  try {
    file.url = await readImage(file)
    onSuccess()
  } catch (error) {
    message.warning(error.message || '图片上传失败')
    onError(error)
  }
}

const imagePayload = async () => Promise.all(fileList.value.map(async (file, index) => ({
  imageUrl: file.url || await readImage(file.originFileObj),
  seq: index + 1,
  description: file.description || '',
})))

const submitPost = async () => {
  if (fileList.value.reduce((total, file) => total + (file.originFileObj?.size || file.size || 0), 0) > 4 * 1024 * 1024) {
    message.warning('图片总大小不能超过 4 MiB')
    return
  }
  const validationMessage = validatePostDraft({ title: title.value, content: content.value, categoryCode: categoryCode.value, images: fileList.value })
  if (validationMessage) {
    message.warning(validationMessage)
    return
  }

  submitting.value = true
  try {
    const postData = buildPostPayload({ title: title.value, content: content.value, categoryCode: categoryCode.value, images: await imagePayload() })
    const signature = JSON.stringify(postData)
    if (signature !== pendingPayload) { pendingPayload = signature; pendingCommand = crypto.randomUUID() }
    postData.commandId = pendingCommand
    const { data } = await axios.post(`${baseUrl}/web/post/post-save`, postData, { headers: { 'Content-Type': 'application/json' } })
    if (!data.success) {
      message.error(data.message || '发布失败')
      return
    }
    if (!data.content?.pendingReview && data.content?.publiclyVisible !== true) {
      message.warning('这次提交的帖子当前未公开，已保留草稿')
      return
    }
    message.success(data.content.pendingReview ? '已提交审核，通过后公开' : '发布成功')
    pendingCommand = null
    pendingPayload = null
    title.value = ''
    content.value = ''
    categoryCode.value = ''
    fileList.value = []
  } catch (error) {
    message.error('请求失败，请检查后台接口或网络')
  } finally {
    submitting.value = false
  }
}

onMounted(async () => {
  try {
    categoryOptions.value = await fetchPostCategories(axios, baseUrl)
  } catch (error) {
    message.error(error.message || '分类加载失败')
  } finally {
    categoriesLoading.value = false
  }
})
</script>

<style scoped>
.publish-page { max-width: 1280px; }
.publish-page__header { align-items: end; display: flex; justify-content: space-between; }
.publish-page__eyebrow { color: var(--travel-color-brand); font-size: 12px; font-weight: 720; letter-spacing: .1em; text-transform: uppercase; }
.publish-page__draft-state { color: var(--travel-color-text-muted); font-size: 13px; }
.publish-editor { align-items: start; display: grid; gap: 24px; grid-template-columns: minmax(0, 1fr) minmax(290px, 38%); }
.publish-editor__main { min-width: 0; padding: clamp(18px, 2.4vw, 36px); }
.publish-page__writing { display: grid; gap: 13px; }
.publish-page__writing label,
.publish-page__section-heading strong { color: var(--travel-color-text); font-size: 14px; font-weight: 680; }
.publish-page__field-heading,
.publish-page__section-heading { align-items: start; display: flex; justify-content: space-between; }
.publish-page__field-heading span,
.publish-page__section-heading > span { color: var(--travel-color-text-muted); font-size: 12px; }
.publish-page__title-input { border-bottom: 1px solid var(--travel-color-border) !important; border-radius: 0; font-size: clamp(24px, 3vw, 34px); font-weight: 720; height: 60px; padding-inline: 0; }
.publish-page__content-input { border-color: var(--travel-color-border); border-radius: var(--travel-radius-md); font-size: 16px; line-height: 1.8; padding: 18px; resize: vertical; }
.publish-page__media { border-top: 1px solid var(--travel-color-border); margin-top: 28px; padding-top: 26px; }
.publish-page__section-heading { margin-bottom: 16px; }
.publish-page__section-heading p { color: var(--travel-color-text-muted); font-size: 12px; margin: 5px 0 0; }
.publish-page__upload-copy { color: var(--travel-color-text-secondary); margin-top: 8px; }
.publish-page__preview { width: 100%; }
.publish-preview {
  max-height: calc(100dvh - var(--travel-header-height) - 48px);
  overflow: auto;
  overflow-wrap: anywhere;
  padding: 24px;
  position: sticky;
  top: calc(var(--travel-header-height) + 24px);
}
.publish-preview__label { color: var(--travel-color-text-secondary); display: flex; justify-content: space-between; font-size: 13px; }
.publish-preview__label span { color: var(--travel-color-brand-strong); }
.publish-preview img { border-radius: 12px; margin-top: 20px; max-height: 32vh; object-fit: cover; width: 100%; }
.publish-preview h2 { font-size: 24px; margin: 20px 0 12px; }
.publish-preview p { font-size: 16px; line-height: 1.9; white-space: pre-wrap; }
.publish-editor__settings { grid-column: 1 / -1; display: flex; flex-wrap: wrap; gap: 16px; align-items: center; }
.publish-editor__categories { border: 0; display: flex; flex-wrap: wrap; gap: 8px; min-width: 0; margin: 0 auto 0 0; padding: 0; }
.publish-editor__categories legend { border: 0; font-size: 14px; font-weight: 650; margin-bottom: 10px; }
.publish-editor__category { align-items: center; border: 1px solid var(--travel-color-border); border-radius: 22px; cursor: pointer; display: flex; padding: 9px 14px; }
.publish-editor__category.is-selected { background: var(--travel-color-brand-soft); border-color: var(--travel-color-brand); }
.publish-editor__category input { accent-color: var(--travel-color-brand); margin: 0 8px 0 0; }
.publish-editor__category-status { color: var(--travel-color-text-muted); font-size: 13px; padding-block: 14px; }
.publish-editor__notice { align-items: flex-start; background: var(--travel-color-bg-subtle); border-radius: 10px; color: var(--travel-color-text-secondary); display: flex; font-size: 12px; gap: 9px; line-height: 1.55; padding: 12px; }
.publish-page__submit { border: 0; cursor: pointer; min-height: 46px; border-radius: 24px; padding-inline: 28px; }
.publish-page__submit:disabled { cursor: not-allowed; opacity: .55; }
@media (max-width: 959px) {
  .publish-editor { grid-template-columns: minmax(0, 1fr); }
  .publish-preview { position: static; max-height: 55vh; }
}
@media (max-width: 599px) {
  .publish-page__header { align-items: flex-start; flex-direction: column; gap: 10px; }
  .publish-page__submit { width: 100%; }
}
</style>
