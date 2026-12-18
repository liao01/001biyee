<template>
  <ContentListPage
    title="浏览历史"
    subtitle="继续阅读最近看过的旅行故事。"
    :loading="loading"
    loading-text="正在整理浏览记录…"
    empty-text="还没有浏览记录。"
    list-label="浏览历史列表"
    :posts="postPreviews"
  />
</template>

<script setup>
import { ref, onMounted } from 'vue'
import ContentListPage from '../../components/travel/ContentListPage.vue'
import { toPostPreview } from '../../components/travel/postPreviewAdapter.js'
import axios from "axios"
import {notification} from "ant-design-vue"
import { BASE_URL } from "../../utils/baseUrl";

const baseUrl = BASE_URL+'/lyw'
const postPreviews = ref([])
const loading = ref(false)

const loadPosts = async () => {
  loading.value = true
  try {
    const { data } = await axios.get(`${baseUrl}/web/postview/find`)
    if (data.success) {
      postPreviews.value = (data.content || []).map(post => toPostPreview(post, { baseUrl }))
    } else {
      notification.error({ description: data.message })
    }
  } catch (e) {
    notification.error({ description: '请求失败' })
  } finally {
    loading.value = false
  }
}

onMounted(loadPosts)
</script>
