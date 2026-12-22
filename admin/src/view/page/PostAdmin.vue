<template>
  <div class="page-container">
    <header class="admin-title">
      <h1>帖子管理</h1>
    </header>

    <div class="filters"><a-space wrap>
      <a-input v-model:value="keyword" class="keyword" placeholder="搜索标题、正文或作者..." allow-clear @pressEnter="search" />
      <a-select v-model:value="categoryCode" class="category" placeholder="全部分类" allow-clear
        :options="categories.map(item => ({ value: item.code, label: item.name }))" @change="search" />
      <a-button type="primary" @click="search"><search-outlined /> 搜索</a-button>
      <a-button @click="reset"><reload-outlined /> 重置</a-button>
    </a-space></div>

    <a-table :scroll="{ x: 920 }" :columns="columns" :data-source="posts" row-key="postId" :loading="loading"
      :pagination="pagination" size="middle" @change="changePage">
      <template #bodyCell="{ column, record }">
        <a-image v-if="column.key === 'cover' && record.imageUrls" class="cover" :width="56" :height="56"
          :src="coverUrl(record)" :alt="record.postTitle" />
        <template v-else-if="column.key === 'category'">{{ record.categoryName || '待分类' }}</template>
        <template v-else-if="column.key === 'action'">
          <a-button type="link" size="small" @click="viewing = record">查看</a-button>
          <a-popconfirm title="确定要删除这篇帖子吗？删除后所有人都看不到它。" ok-text="确定" cancel-text="取消"
            @confirm="remove(record.postId)">
            <a-button type="link" danger size="small">删除</a-button>
          </a-popconfirm>
        </template>
      </template>
    </a-table>

    <a-modal :open="!!viewing" :title="viewing?.postTitle" :footer="null" @cancel="viewing = null">
      <p class="meta">{{ viewing?.memberName }} · {{ viewing?.categoryName || '待分类' }} · {{ viewing?.postTime }}</p>
      <p class="content">{{ viewing?.postContent }}</p>
    </a-modal>
  </div>
</template>

<script setup>
import { onMounted, ref } from 'vue'
import { message } from 'ant-design-vue'
import { ReloadOutlined, SearchOutlined } from '@ant-design/icons-vue'
import axios from 'axios'
import { BASE_URL } from '../../utils/baseUrl'

const api = `${BASE_URL}/lyw/admin/post`
const loading = ref(false)
const posts = ref([])
const categories = ref([])
const keyword = ref('')
const categoryCode = ref()
const viewing = ref(null)
const pagination = ref({
  current: 1,
  pageSize: 10,
  total: 0,
  showSizeChanger: true,
  showTotal: total => `共 ${total} 篇帖子`
})
const columns = [
  { title: '封面', key: 'cover', width: 80 },
  { title: '标题', dataIndex: 'postTitle', ellipsis: true },
  { title: '作者', dataIndex: 'memberName', width: 180, ellipsis: true },
  { title: '分类', key: 'category', width: 110 },
  { title: '发布时间', dataIndex: 'postTime', width: 180 },
  { title: '操作', key: 'action', width: 130, align: 'center' }
]

const coverUrl = post => `${BASE_URL}/lyw${post.imageUrls.split(',')[0]}`

const request = async (send) => {
  try {
    const { data } = await send()
    if (data.success) return data
    message.error(data.message || '操作失败')
  } catch {
    message.error('无法连接到服务器')
  }
  return null
}

const load = async () => {
  loading.value = true
  const data = await request(() => axios.get(`${api}/searchPage`, {
    params: {
      page: pagination.value.current,
      size: pagination.value.pageSize,
      keyword: keyword.value,
      categoryCode: categoryCode.value
    }
  }))
  if (data) {
    posts.value = data.content.page
    pagination.value.total = data.content.total
  }
  loading.value = false
}

const search = () => {
  pagination.value.current = 1
  return load()
}

const reset = () => {
  keyword.value = ''
  categoryCode.value = undefined
  return search()
}

const changePage = ({ current, pageSize }) => {
  pagination.value.current = current
  pagination.value.pageSize = pageSize
  return load()
}

const remove = async (postId) => {
  if (!await request(() => axios.post(`${api}/del`, { postId }))) return
  message.success('帖子已删除')
  if (posts.value.length === 1 && pagination.value.current > 1) pagination.value.current--
  await load()
}

onMounted(async () => {
  load()
  const data = await request(() => axios.get(`${api}/categories`))
  if (data) categories.value = data.content
})
</script>

<style scoped>
.filters { margin-bottom: 22px; }
.keyword { width: min(80vw, 340px); }
.category { width: 140px; }
:deep(.cover) { border-radius: 6px; object-fit: cover; }
.meta { color: #717681; }
.content { white-space: pre-wrap; overflow-wrap: anywhere; }
</style>
