<template>
  <main class="identity-panel identity-route">
    <h1>验证邮箱</h1>
    <p v-if="verified" class="identity-success" role="status">邮箱验证成功，现在可以使用邮箱和密码登录。</p>
    <p v-else-if="pending" role="status">正在验证邮箱…</p>
    <template v-else>
      <p v-if="error" class="identity-error" role="alert">{{ error }}</p>
      <form class="identity-form" @submit.prevent="submitCode">
        <label>邮件中的验证码或链接<input v-model="code" name="code" autocomplete="one-time-code" required /></label>
        <button class="identity-button" type="submit">验证邮箱</button>
      </form>
    </template>
    <p><RouterLink to="/CardList">返回发现页并登录</RouterLink></p>
  </main>
</template>

<script setup>
import { onMounted, ref } from 'vue'
import { RouterLink } from 'vue-router'
import { useIdentity } from './identityContext.js'
import { readIdentityCode } from './identityCode.js'
import { useIdentityLink } from './useIdentityLink.js'
import './identityForms.css'

const linkToken = useIdentityLink()
const { identityHttp } = useIdentity()
const code = ref('')
const pending = ref(Boolean(linkToken))
const verified = ref(false)
const error = ref('')
const verify = async (token) => {
  pending.value = true
  error.value = ''
  try { await identityHttp.verifyEmail(token); code.value = ''; verified.value = true }
  catch { error.value = '验证码已失效、已使用或暂时无法验证，请重新申请或稍后重试。' }
  finally { pending.value = false }
}
const submitCode = () => {
  if (pending.value) return
  const token = readIdentityCode(code.value, '/verify-email')
  if (!token) { error.value = '验证码格式不正确，请从验证邮件中完整复制。'; return }
  return verify(token)
}
onMounted(() => { if (linkToken) verify(linkToken) })
</script>
