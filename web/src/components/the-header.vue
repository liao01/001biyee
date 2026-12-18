<template>
  <header class="travel-header">
    <div class="travel-header__inner">
      <button class="brand" type="button" aria-label="返回发现页" @click="router.push('/')">
        <CompassFilled />旅分享
      </button>
      <nav aria-label="主导航">
        <button v-for="item in destinations" :key="item.path" type="button"
          :aria-current="isCurrent(item.path) ? 'page' : undefined"
          @click="navigate(item.path)">{{ item.label }}</button>
      </nav>
      <div class="actions">
        <button class="publish" type="button" @click="navigate('/uploadPost')"><PlusOutlined /> 发布</button>
        <button v-if="logoutError" type="button" :disabled="loggingOut" @click="logout">重试退出</button>
        <a-dropdown v-if="member.id" :trigger="['click']" placement="bottomRight">
          <button class="account" type="button" aria-label="打开账户菜单">
            <a-avatar :src="avatarUrl" :size="34"><template #icon><UserOutlined /></template></a-avatar>
            <span class="username">{{ member.name || '旅行者' }}</span>
            <DownOutlined />
          </button>
          <template #overlay>
            <a-menu>
              <a-menu-item v-for="link in accountLinks" :key="link.path" @click="navigate(link.path)">
                {{ link.label }}
              </a-menu-item>
              <a-menu-divider />
              <a-menu-item key="logout" :disabled="loggingOut" danger @click="logout"><LogoutOutlined /> 退出登录</a-menu-item>
            </a-menu>
          </template>
        </a-dropdown>
        <button v-else type="button" class="login" @click="showLogin">登录</button>
      </div>
    </div>
    <TheLogin ref="loginRef" />
  </header>
</template>

<script setup>
import { ref, computed, onMounted, onBeforeUnmount, watch } from 'vue'
import { DownOutlined, UserOutlined, LogoutOutlined, PlusOutlined, CompassFilled } from '@ant-design/icons-vue'
import { accountLinks } from './accountLinks.js'
import { message } from 'ant-design-vue'
import { useRoute, useRouter } from 'vue-router'
import axios from "axios"
import store from '../store/index.js'
import TheLogin from './the-login.vue'
import { BASE_URL } from "../utils/baseUrl";
import { useIdentity } from '../modules/identity/identityContext.js'

const router = useRouter()
const route = useRoute()
const { identitySession } = useIdentity()
const loggingOut = ref(false)
const logoutError = ref(false)

const loginRef = ref(null)
const avatarUrl = ref('')
let heartTimer = null

const member = computed(() => store.state.member)
const destinations = [
  { path: '/CardList', label: '发现' },
  { path: '/itineraries', label: '行程' },
  { path: '/Map', label: '地图' },
  { path: '/ai2', label: '旅游助手' },
]

function isCurrent(path) {
  return route.path.toLowerCase() === path.toLowerCase() ||
    (path === '/itineraries' && /^\/(public-)?itineraries\//.test(route.path))
}

function navigate(path) {
  if (path !== '/CardList' && !member.value.id) return showLogin()
  router.push(path)
}

const fetchAvatar = async () => {
  if (!member.value?.id) return
  try {
    const { data } = await axios.get(BASE_URL+"/lyw/web/UserProFile/findAvatarUser")
    if (data.success && data.content) avatarUrl.value = BASE_URL+`/lyw${data.content}`
  } catch (e) { console.error("Avatar error") }
}

const heart = () => axios.get(BASE_URL+'/lyw/web/member/heart').catch(() => {})
const showLogin = () => loginRef.value?.showModal()
const logout = async () => {
  if (loggingOut.value) return
  loggingOut.value = true
  try {
    await identitySession.logout()
    logoutError.value = false
    message.success('已退出登录')
  } catch {
    logoutError.value = true
    message.error('本地身份已清除，但服务器会话撤销失败，请重试退出')
  } finally { loggingOut.value = false }
}

watch(() => member.value?.id, (memberId) => {
  if (memberId) {
    fetchAvatar()
    heart()
    if (!heartTimer) heartTimer = setInterval(heart, 60000)
  } else {
    avatarUrl.value = '';
    if (heartTimer) { clearInterval(heartTimer); heartTimer = null }
  }
}, { immediate: true })

onMounted(() => { window.showLogin = () => loginRef.value?.showModal() })
onBeforeUnmount(() => { if (heartTimer) clearInterval(heartTimer); delete window.showLogin })
</script>

<style scoped>
.travel-header {
  position: fixed;
  inset: 0 0 auto;
  z-index: 200;
  background: #fff;
  border-bottom: 1px solid var(--travel-color-border);
}
.travel-header__inner {
  width: min(90%, var(--travel-content-max));
  height: calc(var(--travel-header-height) - 1px);
  margin: auto;
  display: grid;
  grid-template-columns: 1fr auto 1fr;
  align-items: center;
}
button, .actions, nav { display: flex; align-items: center; gap: 8px; }
button {
  border: 0;
  background: transparent;
  cursor: pointer;
  font: inherit;
  color: var(--travel-color-text-secondary);
  border-radius: 24px;
  white-space: nowrap;
  padding: 10px 16px;
}
button:hover, button[aria-current] { color: var(--travel-color-brand-strong); background: var(--travel-color-brand-soft); }
button[aria-current] { font-weight: 650; }
.brand { justify-self: start; padding: 0; font-size: 21px; font-weight: 750; color: var(--travel-color-text); }
.brand .anticon { font-size: 32px; color: var(--travel-color-brand); }
.actions { justify-self: end; font-size: 14px; gap: 16px; }
.publish { background: var(--travel-color-brand); color: white; padding: 9px 16px; font-weight: 600; }
.publish:hover { background: var(--travel-color-brand-strong); color: white; }
.account { color: var(--travel-color-text); padding: 3px; }
.account .ant-avatar { background: var(--travel-color-brand-soft); color: var(--travel-color-brand); }
.account > .anticon { font-size: 11px; }
.username { max-width: 130px; overflow: hidden; text-overflow: ellipsis; }
@media (max-width: 1099px) {
  .username, .account > .anticon { display: none; }
  nav { gap: 2px; }
  nav button { padding: 10px 12px; }
  .actions { gap: 6px; }
}
@media (max-width: 767px) {
  .travel-header__inner { width: 100%; padding: 0 16px; grid-template-columns: auto 1fr; grid-template-rows: 56px 1fr; }
  .brand { font-size: 18px; }
  .brand .anticon { font-size: 26px; }
  nav { grid-column: 1/-1; grid-row: 2; justify-content: space-around; }
  nav button { padding: 8px 12px; font-size: 14px; }
  .publish, .login { padding: 8px 10px; }
}
</style>
