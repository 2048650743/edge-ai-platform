<script setup lang="ts">
import { ref, computed, onMounted } from 'vue'
import { Clock, HeartPulse, Search, X, AlertTriangle, Activity, Filter } from 'lucide-vue-next'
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
  <div class="mx-auto w-full max-w-7xl px-4 py-6 sm:px-6 lg:px-8">
    <!-- Header bar (像历史诊断一样的大标题栏) -->
    <div class="mb-6 rounded-2xl border border-white/10 bg-gradient-to-br from-white/[0.04] to-white/[0.02] px-6 py-5">
      <div class="flex flex-col gap-4 sm:flex-row sm:items-center sm:justify-between">
        <div class="flex items-center gap-4">
          <div class="flex h-12 w-12 items-center justify-center rounded-xl bg-pink-500/20">
            <HeartPulse class="h-6 w-6 text-pink-400" />
          </div>
          <div>
            <h1 class="text-xl font-bold text-white">患者自测数据</h1>
            <p class="mt-0.5 text-sm text-white/40">来自 App 端的自我检测记录</p>
          </div>
        </div>
        <!-- Search -->
        <div class="relative w-full sm:w-80">
          <Search class="pointer-events-none absolute left-3 top-1/2 h-4 w-4 -translate-y-1/2 text-white/30" />
          <input v-model="searchQuery" type="text" placeholder="搜索患者ID、诊断..."
            class="w-full rounded-xl border border-white/10 bg-white/5 py-2.5 pl-10 pr-10 text-sm text-white placeholder-white/30 outline-none transition focus:border-pink-500/50 focus:bg-white/10" />
          <button v-if="searchQuery" @click="searchQuery = ''"
            class="absolute right-3 top-1/2 -translate-y-1/2 text-white/30 hover:text-white/60">
            <X class="h-4 w-4" />
          </button>
        </div>
      </div>
      <!-- Filter row -->
      <div class="mt-4 flex flex-wrap items-center gap-3">
        <Filter class="h-4 w-4 text-white/30" />
        <select v-model="filterRisk"
          class="rounded-lg border border-white/10 bg-white/5 px-3 py-1.5 text-sm text-white/70 outline-none transition focus:border-pink-500/50">
          <option value="ALL">全部风险</option>
          <option value="HIGH">高风险</option>
          <option value="MEDIUM">中风险</option>
          <option value="LOW">低风险</option>
        </select>
        <span class="text-sm text-white/30">共 <strong class="text-white/60">{{ filteredTests.length }}</strong> 条记录</span>
      </div>
    </div>

    <!-- Loading -->
    <div v-if="loading" class="flex justify-center py-24">
      <div class="h-8 w-8 animate-spin rounded-full border-2 border-white/20 border-t-pink-400" />
    </div>

    <!-- Error -->
    <div v-else-if="errorMsg" class="flex flex-col items-center justify-center py-24">
      <AlertTriangle class="mb-3 h-10 w-10 text-red-400" />
      <p class="text-sm text-red-400/80">{{ errorMsg }}</p>
      <button @click="loadTests" class="mt-4 rounded-lg border border-white/10 bg-white/5 px-5 py-2 text-sm text-white/60 hover:bg-white/10">
        重试
      </button>
    </div>

    <!-- Empty -->
    <div v-else-if="filteredTests.length === 0" class="flex flex-col items-center justify-center py-24">
      <HeartPulse class="mb-3 h-14 w-14 text-white/10" />
      <p class="text-base text-white/30">暂无自测数据</p>
      <p v-if="searchQuery" class="mt-1 text-sm text-white/20">尝试修改搜索条件</p>
    </div>

    <!-- Cards -->
    <div v-else class="grid gap-4 md:grid-cols-2 xl:grid-cols-2">
      <div v-for="t in filteredTests" :key="t.requestId"
        class="group rounded-2xl border border-white/10 bg-white/[0.03] p-6 transition-all hover:border-white/20 hover:bg-white/[0.06] hover:shadow-lg hover:shadow-pink-500/5">
        <!-- Top: Patient + Risk -->
        <div class="mb-4 flex items-start justify-between">
          <div class="flex items-center gap-3">
            <div class="flex h-10 w-10 items-center justify-center rounded-lg bg-pink-500/15">
              <span class="text-sm font-bold text-pink-400">{{ (t.patientName || t.patientId || '?').charAt(0).toUpperCase() }}</span>
            </div>
            <div>
              <p class="text-sm font-medium text-white">{{ t.patientName || t.patientId || '未知患者' }}</p>
              <p class="mt-0.5 text-xs text-white/30">{{ t.requestId ? t.requestId.slice(0, 12) + '...' : '-' }}</p>
            </div>
          </div>
          <span class="shrink-0 rounded-full px-3 py-1 text-xs font-medium" :class="riskBadge(t.riskLevel)">
            {{ t.riskLevel || 'UNKNOWN' }}
          </span>
        </div>

        <!-- Diagnosis -->
        <div class="mb-4">
          <p class="text-base font-semibold text-white">{{ getDiagnosisLabel(t.predictedLabel, t.predictedClass) || '未知' }}</p>
          <div class="mt-2 flex flex-wrap gap-3 text-xs text-white/40">
            <span class="flex items-center gap-1"><Clock class="h-3.5 w-3.5" /> {{ formatTime(t.createdAt || t.updatedAt) }}</span>
            <span class="flex items-center gap-1"><Activity class="h-3.5 w-3.5" /> 置信度 {{ formatConfidence(t.confidence) }}</span>
          </div>
        </div>

        <!-- Footer tags -->
        <div class="flex items-center gap-2 border-t border-white/10 pt-3">
          <span class="rounded-md bg-pink-500/10 px-2.5 py-1 text-xs text-pink-400/80">App 自测</span>
        </div>
      </div>
    </div>
  </div>
</template>
