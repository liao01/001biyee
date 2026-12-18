<template>
  <main class="dashboard">
    <header>
      <div>
        <small>管理后台</small>
        <h1>运营概览</h1>
      </div>
      <div class="range" role="group" aria-label="发帖趋势范围">
        <button v-for="n in [7, 30]" :key="n" type="button" :aria-pressed="days === n"
          @click="days = n; selected = null">近 {{ n }} 天</button>
      </div>
    </header>

    <dl class="metrics">
      <div v-for="metric in metrics" :key="metric.key">
        <dt>{{ metric.label }}</dt>
        <dd>{{ values[metric.key]?.toLocaleString() ?? '—' }}</dd>
      </div>
    </dl>

    <section aria-label="发帖趋势">
      <h2>发帖趋势</h2>
      <p v-if="!series.length" role="status">{{ chartStatus }}</p>
      <template v-else>
        <div class="summary">
          <span>近 {{ days }} 天共 {{ total.toLocaleString() }} 篇</span>
          <strong>{{ current.date }}　{{ current.num }} 篇</strong>
        </div>
        <div class="bars">
          <button v-for="item in series" :key="item.date" type="button"
            :aria-label="item.date + ' 发帖 ' + item.num + ' 篇'" :aria-pressed="current === item"
            @focus="selected = item" @click="selected = item" @mouseenter="selected = item">
            <span :style="{ height: (item.num / peak * 100) + '%' }"></span>
          </button>
        </div>
        <div class="summary"><span>{{ series[0].date }}</span><span>{{ series.at(-1).date }}</span></div>
      </template>
    </section>
  </main>
</template>

<script setup>
import { computed, onMounted, ref } from 'vue'
import axios from 'axios'
import { message } from 'ant-design-vue'
import { BASE_URL } from '../../utils/baseUrl'

const metrics = [
  { key: 'onlineCount', label: '当前在线人数', path: 'query-statistic' },
  { key: 'dau', label: '今日活跃用户', path: 'dau' },
  { key: 'postDayCount', label: '今日发帖总数', path: 'postDayCount' },
  { key: 'todayNewUsers', label: '今日注册数', path: 'RegisterUserCount' },
  { key: 'postCount', label: '发帖总数', path: 'postCount' },
  { key: 'totalCount', label: '用户总数', path: 'UserCount' },
]
const values = ref({})
const trend = ref([])
const chartStatus = ref('正在加载发帖趋势…')
const days = ref(30)
const selected = ref(null)
const series = computed(() => trend.value.slice(-days.value))
const current = computed(() => selected.value ?? series.value.at(-1))
const total = computed(() => series.value.reduce((sum, item) => sum + Number(item.num), 0))
const peak = computed(() => Math.max(1, ...series.value.map(item => item.num)))

async function report(path) {
  const { data } = await axios.get(BASE_URL + '/lyw/admin/report/' + path)
  if (!data.success) throw new Error(data.message)
  return data.content
}

onMounted(async () => {
  for (const { key, path, label } of metrics) {
    report(path)
      .then(result => { values.value[key] = result[key] })
      .catch(() => message.error(label + '加载失败'))
  }
  try {
    const result = await report('postCount30Days')
    trend.value = result.selectDailyPostCountLast30Days ?? []
    chartStatus.value = '暂无发帖数据'
  } catch {
    chartStatus.value = '发帖趋势加载失败，请刷新重试'
  }
})
</script>

<style scoped>
.dashboard {
  --accent: #126659;
  color: #192e2c;
  background: #f5f8f7;
  padding: clamp(14px, 2vw, 32px);
  border-radius: 18px;
  container-type: inline-size;
}
header, .summary, .bars, .range { display: flex; align-items: center; justify-content: space-between; gap: 10px; }
header, .summary { flex-wrap: wrap; }
small, dt, .summary { color: #586c67; font-size: 14px; }
h1 { margin: 6px 0 0; font-size: 32px; }
h2 { margin: 0 0 18px; font-size: 22px; }
button { background: white; border: 0; cursor: pointer; }
.range button { padding: 9px 18px; border-radius: 24px; }
.range button[aria-pressed=true] { color: white; background: var(--accent); }
.metrics, section { background: white; padding: clamp(16px, 3cqw, 40px); border-radius: 18px; }
.metrics { margin: 24px 0 18px; display: grid; grid-template-columns: repeat(6, minmax(0, 1fr)); gap: 18px; }
dd { margin: 8px 0 0; font-size: clamp(21px, 2.5cqw, 32px); font-weight: 700; overflow-wrap: anywhere; }
.metrics div:first-child dd, strong { color: var(--accent); }
.bars {
  height: clamp(220px, 34vh, 420px);
  margin: 18px 0 12px;
  gap: 0;
  background: repeating-linear-gradient(#e6eeeb 0 1px, transparent 1px 25%);
  border-bottom: 1px solid #dce6e3;
}
.bars button { display: flex; align-items: end; justify-content: center; flex: 1; height: 100%; padding: 0; background: transparent; }
.bars span { width: 72%; max-width: 80px; border-radius: 6px 6px 0 0; background: #79bbad; }
.bars [aria-pressed=true] span { background: var(--accent); }
.bars [aria-pressed=true] { background: #12665909; }
@container (max-width: 880px) { .metrics { grid-template-columns: repeat(3, minmax(0, 1fr)); } }
@container (max-width: 480px) {
  .metrics { grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 14px; }
  dt, .summary { font-size: 12px; }
  .range button { padding: 8px 12px; }
}
</style>
