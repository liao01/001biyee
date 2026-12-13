<template>
  <div class="request">
    <button v-if="!open && !sent" type="button" class="request__link" @click="open = true">{{ action }}</button>
    <form v-if="open" @submit.prevent="submit">
      <label>{{ action }}理由
        <textarea v-model.trim="reason" :disabled="pending" rows="3" maxlength="500" required placeholder="请说明具体情况，请勿填写联系方式等隐私信息" />
      </label>
      <p v-if="error" role="alert">{{ error }}</p>
      <button type="submit" class="travel-primary-button" :disabled="pending || !reason">{{ pending ? '正在提交…' : '提交' + action }}</button>
      <button type="button" class="travel-secondary-button" :disabled="pending" @click="open=false">取消</button>
    </form>
    <p v-if="sent" role="status">已提交{{ action }}，请在账户菜单的「举报与申诉」中查看结果。</p>
  </div>
</template>
<script setup>
import { ref, computed } from 'vue'
import { v4 as uuid } from 'uuid'
import axios from 'axios'
import { BASE_URL } from '../../utils/baseUrl.js'

const props = defineProps({target: Object, decision: String})
const emit = defineEmits(['submitted'])
const action = computed(() => props.decision ? '申诉' : '举报')
const open = ref(false), sent = ref(false), pending = ref(false), reason = ref(''), error = ref('')
let attempt
async function submit() {
  if (pending.value || sent.value || !reason.value) return
  pending.value = true
  error.value = ''
  const path = props.decision ? '/decisions/' + encodeURIComponent(props.decision) + '/appeals' : '/reports'
  if (!attempt || attempt.reason !== reason.value) attempt = {...props.target,reason:reason.value,commandId:uuid()}
  try {
    const result = await axios.post(BASE_URL + '/lyw/web/governance' + path, attempt)
    if (result.status !== 204) throw new Error()
    sent.value = true
    open.value = false
    emit('submitted')
  } catch (e) {
    error.value = e.response?.status === 409
      ? '已提交过，或内容和申诉期限已变化，请刷新查看。'
      : e.response?.status === 400 ? '请核对理由，同一个账号不能举报自己的内容。'
      : e.response?.status === 401 ? '请重新登录后重试。'
      : e.response?.status === 429 ? '举报过于频繁，请稍后再试。' : '提交失败，请重试。'
  } finally { pending.value = false }
}
</script>
<style scoped>
.request { margin: .4rem 0; font-size: 14px; }
.request__link { background: none; border: 0; padding: 4px 0; color: #526476; cursor: pointer; text-decoration: underline; text-underline-offset: 3px; }
form { padding: 12px; border: 1px solid #d5e2de; border-radius: 12px; background: #f7faf9; }
textarea { display: block; width: 100%; box-sizing: border-box; margin: 8px 0; padding: 8px; border: 1px solid #9aaeb1; border-radius: 6px; }
button + button { margin-left: 8px; }
[role=alert] { color: #a23124; }
</style>
