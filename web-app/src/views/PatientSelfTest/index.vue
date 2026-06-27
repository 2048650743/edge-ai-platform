<script setup lang="ts">
import { ref, computed, onMounted } from 'vue'
import { Clock, Search, X, AlertTriangle, Activity, Filter } from 'lucide-vue-next'
import { getPatientSelfTests } from '../../api/patient'
import { getDiagnosisLabel } from '../../utils/diagnosis'

const loading = ref(true)
const errorMsg = ref('')
const tests = ref<any[]>([])
const searchQuery = ref('')
const filterRisk = ref('ALL')

async function loadTests() {
  loading.value = true
  errorMsg.value = ''
  try {
    const res: any = await getPatientSelfTests()
    tests.value = res?.data || []
  } catch (e: any) {
    errorMsg.value = e?.message || '加载失败'
  } finally {
    loading.value = false
  }
}

const filteredTests = computed(() => {
  let list = tests.value
  if (searchQuery.value.trim()) {
    const q = searchQuery.value.trim().toLowerCase()
    list = list.filter((t) =>
      (t.patientId && t.patientId.toLowerCase().includes(q)) ||
      (t.predictedLabel && t.predictedLabel.toLowerCase().includes(q)) ||
      (t.requestId && t.requestId.toLowerCase().includes(q))
    )
  }
  if (filterRisk.value !== 'ALL') {
    list = list.filter((t) => t.riskLevel === filterRisk.value)
  }
  return list
})

function formatTime(ts: string) {
  if (!ts) return '-'
  return new Date(ts).toLocaleString('zh-CN')
}

function riskBadge(level: string) {
  const map: Record<string, string> = {
    HIGH: 'bg-red-500/15 text-red-400 ring-1 ring-red-500/30',
    MEDIUM: 'bg-yellow-500/15 text-yellow-400 ring-1 ring-yellow-500/30',
    LOW: 'bg-green-500/15 text-green-400 ring-1 ring-green-500/30',
  }
  return map[level?.toUpperCase()] || 'bg-gray-500/15 text-gray-400 ring-1 ring-gray-500/30'
}

function formatConfidence(val: any) {
  const n = Number(val)
  return isNaN(n) ? '-' : (n * 100).toFixed(1) + '%'
}

onMounted(loadTests)
</script>

<template>
  <main class="mx-auto w-full max-w-7xl px-2 py-4 sm:px-6 lg:px-8 sm:py-8">
    <section class="glass-panel rise-in relative overflow-hidden p-4 sm:p-6">
      <div class="pointer-events-none absolute -left-12 top-0 h-24 w-24 rounded-full bg-pink-300/10 blur-2xl"></div>
      <div class="flex flex-wrap items-center justify-between gap-4">
        <div>
          <p class="text-xs uppercase tracking-[0.16em] text-pink-100/80">自测数据</p>
          <h2 class="mt-1 text-2xl font-semibold text-white">患者自测数据</h2>
          <p class="mt-2 text-sm text-slate-300">来自 App 端的自我检测记录</p>
        </div>
      </div>
    </section>

    <section class="mt-4 sm:mt-6 glass-panel p-4">
      <div class="grid gap-3 sm:grid-cols-[1fr_180px]">
        <div class="relative">
          <Search class="pointer-events-none absolute left-2.5 top-1/2 h-4 w-4 -translate-y-1/2 text-slate-400" />
          <input v-model="searchQuery" type="text" placeholder="搜索患者ID、诊断..."
            class="glass-input has-icon w-full text-sm" />
        </div>
        <select v-model="filterRisk" class="glass-input w-full text-sm">
          <option value="ALL">全部风险</option>
          <option value="HIGH">高风险</option>
          <option value="MEDIUM">中风险</option>
          <option value="LOW">低风险</option>
        </select>
      </div>
      <div class="mt-3 text-sm text-slate-300">
        共 <strong class="text-white">{{ filteredTests.length }}</strong> 条记录
      </div>
    </section>

    <div v-if="loading" class="mt-6 glass-panel flex items-center justify-center py-20">
      <div class="h-8 w-8 animate-spin rounded-full border-2 border-cyan-300 border-t-transparent"></div>
    </div>

    <div v-else-if="errorMsg" class="mt-6 glass-panel flex flex-col items-center justify-center py-20">
      <AlertTriangle class="mb-3 h-10 w-10 text-red-400" />
      <p class="text-sm text-red-400">{{ errorMsg }}</p>
      <button @click="loadTests" class="glass-btn mt-4 text-sm">重试</button>
    </div>

    <div v-else-if="filteredTests.length === 0" class="mt-6 glass-panel p-10 text-center text-sm text-slate-300">
      暂无自测数据
      <p v-if="searchQuery" class="mt-1 text-slate-400">尝试修改搜索条件</p>
    </div>

    <div v-else class="mt-6 grid gap-4 md:grid-cols-2 xl:grid-cols-2">
      <article v-for="t in filteredTests" :key="t.requestId" class="glass-panel p-4">
        <div class="flex items-center justify-between">
          <div>
            <div class="text-lg font-semibold text-white">{{ t.patientName || t.patientId || '未知患者' }}</div>
            <div class="text-xs text-slate-300">{{ t.requestId ? t.requestId.slice(0, 12) + '...' : '-' }}</div>
          </div>
          <span class="rounded-full border px-2 py-1 text-[11px]" :class="riskBadge(t.riskLevel)">
            {{ t.riskLevel || 'UNKNOWN' }}
          </span>
        </div>

        <div class="mt-3">
          <div class="text-sm font-medium text-white">{{ getDiagnosisLabel(t.predictedLabel, t.predictedClass) || '未知' }}</div>
          <div class="mt-2 flex flex-wrap gap-3 text-xs text-slate-300">
            <span class="flex items-center gap-1"><Clock class="h-3.5 w-3.5" /> {{ formatTime(t.createdAt || t.updatedAt) }}</span>
            <span class="flex items-center gap-1"><Activity class="h-3.5 w-3.5" /> 置信度 {{ formatConfidence(t.confidence) }}</span>
          </div>
        </div>

        <div class="mt-3 flex items-center gap-2 border-t border-white/10 pt-3">
          <span class="rounded-full bg-pink-500/15 px-2.5 py-1 text-[11px] text-pink-300">App 自测</span>
        </div>
      </article>
    </div>
  </main>
</template>
