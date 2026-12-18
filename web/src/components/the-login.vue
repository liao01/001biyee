<template>
  <a-modal
      v-model:open="open"
      :title="null"
      :footer="null"
      :destroyOnClose="true"
  >
    <!-- 登录表单 -->
    <div v-if="activeTab === 'login'">
      <login @login-success="closeModal"></login>
      <div class="login-links">
        <button type="button" @click="activeTab = 'register'">去注册</button>
        <button type="button" @click="activeTab = 'forgot'">忘记密码？</button>
      </div>
    </div>

    <!-- 注册表单 -->
    <div v-if="activeTab === 'register'">
      <register></register>
      <button type="button" @click="activeTab = 'login'">已有账号？去登录</button>
    </div>

    <!-- 忘记密码表单 -->
    <div v-if="activeTab === 'forgot'">
      <forgot></forgot>
      <button type="button" @click="activeTab = 'login'">返回登录</button>
    </div>
  </a-modal>
</template>

<script setup>
import { ref } from 'vue'
import Login from "../view/login.vue";
import Register from "../view/register.vue";
import Forgot from "../view/forgot.vue";

const open = ref(false)
const activeTab = ref('login')

const showModal = (tab = 'login') => {
  activeTab.value = tab
  open.value = true
}

const closeModal = () => {
  open.value = false
}
const show = () => {
  open.value = true
}


// 暴露给父组件调用
defineExpose({
  show,
  showModal,
  closeModal
})
</script>

<style scoped>
.login-links { display: flex; justify-content: space-between; max-width: 396px; margin: auto; }
button { color: var(--travel-color-brand-strong); cursor: pointer; background: none; border: 0; padding: 6px 0; }
</style>
