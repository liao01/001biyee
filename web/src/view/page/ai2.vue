<template>
  <main class="assistant" :class="{ welcome: !messages.length }">
    <header>
      <h1>旅游助手</h1>
      <button v-if="messages.length" class="new-chat" type="button" @click="reset">
        <PlusOutlined /> 新对话
      </button>
    </header>

    <section v-if="!messages.length" class="intro">
      <AssistantAvatar />
      <h2>下一站，想去哪里？</h2>
      <p>我是小旅，可以陪你找灵感、排行程。</p>
    </section>
    <section v-else ref="thread" class="thread" role="log" aria-label="旅行对话">
      <article v-for="(entry, index) in messages" :key="index" :class="entry.user ? 'question' : 'answer'">
        <template v-if="entry.user">{{ entry.text }}</template>
        <template v-else>
          <AssistantAvatar />
          <div>
            <span v-if="entry.pending && !entry.text" class="typing" role="status">正在整理…</span>
            <div class="content-text"><template v-for="(segment, i) in toChatSegments(entry.text)" :key="i"><strong
              v-if="segment.bold">{{ segment.text }}</strong><template v-else>{{ segment.text }}</template></template></div>
            <button v-if="entry.failed" type="button" class="retry" :disabled="sending" @click="ask(messages[index-1].text, index)">重新生成</button>
          </div>
        </template>
      </article>
    </section>

    <div class="composer">
      <form @submit.prevent="ask(input)">
        <textarea ref="field" v-model="input" rows="1" aria-label="输入旅行问题"
          placeholder="问小旅，或输入目的地…" @keydown.enter="onEnter" />
        <button class="send" type="submit" aria-label="发送" :disabled="sending || !input.trim()">
          <LoadingOutlined v-if="sending" /><ArrowUpOutlined v-else />
        </button>
      </form>
      <div v-if="!messages.length" class="prompts">
        <button v-for="question in suggestions" :key="question" type="button" @click="ask(question)">{{ question }}</button>
      </div>
    </div>
  </main>
</template>

<script setup>
import { nextTick, onBeforeUnmount, reactive, ref, watch } from 'vue'
import store from '../../store/index.js'
import axios from 'axios'
import { ArrowUpOutlined, LoadingOutlined, PlusOutlined } from '@ant-design/icons-vue'
import AssistantAvatar from '../../components/travel/AssistantAvatar.vue'
import { BASE_URL } from '../../utils/baseUrl'
import { CHAT_UNAVAILABLE, isErrorPayload, toChatSegments } from '../../utils/chatText'

const suggestions = ['杭州一天怎么玩？', '帮我找站内旅行帖子', '雨天适合去哪儿？']
const input = ref('')
const messages = ref([])
const field = ref(null)
const thread = ref(null)
const sending = ref(false)
let request

let memoryId
function conversationId(startNew) {
  const memberId = store.state.member.id
  const id = crypto.getRandomValues(new Uint32Array(1))[0]
  if (!memberId) return id
  const key = 'travel:chat:' + memberId
  try {
    const previous = Number(localStorage.getItem(key))
    if (!startNew && Number.isSafeInteger(previous) && previous > 0) return previous
    localStorage.setItem(key, String(id))
  } catch {
    // 禁用本地存储时，在当前页面内保持上下文。
  }
  return id
}

function clearThread() {
  request?.abort()
  sending.value = false
  messages.value = []
  input.value = ''
}

function reset() {
  clearThread()
  memoryId = conversationId(true)
  field.value.focus()
}

watch(() => store.state.member.id, () => {
  clearThread()
  memoryId = undefined
})

onBeforeUnmount(() => request?.abort())

function onEnter(event) {
  if (event.shiftKey || event.isComposing || event.keyCode === 229) return
  event.preventDefault()
  ask(input.value)
}

function scrollToEnd() {
  nextTick(() => {
    if (thread.value) thread.value.scrollTop = thread.value.scrollHeight
  })
}

async function ask(value, retryIndex) {
  const message = value.trim()
  if (!message || sending.value) return
  memoryId ??= conversationId(false)
  const reply = reactive({ text: '', pending: true, failed: false })
  if (retryIndex === undefined) {
    messages.value.push({ user: true, text: message }, reply)
    input.value = ''
  } else {
    messages.value[retryIndex] = reply
  }
  sending.value = true
  request = new AbortController()
  const { signal } = request
  scrollToEnd()
  try {
    const { data } = await axios.post(BASE_URL + '/lyw/web/xiaozhi/chat', { memoryId, message }, {
      signal,
      responseType: 'text',
      onDownloadProgress({ event }) {
        const text = event?.target?.responseText
        if (signal.aborted || !reply.pending || !text || isErrorPayload(text)) return
        const el = thread.value
        const atEnd = !el || el.scrollHeight - el.scrollTop - el.clientHeight < 64
        reply.text = text
        if (atEnd) scrollToEnd()
      },
    })
    if (signal.aborted) return
    if (typeof data !== 'string' || !data.trim() || isErrorPayload(data)) throw new Error(CHAT_UNAVAILABLE)
    reply.text = data
  } catch {
    if (signal.aborted) return
    reply.text = CHAT_UNAVAILABLE
    reply.failed = true
  } finally {
    reply.pending = false
    if (!signal.aborted) sending.value = false
  }
}
</script>

<style scoped>
.assistant {
  display: flex;
  flex-direction: column;
  gap: 22px;
  width: min(92%, 760px);
  margin: auto;
  height: calc(100dvh - var(--travel-header-height));
  padding: 26px 0 max(28px, env(safe-area-inset-bottom));
}
header, button, form, .prompts, .answer { display: flex; align-items: center; gap: 10px; }
header { justify-content: space-between; min-height: 38px; }
h1 { font-size: 19px; font-weight: 650; margin: 0; }
button { background: none; border: 0; color: var(--travel-color-text-secondary); cursor: pointer; font-size: 14px; padding: 8px 12px; border-radius: 24px; }
button:hover { color: var(--travel-color-brand-strong); background: var(--travel-color-brand-soft); }
.intro { text-align: center; margin-top: auto; }
.intro svg { width: 76px; height: 76px; }
.intro h2 { font-size: clamp(26px, 3vw, 36px); font-weight: 700; margin: 18px 0 8px; letter-spacing: -.04em; }
.intro p { color: var(--travel-color-text-secondary); margin: 0; }
.welcome { overflow-y: auto; }
.welcome .composer { margin: 8px 0 auto; padding-bottom: 7vh; }
.thread { overflow: auto; flex: 1; min-height: 0; padding-right: 8px; scrollbar-width: thin; }
article { margin-bottom: 26px; font-size: 16px; line-height: 1.85; overflow-wrap: anywhere; }
.question { white-space: pre-wrap; width: fit-content; max-width: 85%; margin-left: auto; padding: 10px 18px; border-radius: 22px 22px 5px 22px; background: var(--travel-color-bg-subtle); }
.answer { align-items: start; gap: 14px; }
.answer > svg { width: 40px; height: 40px; flex-shrink: 0; }
.answer > div { min-width: 0; padding-top: 5px; }
.content-text { white-space: pre-wrap; }
.typing { color: var(--travel-color-text-secondary); }
.retry { color: var(--travel-color-brand-strong); padding: 5px 0; }
form { align-items: end; background: var(--travel-color-bg-subtle); border-radius: 20px; padding: 14px 16px 14px 22px; }
form:focus-within { box-shadow: 0 0 0 2px var(--travel-color-brand-soft); }
textarea { flex: 1; min-width: 0; field-sizing: content; max-height: 150px; padding: 8px 0; line-height: 24px; font-size: 16px; background: transparent; border: 0; outline: none; resize: none; }
.send { background: var(--travel-color-brand); color: white; width: 40px; height: 40px; font-size: 19px; justify-content: center; }
.send:hover { background: var(--travel-color-brand-strong); color: white; }
.send:disabled { opacity: .55; cursor: default; }
.prompts { justify-content: center; flex-wrap: wrap; margin-top: 16px; }
.prompts button { border: 1px solid var(--travel-color-border); font-size: 13px; }
@media (max-width: 600px) {
  .assistant { padding: 14px 0 max(14px, env(safe-area-inset-bottom)); gap: 14px; }
  .intro svg { width: 62px; height: 62px; }
  .answer { gap: 9px; }
  .answer > svg { width: 34px; height: 34px; }
  article { font-size: 15px; }
  form { padding: 9px 10px 9px 16px; }
  .prompts { gap: 7px; }
  .prompts button { padding: 8px 10px; }
}
</style>
