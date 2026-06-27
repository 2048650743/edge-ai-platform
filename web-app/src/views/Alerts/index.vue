<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { AlertTriangle, Clock, Filter, RefreshCw, Search } from 'lucide-vue-next'
import { getCaseAlerts } from '../../api/ecg'
import PaginationFooter from '../../components/PaginationFooter/index.vue'
import { getDiagnosisLabel } from '../../utils/diagnosis'

type AlertItem = {
  requestId: string
  patientId: string
  patientName?: string
  predictedLabel: string
  predictedClass: string
  finalLabel?: string
  finalClass?: string
  finalRiskLevel?: string
  confidence: number
  riskLevel: 'HIGH' | 'MEDIUM' | 'LOW'
  createdAt: string
}

const alertList = ref<AlertItem[]>([])
const loading = ref(true)
const errorMsg = ref('')
const selectedRisk = ref<'ALL' | 'HIGH' | 'MEDIUM' | 'LOW'>('ALL')
const keyword = ref('')
const minConfidence = ref(0)
const selectedItem = ref<AlertItem | null>(null)
const currentPage = ref(1)
const pageSize = ref(9)

const summary = computed(() => {
  const total = alertList.value.length
  const high = alertList.value.filter((x) => (x.finalRiskLevel || x.riskLevel) === 'HIGH').length
  const medium = alertList.value.filter((x) => (x.finalRiskLevel || x.riskLevel) === 'MEDIUM').length
  return { total, high, medium }
})

const filteredAlerts = computed(() => {
  return alertList.value
    .filter((item) => selectedRisk.value === 'ALL' || (item.finalRiskLevel || item.riskLevel) === selectedRisk.value)
    .filter((item) => {
      if (!keyword.value) return true
      const k = keyword.value.toLowerCase()
      return item.patientId.toLowerCase().includes(k) || item.requestId.toLowerCase().includes(k)
    })
    .filter((item) => ((item.confidence || 0) * 100) >= minConfidence.value)
    .sort((a, b) => new Date(b.createdAt).getTime() - new Date(a.createdAt).getTime())
})

const totalPages = computed(() => Math.max(1, Math.ceil(filteredAlerts.value.length / pageSize.value)))
const pagedAlerts = computed(() => {
  const start = (currentPage.value - 1) * pageSize.value
  return filteredAlerts.value.slice(start, start + pageSize.value)
})

async function loadAlerts() {
  loading.value = true
  errorMsg.value = ''
  try {
    const res: any = await getCaseAlerts(60)
    alertList.value = Array.isArray(res) ? res : []
    currentPage.value = 1
  } catch (err: any) {
    errorMsg.value = err.message || '告警数据加载失败'
  } finally {
    loading.value = false
  }
}

function formatDate(value: string) {
  if (!value) return ''
  return new Date(value).toLocaleString('zh-CN', {
    year: 'numeric',
    month: '2-digit',
    day: '2-digit',
    hour: '2-digit',
    minute: '2-digit'
  })
}

function riskClass(level: string) {
  if (level === 'HIGH') return 'bg-rose-500/20 text-rose-100 border-rose-300/40'
  if (level === 'MEDIUM') return 'bg-amber-500/20 text-amber-100 border-amber-300/40'
  return 'bg-emerald-500/20 text-emerald-100 border-emerald-300/40'
}

onMounted(loadAlerts)

watch([selectedRisk, keyword, minConfidence, pageSize], () => {
  currentPage.value = 1
})

watch(totalPages, (pages) => {
  if (currentPage.value > pages) currentPage.value = pages
})
</script>

<template>
  <main class="mx-auto w-full max-w-7xl px-2 py-4 sm:px-6 lg:px-8 sm:py-8">
    <section class="glass-panel rise-in relative overflow-hidden p-4 sm:p-6">
      <div class="pointer-events-none absolute -right-12 top-0 h-24 w-24 rounded-full bg-rose-300/10 blur-2xl"></div>
      <div class="flex flex-wrap items-center justify-between gap-4">
        <div>
          <p class="text-xs uppercase tracking-[0.16em] text-rose-100/80">风险监测</p>
          <h2 class="mt-1 text-2xl font-semibold text-white">告警中心</h2>
          <p class="mt-2 text-sm text-slate-300">按风险等级、置信度和关键词筛选，优先定位需要立即处理的病例。</p>
        </div>
        <button class="glass-btn text-sm" @click="loadAlerts">
          <span class="inline-flex items-center gap-2">
            <RefreshCw class="h-4 w-4" />
            刷新
          </span>
        </button>
      </div>
    </section>

    <section class="mt-6 grid gap-4 md:grid-cols-3">
      <div class="glass-panel p-4">
        <div class="text-xs text-slate-300">告警总数</div>
        <div class="mt-2 text-2xl font-semibold text-white">{{ summary.total }}</div>
      </div>
      <div class="glass-panel p-4">
        <div class="text-xs text-slate-300">高风险</div>
        <div class="mt-2 text-2xl font-semibold text-rose-200">{{ summary.high }}</div>
      </div>
      <div class="glass-panel p-4">
        <div class="text-xs text-slate-300">中风险</div>
        <div class="mt-2 text-2xl font-semibold text-amber-200">{{ summary.medium }}</div>
      </div>
    </section>

    <section class="mt-4 sm:mt-6 glass-panel p-4">
      <div class="grid gap-3 sm:grid-cols-[180px_1fr_220px]">
        <div class="flex items-center gap-2 text-xs text-slate-300">
          <Filter class="h-4 w-4" />
          风险级别
        </div>
        <div class="relative">
          <Search class="pointer-events-none absolute left-2.5 top-1/2 h-4 w-4 -translate-y-1/2 text-slate-400" />
          <input v-model="keyword" class="glass-input has-icon w-full text-sm" placeholder="搜索患者编号或病例编号" />
        </div>
        <div class="flex items-center justify-start sm:justify-end text-xs text-slate-300">最小置信度：{{ minConfidence }}%</div>
      </div>

      <div class="mt-3 grid gap-3 sm:grid-cols-[180px_1fr]">
        <select v-model="selectedRisk" class="glass-input w-full text-sm">
          <option value="ALL">全部</option>
          <option value="HIGH">高风险</option>
          <option value="MEDIUM">中风险</option>
          <option value="LOW">低风险</option>
        </select>
        <input v-model="minConfidence" type="range" min="0" max="99" step="1" class="w-full accent-cyan-300" />
      </div>
    </section>

    <div v-if="loading" class="mt-6 glass-panel flex items-center justify-center py-20">
      <div class="h-8 w-8 animate-spin rounded-full border-2 border-cyan-300 border-t-transparent"></div>
    </div>
    <div v-else-if="errorMsg" class="mt-6 rounded-xl border border-rose-400/30 bg-rose-500/10 px-4 py-3 text-sm text-rose-100">{{ errorMsg }}</div>
    <div v-else-if="filteredAlerts.length === 0" class="mt-6 glass-panel p-10 text-center text-sm text-slate-300">当前筛选条件下暂无告警。</div>

    <div v-else class="mt-6 grid gap-4 md:grid-cols-2 xl:grid-cols-3">
      <article v-for="item in pagedAlerts" :key="item.requestId" class="glass-panel p-4">
        <div class="flex items-center justify-between">
          <span class="rounded-full border px-2 py-1 text-[11px]" :class="riskClass(item.finalRiskLevel || item.riskLevel)">{{ item.finalRiskLevel || item.riskLevel }}</span>
          <span class="inline-flex items-center gap-1 text-[11px] text-slate-300">
            <Clock class="h-3.5 w-3.5" />
            {{ formatDate(item.createdAt) }}
          </span>
        </div>
        <div class="mt-3 text-xs text-slate-300">患者：{{ item.patientName ? item.patientName + ' (' + item.patientId + ')' : item.patientId }}</div>
        <div class="mt-1 text-lg font-semibold text-white">{{ getDiagnosisLabel(item.finalLabel || item.predictedLabel, item.finalClass || item.predictedClass) }}</div>
        <div class="mt-1 text-xs text-slate-300">置信度：{{ ((item.confidence || 0) * 100).toFixed(1) }}%</div>
        <button class="mt-4 rounded-lg border border-cyan-300/40 px-3 py-1.5 text-xs text-cyan-100 hover:bg-cyan-400/15" @click="selectedItem = item">
          查看病例
        </button>
      </article>
    </div>

    <PaginationFooter
      :total-items="filteredAlerts.length"
      v-model:currentPage="currentPage"
      v-model:pageSize="pageSize"
      :page-size-options="[6, 9, 12, 18]"
      item-label="条"
    />

    <div v-if="selectedItem" class="fixed inset-0 z-50 flex items-center justify-center bg-slate-950/70 p-4 backdrop-blur-sm">
      <div class="glass-panel w-full max-w-xl p-6">
        <div class="flex items-center justify-between">
          <h3 class="inline-flex items-center gap-2 text-lg font-semibold text-white">
            <AlertTriangle class="h-5 w-5 text-rose-200" />
            告警病例详情
          </h3>
          <button class="text-xs text-slate-300 hover:text-white" @click="selectedItem = null">关闭</button>
        </div>
        <div class="mt-4 space-y-2 text-sm">
          <p class="text-slate-200">患者：<span class="text-white">{{ selectedItem.patientName ? selectedItem.patientName + ' (' + selectedItem.patientId + ')' : selectedItem.patientId }}</span></p>
          <p class="text-slate-200">诊断结论：<span class="text-white">{{ getDiagnosisLabel(selectedItem.finalLabel || selectedItem.predictedLabel, selectedItem.finalClass || selectedItem.predictedClass) }} ({{ selectedItem.finalClass || selectedItem.predictedClass }})</span></p>
          <p v-if="selectedItem.finalClass && selectedItem.finalClass !== selectedItem.predictedClass" class="text-slate-200 text-xs">
            原始AI预测：<span class="text-amber-300">{{ getDiagnosisLabel(selectedItem.predictedLabel, selectedItem.predictedClass) }}</span>
          </p>
          <p class="text-slate-200">
            风险等级：
            <span :class="(selectedItem.finalRiskLevel || selectedItem.riskLevel) === 'HIGH' ? 'text-rose-200' : (selectedItem.finalRiskLevel || selectedItem.riskLevel) === 'MEDIUM' ? 'text-amber-200' : 'text-emerald-200'">
              {{ selectedItem.finalRiskLevel || selectedItem.riskLevel }}
            </span>
          </p>
          <p class="text-slate-200">置信度：<span class="text-cyan-100">{{ ((selectedItem.confidence || 0) * 100).toFixed(1) }}%</span></p>
          <p class="text-[11px] text-slate-300">病例编号：{{ selectedItem.requestId }}</p>
          <p class="text-[11px] text-slate-300">创建时间：{{ formatDate(selectedItem.createdAt) }}</p>
        </div>
      </div>
    </div>
  </main>
</template>
