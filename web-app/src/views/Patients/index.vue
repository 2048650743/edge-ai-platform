<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref, watch } from 'vue'
import { Activity, ChevronDown, ChevronUp, Eye, RefreshCw, Search, Users, History, UserSearch } from 'lucide-vue-next'
import { getEcgHistory } from '../../api/ecg'
import PaginationFooter from '../../components/PaginationFooter/index.vue'
import { getDiagnosisLabel } from '../../utils/diagnosis'

type HistoryItem = {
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
  status: string
}

type PatientCard = {
  patientId: string
  patientName?: string
  totalCases: number
  latestAt: string
  latestRisk: 'HIGH' | 'MEDIUM' | 'LOW'
  avgConfidence: number
  cases: HistoryItem[]
}

const loading = ref(true)
const errorMsg = ref('')
const keyword = ref('')
const exactPatientId = ref('')
const patientDropdownOpen = ref(false)
const riskFilter = ref<'ALL' | 'HIGH' | 'MEDIUM' | 'LOW'>('ALL')
const historyList = ref<HistoryItem[]>([])
const selectedCase = ref<HistoryItem | null>(null)
const selectedPatient = ref<PatientCard | null>(null)
const currentPage = ref(1)
const pageSize = ref(9)
const expandedPatients = ref<Set<string>>(new Set())

const patientOptions = computed(() => {
  const values = new Set<string>()
  for (const item of historyList.value) {
    if (item?.patientId) values.add(item.patientId)
  }
  return Array.from(values)
})

function handleClickOutside(event: MouseEvent) {
  const target = event.target as HTMLElement
  if (!target.closest('.patient-select-wrapper')) {
    patientDropdownOpen.value = false
  }
}

onMounted(() => {
  document.addEventListener('click', handleClickOutside)
})

onUnmounted(() => {
  document.removeEventListener('click', handleClickOutside)
})

function selectPatient(patientId: string) {
  exactPatientId.value = patientId
  patientDropdownOpen.value = false
}

const patientCards = computed<PatientCard[]>(() => {
  const grouped = new Map<string, HistoryItem[]>()
  historyList.value.forEach((item) => {
    if (!grouped.has(item.patientId)) grouped.set(item.patientId, [])
    grouped.get(item.patientId)!.push(item)
  })

  const cards: PatientCard[] = []
  grouped.forEach((cases, patientId) => {
    const sorted = [...cases].sort((a, b) => new Date(b.createdAt).getTime() - new Date(a.createdAt).getTime())
    const avgConfidence = sorted.reduce((sum, item) => sum + (item.confidence || 0), 0) / Math.max(sorted.length, 1)
    cards.push({
      patientId,
      patientName: sorted[0]?.patientName,
      totalCases: sorted.length,
      latestAt: sorted[0]?.createdAt || '',
      latestRisk: (sorted[0]?.finalRiskLevel || sorted[0]?.riskLevel) as 'HIGH' | 'MEDIUM' | 'LOW' || 'LOW',
      avgConfidence,
      cases: sorted
    })
  })

  return cards.sort((a, b) => new Date(b.latestAt).getTime() - new Date(a.latestAt).getTime())
})

const filteredCards = computed(() => {
  return patientCards.value.filter((card) => {
    const keywordHit = !keyword.value || 
      card.patientId.toLowerCase().includes(keyword.value.toLowerCase()) ||
      (card.patientName && card.patientName.toLowerCase().includes(keyword.value.toLowerCase()))
    const riskHit = riskFilter.value === 'ALL' || card.latestRisk === riskFilter.value
    return keywordHit && riskHit
  })
})

const totalPages = computed(() => Math.max(1, Math.ceil(filteredCards.value.length / pageSize.value)))
const pagedCards = computed(() => {
  const start = (currentPage.value - 1) * pageSize.value
  return filteredCards.value.slice(start, start + pageSize.value)
})

function formatDate(value: string) {
  if (!value) return '-'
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

function togglePatientExpand(patientId: string) {
  if (expandedPatients.value.has(patientId)) {
    expandedPatients.value.delete(patientId)
  } else {
    expandedPatients.value.add(patientId)
  }
}

function isPatientExpanded(patientId: string) {
  return expandedPatients.value.has(patientId)
}

function openPatientHistory(card: PatientCard) {
  selectedPatient.value = card
}

async function searchByPatientId() {
  if (!exactPatientId.value.trim()) {
    loadHistory()
    return
  }
  
  loading.value = true
  errorMsg.value = ''
  try {
    const res: any = await getEcgHistory({ 
      limit: 500,
      patientId: exactPatientId.value.trim()
    })
    historyList.value = Array.isArray(res) ? res : []
    currentPage.value = 1
    
    if (historyList.value.length === 0) {
      errorMsg.value = `未找到患者ID为 "${exactPatientId.value}" 的记录`
    }
  } catch (error: any) {
    errorMsg.value = error.message || '患者档案加载失败'
  } finally {
    loading.value = false
  }
}

async function loadHistory() {
  loading.value = true
  errorMsg.value = ''
  exactPatientId.value = ''
  try {
    const res: any = await getEcgHistory({ limit: 500 })
    historyList.value = Array.isArray(res) ? res : []
    currentPage.value = 1
  } catch (error: any) {
    errorMsg.value = error.message || '患者档案加载失败'
  } finally {
    loading.value = false
  }
}

onMounted(loadHistory)

watch([keyword, riskFilter, pageSize], () => {
  currentPage.value = 1
})

watch(totalPages, (pages) => {
  if (currentPage.value > pages) currentPage.value = pages
})
</script>

<template>
  <main class="mx-auto w-full max-w-7xl px-2 py-4 sm:px-6 lg:px-8 sm:py-8">
    <section class="glass-panel rise-in relative overflow-hidden p-4 sm:p-6">
      <div class="pointer-events-none absolute -left-12 top-0 h-24 w-24 rounded-full bg-cyan-300/10 blur-2xl"></div>
      <div class="flex flex-wrap items-center justify-between gap-4">
        <div>
          <p class="text-xs uppercase tracking-[0.16em] text-cyan-100/80">患者视图</p>
          <h2 class="mt-1 inline-flex items-center gap-2 text-2xl font-semibold text-white">
            <Users class="h-6 w-6 text-cyan-200" />
            患者档案
          </h2>
          <p class="mt-2 text-sm text-slate-300">以患者为中心聚合病例轨迹，辅助识别风险变化与重点复核对象。</p>
        </div>
        <button class="glass-btn text-sm" @click="loadHistory">
          <span class="inline-flex items-center gap-2">
            <RefreshCw class="h-4 w-4" />
            刷新
          </span>
        </button>

      </div>
    </section>

    <section class="mt-4 sm:mt-6 glass-panel p-4">
      <div class="grid gap-3 sm:grid-cols-[1fr_1fr_180px_auto]">
        <div class="patient-select-wrapper relative">
          <div class="relative">
            <UserSearch class="pointer-events-none absolute left-2.5 top-1/2 h-4 w-4 -translate-y-1/2 text-cyan-400 z-10" />
            <input
              v-model="exactPatientId"
              class="glass-input has-icon w-full text-sm border-cyan-500/30 focus:border-cyan-400 pr-8"
              placeholder="输入患者ID精确查询"
              @keyup.enter="searchByPatientId"
              @focus="patientDropdownOpen = true"
              @click.stop="patientDropdownOpen = !patientDropdownOpen"
            />
            <div class="absolute right-3 top-1/2 -translate-y-1/2 pointer-events-none">
              <svg class="w-4 h-4 text-slate-400" :class="{ 'rotate-180': patientDropdownOpen }" fill="none" stroke="currentColor" viewBox="0 0 24 24">
                <path stroke-linecap="round" stroke-linejoin="round" stroke-width="2" d="M19 9l-7 7-7-7"></path>
              </svg>
            </div>
          </div>
          <div v-if="patientDropdownOpen && patientOptions.length > 0" class="absolute z-50 mt-1 w-full max-h-60 overflow-y-auto rounded-lg border border-slate-700/40 bg-slate-900/95 backdrop-blur-sm shadow-xl">
            <div v-for="item in patientOptions" :key="item"
              class="px-3 py-2 text-sm text-slate-300 hover:bg-cyan-400/15 hover:text-white cursor-pointer transition-colors"
              :class="{ 'bg-cyan-400/20 text-white': item === exactPatientId }"
              @click="selectPatient(item)">
              {{ item }}
            </div>
          </div>
        </div>
        <div class="relative">
          <Search class="pointer-events-none absolute left-2.5 top-1/2 h-4 w-4 -translate-y-1/2 text-slate-400" />
          <input v-model="keyword" class="glass-input has-icon w-full text-sm" placeholder="按患者编号模糊搜索" />
        </div>
        <select v-model="riskFilter" class="glass-input w-full text-sm">
          <option value="ALL">全部风险</option>
          <option value="HIGH">高风险</option>
          <option value="MEDIUM">中风险</option>
          <option value="LOW">低风险</option>
        </select>
        <button 
          class="glass-btn text-sm px-4 py-1.5" 
          @click="searchByPatientId"
          :disabled="loading"
        >
          <span class="inline-flex items-center gap-2">
            <UserSearch class="h-4 w-4" />
            精确查询
          </span>
        </button>
      </div>
    </section>

    <div v-if="loading" class="mt-6 glass-panel flex items-center justify-center py-20">
      <div class="h-8 w-8 animate-spin rounded-full border-2 border-cyan-300 border-t-transparent"></div>
    </div>
    <div v-else-if="errorMsg" class="mt-6 rounded-xl border border-rose-400/30 bg-rose-500/10 px-4 py-3 text-sm text-rose-100">{{ errorMsg }}</div>
    <div v-else-if="filteredCards.length === 0" class="mt-6 glass-panel p-10 text-center text-sm text-slate-300">当前筛选条件下暂无患者数据。</div>

    <div v-else class="mt-6 grid gap-4 md:grid-cols-2 xl:grid-cols-3">
      <article v-for="card in pagedCards" :key="card.patientId" class="glass-panel p-4">
        <div class="flex items-center justify-between">
          <div>
            <div class="text-lg font-semibold text-white">{{ card.patientName || '未知患者' }}</div>
            <div class="text-xs text-slate-300">{{ card.patientId }}</div>
          </div>
          <span class="rounded-full border px-2 py-1 text-[11px]" :class="riskClass(card.latestRisk)">{{ card.latestRisk }}</span>
        </div>

        <div class="mt-3 grid grid-cols-2 gap-2 text-xs">
          <div class="rounded-lg border border-slate-700/40 bg-slate-900/30 p-2">
            <div class="text-slate-300">病例数</div>
            <div class="mt-1 text-white">{{ card.totalCases }}</div>
          </div>
          <div class="rounded-lg border border-slate-700/40 bg-slate-900/30 p-2">
            <div class="text-slate-300">平均置信度</div>
            <div class="mt-1 text-cyan-100">{{ (card.avgConfidence * 100).toFixed(1) }}%</div>
          </div>
        </div>

        <div class="mt-3 text-xs text-slate-300">最近诊断时间：{{ formatDate(card.latestAt) }}</div>

        <div class="mt-4 space-y-2">
          <div v-for="item in (isPatientExpanded(card.patientId) ? card.cases : card.cases.slice(0, 3))" :key="item.requestId" class="rounded-lg border border-slate-700/30 bg-slate-900/20 px-3 py-2">
            <div class="flex items-center justify-between gap-2">
              <div class="flex items-center gap-2">
                <span class="rounded-full border px-1.5 py-0.5 text-[10px]" :class="riskClass(item.finalRiskLevel || item.riskLevel)">{{ item.finalRiskLevel || item.riskLevel }}</span>
                <div class="text-xs text-slate-200">{{ getDiagnosisLabel(item.finalLabel || item.predictedLabel, item.finalClass || item.predictedClass) }}</div>
              </div>
              <button class="inline-flex items-center gap-1 text-xs text-cyan-100 hover:text-white" @click="selectedCase = item">
                <Eye class="h-3.5 w-3.5" />
                查看
              </button>
            </div>
            <div class="mt-1 text-[11px] text-slate-400">{{ formatDate(item.createdAt) }} · {{ ((item.confidence || 0) * 100).toFixed(1) }}%</div>
          </div>
        </div>

        <div v-if="card.cases.length > 3" class="mt-3 flex items-center justify-between">
          <button 
            class="flex items-center gap-1 text-xs text-cyan-100 hover:text-white transition" 
            @click="togglePatientExpand(card.patientId)"
          >
            <component :is="isPatientExpanded(card.patientId) ? ChevronUp : ChevronDown" class="h-4 w-4" />
            {{ isPatientExpanded(card.patientId) ? '收起' : `展开全部 (${card.cases.length} 条)` }}
          </button>
          <button 
            class="inline-flex items-center gap-1 text-xs text-slate-300 hover:text-white transition" 
            @click="openPatientHistory(card)"
          >
            <History class="h-3.5 w-3.5" />
            详细历史
          </button>
        </div>
      </article>
    </div>

    <PaginationFooter
      :total-items="filteredCards.length"
      v-model:currentPage="currentPage"
      v-model:pageSize="pageSize"
      :page-size-options="[6, 9, 12, 18]"
      item-label="位"
    />

    <div v-if="selectedCase" class="fixed inset-0 z-50 flex items-center justify-center bg-slate-950/75 p-4 backdrop-blur-sm">
      <div class="glass-panel w-full max-w-xl p-6">
        <div class="flex items-center justify-between">
          <h3 class="inline-flex items-center gap-2 text-lg font-semibold text-white">
            <Activity class="h-5 w-5 text-cyan-200" />
            病例详情
          </h3>
          <button class="text-xs text-slate-300 hover:text-white" @click="selectedCase = null">关闭</button>
        </div>
        <div class="mt-4 space-y-2 text-sm">
          <p class="text-slate-200">患者：<span class="text-white">{{ selectedCase.patientId }}</span></p>
          <p class="text-slate-200">诊断结论：<span class="text-white">{{ getDiagnosisLabel(selectedCase.finalLabel || selectedCase.predictedLabel, selectedCase.finalClass || selectedCase.predictedClass) }} ({{ selectedCase.finalClass || selectedCase.predictedClass }})</span></p>
          <p v-if="selectedCase.finalClass && selectedCase.finalClass !== selectedCase.predictedClass" class="text-slate-200 text-xs">
            原始AI预测：<span class="text-amber-300">{{ getDiagnosisLabel(selectedCase.predictedLabel, selectedCase.predictedClass) }}</span>
          </p>
          <p class="text-slate-200">
            风险等级：
            <span :class="(selectedCase.finalRiskLevel || selectedCase.riskLevel) === 'HIGH' ? 'text-rose-200' : (selectedCase.finalRiskLevel || selectedCase.riskLevel) === 'MEDIUM' ? 'text-amber-200' : 'text-emerald-200'">
              {{ selectedCase.finalRiskLevel || selectedCase.riskLevel }}
            </span>
          </p>
          <p class="text-slate-200">置信度：<span class="text-cyan-100">{{ ((selectedCase.confidence || 0) * 100).toFixed(1) }}%</span></p>
          <p class="text-[11px] text-slate-300">病例编号：{{ selectedCase.requestId }}</p>
          <p class="text-[11px] text-slate-300">诊断时间：{{ formatDate(selectedCase.createdAt) }}</p>
        </div>
      </div>
    </div>

    <div v-if="selectedPatient" class="fixed inset-0 z-50 overflow-y-auto bg-slate-950/75 p-4 backdrop-blur-sm">
      <div class="mx-auto my-4 glass-panel w-full max-w-4xl max-h-[calc(100vh-2rem)] overflow-y-auto p-6">
        <div class="flex items-center justify-between">
          <h3 class="inline-flex items-center gap-2 text-lg font-semibold text-white">
            <History class="h-5 w-5 text-cyan-200" />
            患者诊断历史 - {{ selectedPatient.patientId }}
          </h3>
          <button class="text-xs text-slate-300 hover:text-white" @click="selectedPatient = null">关闭</button>
        </div>
        
        <div class="mt-4 grid grid-cols-3 gap-4 text-sm">
          <div class="rounded-lg border border-slate-700/40 bg-slate-900/30 p-3">
            <div class="text-slate-300">总病例数</div>
            <div class="mt-1 text-2xl font-semibold text-white">{{ selectedPatient.totalCases }}</div>
          </div>
          <div class="rounded-lg border border-slate-700/40 bg-slate-900/30 p-3">
            <div class="text-slate-300">平均置信度</div>
            <div class="mt-1 text-2xl font-semibold text-cyan-100">{{ (selectedPatient.avgConfidence * 100).toFixed(1) }}%</div>
          </div>
          <div class="rounded-lg border border-slate-700/40 bg-slate-900/30 p-3">
            <div class="text-slate-300">最新风险</div>
            <div class="mt-1">
              <span class="rounded-full border px-2 py-1 text-xs" :class="riskClass(selectedPatient.latestRisk)">{{ selectedPatient.latestRisk }}</span>
            </div>
          </div>
        </div>

        <div class="mt-6">
          <h4 class="text-sm font-semibold text-white mb-3">诊断记录列表</h4>
          <div class="space-y-2 max-h-[400px] overflow-y-auto">
            <div v-for="(item, idx) in selectedPatient.cases" :key="item.requestId" class="rounded-lg border border-slate-700/40 bg-slate-900/20 p-3">
              <div class="flex items-center justify-between">
                <div class="flex items-center gap-3">
                  <span class="text-xs text-slate-400 w-6">#{{ idx + 1 }}</span>
                  <span class="rounded-full border px-2 py-0.5 text-[11px]" :class="riskClass(item.finalRiskLevel || item.riskLevel)">{{ item.finalRiskLevel || item.riskLevel }}</span>
                  <span class="text-sm text-white">{{ getDiagnosisLabel(item.finalLabel || item.predictedLabel, item.finalClass || item.predictedClass) }}</span>
                  <span class="text-xs text-slate-400">({{ item.finalClass || item.predictedClass }})</span>
                </div>
                <button class="inline-flex items-center gap-1 text-xs text-cyan-100 hover:text-white" @click="selectedCase = item; selectedPatient = null">
                  <Eye class="h-3.5 w-3.5" />
                  查看详情
                </button>
              </div>
              <div class="mt-2 flex items-center gap-4 text-xs text-slate-400">
                <span>{{ formatDate(item.createdAt) }}</span>
                <span>置信度: {{ ((item.confidence || 0) * 100).toFixed(1) }}%</span>
                <span>编号: {{ item.requestId.slice(0, 12) }}...</span>
              </div>
            </div>
          </div>
        </div>
      </div>
    </div>

  </main>
</template>
