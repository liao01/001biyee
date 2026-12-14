<template>
  <main class="operations" :aria-busy="busy">
    <header>
      <div>
        <h1>AI 运营与异步任务</h1>
        <p>调用与内容风险统计覆盖最近 24 小时。时间按 UTC 显示。</p>
      </div>
      <a-button :loading="busy" @click="refresh">刷新</a-button>
    </header>
    <a-alert v-if="error" type="error" show-icon :message="error" />
    <a-alert v-if="notice" type="success" show-icon :message="notice" />
    <a-spin :spinning="busy">
      <template v-if="board">
        <section>
          <h2>AI 调用</h2>
          <p>费用按币种分别合计，仅计入提供了有效账单的调用。未提供费用的调用列为未知。</p>
          <div v-if="board.calls.length" class="scroll">
            <table>
              <thead><tr><th>能力</th><th>模型</th><th>模板版本</th><th>调用次数</th><th>平均耗时</th><th>失败次数</th><th>失败率</th><th>已知费用</th><th>费用未知</th></tr></thead>
              <tbody>
                <tr v-for="item in board.calls" :key="JSON.stringify([item.capability, item.model, item.template])">
                  <th>{{ item.capability }}</th><td>{{ item.model }}</td><td>{{ item.template }}</td>
                  <td>{{ item.calls }}</td><td>{{ item.averageMs }} ms</td><td>{{ item.failures }}</td>
                  <td>{{ (item.failureRate * 100).toFixed(2) }}%</td>
                  <td>{{ Object.entries(item.costs).map(([unit, amount]) => unit + ' ' + amount).join(' / ') || '—' }}</td>
                  <td>{{ item.unknownCosts }}</td>
                </tr>
              </tbody>
            </table>
          </div>
          <a-empty v-else description="暂无调用记录" />
        </section>
        <section>
          <h2>内容风险</h2>
          <p>按送审时间统计，展示当前审核状态。</p>
          <div v-if="board.risks.length" class="scroll">
            <table>
              <thead><tr><th>内容类型</th><th>风险判断</th><th>当前状态</th><th>数量</th></tr></thead>
              <tbody><tr v-for="r in board.risks" :key="JSON.stringify([r.kind, r.risk, r.state])">
                <th>{{ r.kind }}</th><td>{{ r.risk }}</td><td>{{ r.state }}</td><td>{{ r.cases }}</td>
              </tr></tbody>
            </table>
          </div>
          <a-empty v-else description="暂无风险记录" />
        </section>
        <section>
          <h2>异步任务</h2>
          <p>优先显示活动任务，共显示最近 50 条。终止仅结束本次任务，后续定时计划仍会执行。</p>
          <div v-if="board.tasks.length" class="scroll">
            <table>
              <thead><tr><th>任务</th><th>状态</th><th>尝试次数</th><th>最近失败原因</th><th>下次执行</th><th>更新时间</th><th>操作</th></tr></thead>
              <tbody><tr v-for="task in board.tasks" :key="task.id">
                <th>{{ task.name }}<small>{{ task.id }}</small></th><td>{{ task.stateLabel }}</td>
                <td>{{ task.attempts }}</td><td>{{ task.failure || '—' }}</td>
                <td>{{ format(task.nextRun) }}</td><td>{{ format(task.updatedAt) }}</td>
                <td><span v-if="!task.actions.length">—</span>
                  <a-popconfirm v-for="action in task.actions" :key="action"
                    :title="`确定要${board.actions[action]}这条任务吗？`" ok-text="确认" cancel-text="取消"
                    @confirm="decide(task, action)">
                    <a-button type="link" :disabled="busy">{{ board.actions[action] }}</a-button>
                  </a-popconfirm>
                </td>
              </tr></tbody>
            </table>
          </div>
          <a-empty v-else description="暂无任务记录" />
        </section>
      </template>
    </a-spin>
  </main>
</template>

<script setup>
import axios from 'axios'
import { onMounted, ref } from 'vue'
import { BASE_URL } from '../../utils/baseUrl.js'
import { createOperations } from '../../utils/operations.js'

const api = createOperations(axios, `${BASE_URL}/lyw/admin/operations`)
const board = ref(null)
const busy = ref(false)
const notice = ref('')
const error = ref('')
const format = value => value ? value.replace('T', ' ').slice(0, 19) : '—'
const message = e => [401, 403].includes(e.response?.status)
  ? '登录已失效或没有管理权限，请重新登录。'
  : e.response?.status === 409 ? '任务已变化，请刷新后确认。' : '请求失败，请刷新核对任务状态。'

async function refresh() {
  if (busy.value) return
  busy.value = true
  error.value = notice.value = ''
  try { board.value = await api.read() }
  catch (e) { board.value = null; error.value = message(e) }
  finally { busy.value = false }
}

async function decide(task, action) {
  if (busy.value) return
  busy.value = true
  error.value = notice.value = ''
  try {
    await api.decide(task, action)
    notice.value = '操作已记录。'
    board.value = await api.read()
  } catch (e) {
    if (notice.value || [401, 403, 409].includes(e.response?.status)) board.value = null
    error.value = message(e)
  } finally { busy.value = false }
}

onMounted(refresh)
</script>

<style scoped>
.operations { padding: 24px; color: #172033; }
header { display: flex; align-items: center; justify-content: space-between; gap: 16px; }
h1 { font-size: 24px; margin: 0; }
h2 { font-size: 18px; margin: 0; }
p, small { color: #596374; margin: 6px 0 14px; }
small { display: block; font-weight: 400; font-family: monospace; margin-bottom: 0; }
section { background: white; border: 1px solid #e5e8ee; border-radius: 10px; padding: 20px; margin-top: 18px; }
.scroll { overflow: auto; }
table { width: 100%; border-collapse: collapse; white-space: nowrap; font-variant-numeric: tabular-nums; }
td, th { text-align: left; padding: 12px; border-bottom: 1px solid #edf0f4; }
thead { background: #f4f6f9; }
@media (max-width: 700px) { .operations, section { padding: 12px; } }
</style>
