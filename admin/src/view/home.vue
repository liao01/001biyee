<template>
  <header class="admin-header">
    <div class="admin-width">
      <router-link class="brand" to="/home/dashboard"><CompassFilled />旅分享 · 管理</router-link>
      <nav aria-label="后台导航">
        <router-link v-for="[path, label] in links" :key="path" :to="'/home/' + path"
          :class="{ related: path === 'LocationAdmin' && $route.path === '/home/uploadMap' }">
          {{ label }}
        </router-link>
      </nav>
      <div class="account">
        <span>{{ store.state.user.loginName }}</span>
        <button type="button" @click="logout">退出登录</button>
      </div>
    </div>
  </header>
  <main class="admin-width admin-page"><router-view /></main>
</template>

<script setup>
import { CompassFilled } from '@ant-design/icons-vue'
import { useRouter } from 'vue-router'
import store from '../store/index.js'

const router = useRouter()
const links = [
  ['dashboard', '概览'], ['moderation', '内容审核'], ['governance', '举报与申诉'],
  ['UserManagement', '用户管理'], ['PostAdmin', '帖子管理'], ['LocationAdmin', '地点管理'], ['operations', 'AI 运营'],
]
function logout() {
  store.commit('clearMember')
  router.replace('/login')
}
</script>

<style scoped>
.admin-header { position: sticky; top: 0; z-index: 20; border-bottom: 1px solid #eee; background: white; }
.admin-header > div, nav, .brand, .account { display: flex; align-items: center; gap: 12px; white-space: nowrap; }
.admin-header > div { justify-content: space-between; }
.admin-header a { text-decoration: none; }
.brand { font-size: 18px; font-weight: 700; color: #17181c; }
.brand .anticon { color: var(--accent); font-size: 27px; }
.account span { max-width: 10ch; overflow: hidden; text-overflow: ellipsis; }
nav { gap: clamp(16px, 2vw, 32px); overflow-x: auto; }
button, nav a { color: #616572; background: none; border: 0; cursor: pointer; padding: 0; }
nav a { line-height: 70px; border-bottom: 2px solid transparent; }
nav .router-link-active, nav .related { color: #17181c; font-weight: 650; border-color: var(--accent); }
button:hover, nav a:hover { color: var(--accent); }
@media (max-width: 980px) {
  .admin-header > div { flex-wrap: wrap; padding-top: 14px; gap: 6px; }
  nav { order: 3; width: 100%; justify-content: space-between; }
  nav a { line-height: 42px; }
  .account span { display: none; }
}
</style>
