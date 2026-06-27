<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref, watch } from 'vue'
import { Clock, Eye, FileText, History as HistoryIcon, Filter, Search, RotateCcw } from 'lucide-vue-next'
import {
  getCaseExplain,
  getCaseSignal,
  getEcgHistory,
  getBatchReviewStatus,
  updateFinalDiagnosis,
  HistoryFilterParams
} from '../../api/ecg'
import { getPatientAdvices, getPatientFollowups } from '../../api/advice'
import PaginationFooter from '../../components/PaginationFooter/index.vue'
import { useAuthStore } from '../../stores/authStore'
import { getDiagnosisLabel } from '../../utils/diagnosis'
import * as echarts from 'echarts/core'
import { LineChart } from 'echarts/charts'
import { GridComponent, TooltipComponent } from 'echarts/components'
import { CanvasRenderer } from 'echarts/renderers'
import VChart from 'vue-echarts'

echarts.use([GridComponent, TooltipComponent, LineChart, CanvasRenderer])

const authStore = useAuthStore()
const loading = ref(true)
const errorMsg = ref('')
const historyList = ref<any[]>([])
const currentPage = ref(1)
const pageSize = ref(9)
const selectedItem = ref<any | null>(null)
const detailLoading = ref(false)
const detailError = ref('')
const detailSignal = ref<number[]>([])
const detailSamplingRate = ref(250)
const explainWindows = ref<Array<{ start: number; end: number; score: number }>>([])

const waveformStartSec = ref(0)
const waveformEndSec = ref(10)
const waveformZoomPercent = ref(100)

const inputStartSec = ref(0)
const inputEndSec = ref(10)
const inputZoomPercent = ref(100)

const showExplainWindows = ref(false)
const itemAdvice = ref<any | null>(null)
const itemFollowup = ref<any | null>(null)

const filterPatientId = ref('')
const patientDropdownOpen = ref(false)
const filterPredictedClass = ref('ALL')
const filterRiskLevel = ref('ALL')
const filterReviewStatus = ref('ALL')
const reviewedStatusMap = ref<Map<string, boolean>>(new Map())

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
  filterPatientId.value = patientId
  patientDropdownOpen.value = false
}

const predictedClassOptions = [
  { value: 'ALL', label: '全部类型' },
  { value: 'N', label: '正常 (N)' },
  { value: 'S', label: '室上性心动过速 (S)' },
  { value: 'V', label: '室性心动过速 (V)' },
  { value: 'F', label: '融合搏动 (F)' },
  { value: 'Q', label: '未知 (Q)' }
]

const riskLevelOptions = [
  { value: 'ALL', label: '全部风险' },
  { value: 'HIGH', label: '高风险' },
  { value: 'MEDIUM', label: '中风险' },
  { value: 'LOW', label: '低风险' }
]

const reviewStatusOptions = [
  { value: 'ALL', label: '全部状态' },
  { value: 'REVIEWED', label: '已复核' },
  { value: 'NOT_REVIEWED', label: '未复核' }
]

const totalPages = computed(() => Math.max(1, Math.ceil(historyList.value.length / pageSize.value)))
const pagedHistoryList = computed(() => {
  const start = (currentPage.value - 1) * pageSize.value
  return historyList.value.slice(start, start + pageSize.value)
})

const waveformStats = computed(() => {
  const fs = detailSamplingRate.value > 0 ? detailSamplingRate.value : 250
  const totalSec = detailSignal.value.length > 0 ? detailSignal.value.length / fs : 0
  return { fs, totalSec }
})

function clampWaveformWindow() {
  const totalSec = waveformStats.value.totalSec

  let start = Number(inputStartSec.value)
  let end = Number(inputEndSec.value)

  if (!Number.isFinite(start)) start = 0
  if (!Number.isFinite(end)) end = start + 10

  if (start < 0) start = 0
  if (end <= start) end = start + 1

  waveformStartSec.value = Number(start.toFixed(3))
  waveformEndSec.value = Number(end.toFixed(3))

  const zoom = Number(inputZoomPercent.value)
  waveformZoomPercent.value = Number.isFinite(zoom) ? zoom : 100

  if (totalSec <= 0) {
    waveformStartSec.value = 0
    waveformEndSec.value = 1
  }
}

const chartOption = computed(() => {
  const fs = waveformStats.value.fs
  const values = detailSignal.value.length > 0 ? detailSignal.value : [0]
  const totalSec = values.length / fs

  const rawStart = waveformStartSec.value
  const rawEnd = waveformEndSec.value

  const zoomScale = Math.max(waveformZoomPercent.value / 100, 0.1)
  const windowSec = Math.max(1, (rawEnd - rawStart) / zoomScale)

  const center = (rawStart + rawEnd) / 2

  let startSec = center - windowSec / 2
  let endSec = center + windowSec / 2

  startSec = Math.max(0, startSec)
  endSec = Math.min(totalSec, endSec)

  if (endSec <= startSec) {
    endSec = Math.min(totalSec, startSec + 1)
  }

  const startIdx = Math.floor(startSec * fs)
  const endIdx = Math.ceil(endSec * fs)
  const windowValues = values.slice(startIdx, endIdx)

  const maxPoints = 5000
  const step = Math.max(1, Math.ceil(windowValues.length / maxPoints))
  const sampledPoints: Array<[number, number]> = []

  for (let i = 0; i < windowValues.length; i += step) {
    sampledPoints.push([startSec + i / fs, windowValues[i]])
  }

  const explainAreas = explainWindows.value
    .map((item) => {
      const s = item.start / fs
      const e = item.end / fs
      if (e < startSec || s > endSec) return null
      return [{ xAxis: Math.max(startSec, s) }, { xAxis: Math.min(endSec, e) }]
    })
    .filter((item): item is [{ xAxis: number }, { xAxis: number }] => !!item)

  return {
    tooltip: {
      trigger: 'axis',
      backgroundColor: 'rgba(15, 23, 42, 0.95)',
      borderColor: '#334155',
      textStyle: { color: '#f8fafc' }
    },
    grid: { top: 8, bottom: 44, left: 34, right: 10 },
    dataZoom: [
      { type: 'inside', xAxisIndex: 0, startValue: startSec, endValue: endSec },
      { type: 'slider', xAxisIndex: 0, bottom: 8, height: 18, startValue: startSec, endValue: endSec, show: false }
    ],
    xAxis: {
      type: 'value',
      min: startSec,
      max: endSec,
      axisLabel: { color: '#64748b', formatter: (v: number) => `${v.toFixed(1)}s` },
      splitLine: { lineStyle: { color: 'rgba(51, 65, 85, 0.3)' } }
    },
    yAxis: {
      type: 'value',
      splitLine: { lineStyle: { color: 'rgba(51, 65, 85, 0.5)' } },
      axisLabel: { color: '#64748b' }
    },
    series: [
      {
        type: 'line',
        data: sampledPoints,
        smooth: 0.2,
        showSymbol: false,
        lineStyle: { width: 1.5, color: '#38bdf8' },
        markArea:
          explainAreas.length === 0
            ? undefined
            : {
                itemStyle: { color: 'rgba(248, 113, 113, 0.15)' },
                data: explainAreas
              }
      }
    ]
  }
})

async function loadHistory() {
  loading.value = true
  errorMsg.value = ''
  try {
    const params: HistoryFilterParams = {
      limit: 500,
      offset: 0
    }
    if (filterPatientId.value.trim()) {
      params.patientId = filterPatientId.value.trim()
    }
    if (filterPredictedClass.value !== 'ALL') {
      params.predictedClass = filterPredictedClass.value
    }
    if (filterRiskLevel.value !== 'ALL') {
      params.riskLevel = filterRiskLevel.value
    }
    const res: any = await getEcgHistory(params)
    historyList.value = Array.isArray(res) ? res : []
    currentPage.value = 1
    
    if (historyList.value.length > 0) {
      await loadReviewedStatus()
    }
  } catch (err: any) {
    errorMsg.value = err.message || '诊断记录加载失败'
  } finally {
    loading.value = false
  }
}

async function loadReviewedStatus() {
  try {
    const requestIds = historyList.value.map(item => item.requestId).filter(Boolean)
    if (requestIds.length === 0) return
    
    const res: any = await getBatchReviewStatus(requestIds)
    const newMap = new Map<string, boolean>()
    if (res && typeof res === 'object') {
      Object.entries(res).forEach(([key, value]) => {
        newMap.set(key, Boolean(value))
      })
    }
    reviewedStatusMap.value = newMap
  } catch (err) {
    console.error('Failed to load review status:', err)
  }
}

function resetFilters() {
  filterPatientId.value = ''
  filterPredictedClass.value = 'ALL'
  filterRiskLevel.value = 'ALL'
  filterReviewStatus.value = 'ALL'
  loadHistory()
}

const filteredHistoryList = computed(() => {
  if (filterReviewStatus.value === 'ALL') {
    return historyList.value
  }
  return historyList.value.filter(item => {
    const isReviewed = reviewedStatusMap.value.get(item.requestId) || false
    if (filterReviewStatus.value === 'REVIEWED') {
      return isReviewed
    } else {
      return !isReviewed
    }
  })
})

const filteredTotalPages = computed(() => Math.max(1, Math.ceil(filteredHistoryList.value.length / pageSize.value)))

const filteredPagedHistoryList = computed(() => {
  const start = (currentPage.value - 1) * pageSize.value
  return filteredHistoryList.value.slice(start, start + pageSize.value)
})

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

function openDetail(item: any) {
  selectedItem.value = item
}

async function loadDetailSignal(requestId: string) {
  detailLoading.value = true
  detailError.value = ''
  try {
    const res: any = await getCaseSignal(requestId)

    detailSignal.value = Array.isArray(res?.signal)
      ? res.signal.map((v: any) => Number(v)).filter((v: number) => Number.isFinite(v))
      : []

    detailSamplingRate.value = Number(res?.samplingRate) > 0 ? Number(res.samplingRate) : 250

    console.log('signal length:', detailSignal.value.length)
    console.log('samplingRate:', detailSamplingRate.value)
    console.log('totalSec:', detailSignal.value.length / detailSamplingRate.value)

    if (detailSignal.value.length > 0) {
      const totalSec = detailSignal.value.length / detailSamplingRate.value
      waveformStartSec.value = 0
      waveformEndSec.value = totalSec
      waveformZoomPercent.value = 100

      inputStartSec.value = 0
      inputEndSec.value = totalSec
      inputZoomPercent.value = 100
    }
  } catch (error: any) {
    detailSignal.value = []
    detailSamplingRate.value = 250
    detailError.value = error.message || '波形加载失败'
  } finally {
    detailLoading.value = false
  }
}

function loadWaveform() {
  if (detailSignal.value.length === 0) return
  clampWaveformWindow()

  inputStartSec.value = waveformStartSec.value
  inputEndSec.value = waveformEndSec.value
  inputZoomPercent.value = waveformZoomPercent.value
}

async function loadExplain(requestId: string) {
  try {
    const res: any = await getCaseExplain(requestId)
    explainWindows.value = res.windows || []
  } catch {
    explainWindows.value = []
  }
}

async function loadAdviceAndFollowup(patientId: string, requestId: string) {
  itemAdvice.value = null
  itemFollowup.value = null
  try {
    const advices: any = await getPatientAdvices(patientId, { page: 0, size: 100 })
    if (Array.isArray(advices)) {
      itemAdvice.value = advices.find((a: any) => a.caseId === requestId) || advices[0] || null
    }
  } catch {}
  try {
    const followups: any = await getPatientFollowups(patientId, { page: 0, size: 100 })
    if (Array.isArray(followups)) {
      itemFollowup.value = followups.find((f: any) => f.requestId === requestId) || followups[0] || null
    }
  } catch {}
}

function getAdviceTypeClass(type: string) {
  if (type === 'RETEST') return 'bg-cyan-500/20 text-cyan-200'
  if (type === 'CONSULTATION') return 'bg-purple-500/20 text-purple-200'
  if (type === 'MEDICATION') return 'bg-amber-500/20 text-amber-200'
  return 'bg-emerald-500/20 text-emerald-200'
}

function getAdviceTypeLabel(type: string) {
  const map: Record<string, string> = { RETEST: '复测', CONSULTATION: '就诊', MEDICATION: '药物', LIFESTYLE: '生活方式' }
  return map[type] || type
}

function getPriorityClass(priority: string) {
  if (priority === 'HIGH') return 'text-rose-300'
  if (priority === 'MEDIUM') return 'text-amber-300'
  return 'text-emerald-300'
}

function getPriorityLabel(priority: string) {
  const map: Record<string, string> = { HIGH: '高', MEDIUM: '中', LOW: '低' }
  return map[priority] || priority
}

function getAdviceStatusClass(status: string) {
  if (status === 'COMPLETED') return 'text-emerald-300'
  if (status === 'ACKNOWLEDGED') return 'text-cyan-300'
  if (status === 'EXPIRED') return 'text-rose-300'
  return 'text-amber-300'
}

function getAdviceStatusLabel(status: string) {
  const map: Record<string, string> = { PENDING: '待确认', ACKNOWLEDGED: '已确认', COMPLETED: '已完成', EXPIRED: '已过期' }
  return map[status] || status
}

function getFollowupTypeLabel(title: string) {
  if (!title) return '随访'
  return title.replace(/^\[AI\]\s*/, '')
}

function getFollowupStatusClass(status: string) {
  if (status === 'COMPLETED') return 'text-emerald-300'
  if (status === 'CANCELLED') return 'text-rose-300'
  return 'text-amber-300'
}

function getFollowupStatusLabel(status: string) {
  const map: Record<string, string> = { SCHEDULED: '待执行', COMPLETED: '已完成', CANCELLED: '已取消' }
  return map[status] || status
}

watch(selectedItem, (item) => {
  document.body.classList.toggle('overflow-hidden', !!item)
  itemAdvice.value = null
  itemFollowup.value = null
  if (!item?.requestId) return
  loadDetailSignal(item.requestId)
  loadExplain(item.requestId)
  loadAdviceAndFollowup(item.patientId, item.requestId)
})

watch(filteredTotalPages, (pages) => {
  if (currentPage.value > pages) currentPage.value = pages
})

watch(pageSize, () => {
  currentPage.value = 1
})

watch([filterPredictedClass, filterRiskLevel], () => {
  currentPage.value = 1
})

onMounted(loadHistory)

onUnmounted(() => {
  document.body.classList.remove('overflow-hidden')
})
</script>

<template>
  <main class="mx-auto w-full max-w-7xl px-4 py-8 sm:px-6 lg:px-8">
    <section class="glass-panel rise-in relative overflow-hidden p-6">
      <div class="pointer-events-none absolute -right-12 top-0 h-24 w-24 rounded-full bg-indigo-300/10 blur-2xl"></div>
      <div class="flex flex-wrap items-center justify-between gap-4">
        <div>
          <p class="text-xs uppercase tracking-[0.16em] text-indigo-100/80">诊断记录</p>
          <h2 class="mt-1 inline-flex items-center gap-2 text-2xl font-semibold text-white">
            <HistoryIcon class="h-6 w-6 text-indigo-200" />
            诊断记录
          </h2>
          <p class="mt-2 text-sm text-slate-300">查看历史诊断记录、波形片段和复核信息，支持多条件筛选。</p>
        </div>
      </div>
    </section>

    <section class="mt-4 glass-panel relative z-10 p-4">
      <div class="flex items-center gap-2 mb-3">
        <Filter class="h-4 w-4 text-cyan-300" />
        <span class="text-sm font-medium text-white">筛选条件</span>
      </div>
      <div class="grid gap-4 md:grid-cols-2 lg:grid-cols-4">
        <div>
          <label class="text-xs text-slate-300">患者编号</label>
          <div class="patient-select-wrapper relative">
            <div class="relative">
              <Search class="absolute left-3 top-1/2 -translate-y-1/2 h-4 w-4 text-slate-400 pointer-events-none z-10" />
              <input
                v-model="filterPatientId"
                type="text"
                class="glass-input has-icon text-sm pr-8"
                placeholder="搜索患者编号..."
                @keyup.enter="loadHistory"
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
                :class="{ 'bg-cyan-400/20 text-white': item === filterPatientId }"
                @click="selectPatient(item)">
                {{ item }}
              </div>
            </div>
          </div>
        </div>
        <div class="space-y-1">
          <label class="text-xs text-slate-300">疾病分类</label>
          <select v-model="filterPredictedClass" class="glass-input text-sm" @change="loadHistory">
            <option v-for="opt in predictedClassOptions" :key="opt.value" :value="opt.value">{{ opt.label }}</option>
          </select>
        </div>
        <div class="space-y-1">
          <label class="text-xs text-slate-300">风险等级</label>
          <select v-model="filterRiskLevel" class="glass-input text-sm" @change="loadHistory">
            <option v-for="opt in riskLevelOptions" :key="opt.value" :value="opt.value">{{ opt.label }}</option>
          </select>
        </div>
        <div class="space-y-1">
          <label class="text-xs text-slate-300">复核状态</label>
          <select v-model="filterReviewStatus" class="glass-input text-sm">
            <option v-for="opt in reviewStatusOptions" :key="opt.value" :value="opt.value">{{ opt.label }}</option>
          </select>
        </div>
      </div>
      <div class="mt-4 flex items-center justify-between gap-3">
        <div class="flex items-center gap-2">
          <button class="glass-btn-primary text-sm px-6" @click="loadHistory">
            <span class="inline-flex items-center gap-1.5">
              <Search class="h-4 w-4" />
              搜索
            </span>
          </button>
          <button class="glass-btn text-sm px-3" @click="resetFilters" title="重置筛选">
            <RotateCcw class="h-4 w-4" />
          </button>
        </div>
        <div class="flex items-center gap-4 text-xs text-slate-400">
          <span>共 {{ filteredHistoryList.length }} 条记录</span>
          <span v-if="filterReviewStatus !== 'ALL'">
            已复核: {{ Array.from(reviewedStatusMap.values()).filter(Boolean).length }} 条
          </span>
          </div>
        </div>
      </section>

    <div v-if="loading" class="mt-6 glass-panel flex items-center justify-center py-20">
      <div class="h-8 w-8 animate-spin rounded-full border-2 border-cyan-300 border-t-transparent"></div>
    </div>
    <div v-else-if="errorMsg" class="mt-6 rounded-xl border border-rose-400/30 bg-rose-500/10 px-4 py-3 text-sm text-rose-100">
      {{ errorMsg }}
    </div>
    <div v-else-if="filteredHistoryList.length === 0" class="mt-6 glass-panel p-10 text-center text-sm text-slate-300">
      暂无符合条件的诊断记录。
    </div>
    <div v-else class="mt-6 grid gap-4 md:grid-cols-2 xl:grid-cols-3">
      <article v-for="item in filteredPagedHistoryList" :key="item.id" class="glass-panel rise-in p-4">
        <div class="flex items-center justify-between">
          <div class="flex items-center gap-2">
            <span class="rounded-full border px-2 py-1 text-[11px]" :class="riskClass(item.finalRiskLevel || item.riskLevel)">{{ item.finalRiskLevel || item.riskLevel }}</span>
            <span v-if="reviewedStatusMap.get(item.requestId)" class="rounded-full border border-emerald-300/40 bg-emerald-500/20 px-2 py-1 text-[11px] text-emerald-100">已复核</span>
            <span v-else class="rounded-full border border-amber-300/40 bg-amber-500/20 px-2 py-1 text-[11px] text-amber-100">待复核</span>
          </div>
          <span class="inline-flex items-center gap-1 text-[11px] text-slate-300">
            <Clock class="h-3.5 w-3.5" />
            {{ formatDate(item.createdAt) }}
          </span>
        </div>
        <p class="mt-3 text-xs text-slate-300">患者：{{ item.patientName ? item.patientName + ' (' + item.patientId + ')' : item.patientId }}</p>
        <p class="mt-1 text-lg font-semibold text-white">{{ getDiagnosisLabel(item.finalLabel || item.predictedLabel, item.finalClass || item.predictedClass) }}</p>
        <p v-if="item.finalClass && item.finalClass !== item.predictedClass" class="mt-1 text-xs text-amber-300">
          已纠正 (原: {{ getDiagnosisLabel(item.predictedLabel, item.predictedClass) }})
        </p>
        <p class="mt-1 text-xs text-slate-300">置信度：{{ ((item.confidence || 0) * 100).toFixed(1) }}%</p>
        <div class="mt-4 flex gap-2">
          <button class="rounded-lg border border-cyan-300/40 px-3 py-1.5 text-xs text-cyan-100 hover:bg-cyan-400/15" @click="openDetail(item)">
            <span class="inline-flex items-center gap-1">
              <Eye class="h-3.5 w-3.5" />
              查看病例
            </span>
          </button>
        </div>
      </article>
    </div>

    <PaginationFooter
      :total-items="filteredHistoryList.length"
      :current-page="currentPage"
      :page-size="pageSize"
      @update:currentPage="currentPage = $event"
      @update:pageSize="pageSize = $event"
      :page-size-options="[6, 9, 12, 18]"
      item-label="条"
    />

    <div v-if="selectedItem" class="fixed inset-0 z-50 overflow-y-auto bg-slate-950/75 p-4 backdrop-blur-sm">
      <div class="mx-auto my-4 glass-panel w-full max-w-6xl max-h-[calc(100vh-2rem)] overflow-y-auto p-6">
        <div class="flex items-center justify-between">
          <h3 class="inline-flex items-center gap-2 text-lg font-semibold text-white">
            <FileText class="h-5 w-5 text-cyan-200" />
            病例详情
          </h3>
          <button class="text-xs text-slate-300 hover:text-white" @click="selectedItem = null">关闭</button>
        </div>

        <div class="mt-5 grid gap-5 lg:grid-cols-2">
          <div class="space-y-4">
            <div class="rounded-xl border border-slate-700/40 bg-slate-900/30 p-4 text-sm">
              <p class="text-slate-200">患者：<span class="text-white">{{ (selectedItem as any).patientName ? (selectedItem as any).patientName + ' (' + selectedItem.patientId + ')' : selectedItem.patientId }}</span></p>
              <p class="text-slate-200">预测：<span class="text-white">{{ getDiagnosisLabel(selectedItem.finalLabel || selectedItem.predictedLabel, selectedItem.finalClass || selectedItem.predictedClass) }} ({{ selectedItem.finalClass || selectedItem.predictedClass }})</span></p>
              <p v-if="selectedItem.finalClass && selectedItem.finalClass !== selectedItem.predictedClass" class="text-slate-200 text-xs mt-1">
                原始AI预测：<span class="text-amber-300">{{ getDiagnosisLabel(selectedItem.predictedLabel, selectedItem.predictedClass) }} ({{ selectedItem.predictedClass }})</span>
              </p>
              <p class="text-slate-200">置信度：<span class="text-cyan-100">{{ ((selectedItem.confidence || 0) * 100).toFixed(1) }}%</span></p>
              <p class="text-slate-200">
                风险：
                <span :class="(selectedItem.finalRiskLevel || selectedItem.riskLevel) === 'HIGH' ? 'text-rose-200' : (selectedItem.finalRiskLevel || selectedItem.riskLevel) === 'MEDIUM' ? 'text-amber-200' : 'text-emerald-200'">
                  {{ selectedItem.finalRiskLevel || selectedItem.riskLevel }}
                </span>
              </p>
              <p class="text-[11px] text-slate-300">病例编号：{{ selectedItem.requestId }}</p>
            </div>

            <!-- 诊断建议 -->
            <div class="rounded-xl border border-slate-700/40 bg-slate-900/30 p-4">
              <h4 class="text-sm font-semibold text-white flex items-center gap-2">
                <span class="inline-flex items-center justify-center w-6 h-6 rounded-full bg-emerald-500/20 text-emerald-100 text-xs">1</span>
                诊断建议
              </h4>
              <p class="mt-1 text-xs text-slate-400">经医生审核的临床建议。</p>
              <div v-if="itemAdvice" class="mt-4 space-y-3">
                <div class="rounded-lg border border-slate-700/30 bg-slate-800/30 p-3">
                  <div class="flex items-center justify-between mb-2">
                    <span class="text-xs text-slate-400">建议类型</span>
                    <span class="rounded-md px-2 py-0.5 text-[11px] font-medium" :class="getAdviceTypeClass(itemAdvice.type)">{{ getAdviceTypeLabel(itemAdvice.type) }}</span>
                  </div>
                  <p class="text-sm text-slate-200 whitespace-pre-wrap">{{ itemAdvice.content }}</p>
                </div>
                <div class="grid grid-cols-2 gap-3">
                  <div class="rounded-lg border border-slate-700/30 bg-slate-800/30 p-3">
                    <div class="text-xs text-slate-400">优先级</div>
                    <div class="mt-1 text-sm font-medium" :class="getPriorityClass(itemAdvice.priority)">{{ getPriorityLabel(itemAdvice.priority) }}</div>
                  </div>
                  <div class="rounded-lg border border-slate-700/30 bg-slate-800/30 p-3">
                    <div class="text-xs text-slate-400">状态</div>
                    <div class="mt-1 text-sm font-medium" :class="getAdviceStatusClass(itemAdvice.status)">{{ getAdviceStatusLabel(itemAdvice.status) }}</div>
                  </div>
                </div>
              </div>
              <div v-else class="mt-4 rounded-lg border border-dashed border-slate-600 p-6 text-center text-sm text-slate-400">
                暂无建议
              </div>
            </div>

            <!-- 随访计划 -->
            <div class="rounded-xl border border-slate-700/40 bg-slate-900/30 p-4">
              <h4 class="text-sm font-semibold text-white flex items-center gap-2">
                <span class="inline-flex items-center justify-center w-6 h-6 rounded-full bg-purple-500/20 text-purple-100 text-xs">2</span>
                随访计划
              </h4>
              <p class="mt-1 text-xs text-slate-400">经医生审核的随访安排。</p>
              <div v-if="itemFollowup" class="mt-4 space-y-3">
                <div class="rounded-lg border border-slate-700/30 bg-slate-800/30 p-3">
                  <div class="flex items-center justify-between mb-2">
                    <span class="text-xs text-slate-400">随访类型</span>
                    <span class="text-sm font-medium text-white">{{ getFollowupTypeLabel(itemFollowup.title) }}</span>
                  </div>
                  <p v-if="itemFollowup.description" class="text-sm text-slate-200 whitespace-pre-wrap">{{ itemFollowup.description }}</p>
                </div>
                <div class="grid grid-cols-2 gap-3">
                  <div class="rounded-lg border border-slate-700/30 bg-slate-800/30 p-3">
                    <div class="text-xs text-slate-400">计划时间</div>
                    <div class="mt-1 text-sm font-medium text-white">{{ formatDate(itemFollowup.scheduledAt) }}</div>
                  </div>
                  <div class="rounded-lg border border-slate-700/30 bg-slate-800/30 p-3">
                    <div class="text-xs text-slate-400">状态</div>
                    <div class="mt-1 text-sm font-medium" :class="getFollowupStatusClass(itemFollowup.status)">{{ getFollowupStatusLabel(itemFollowup.status) }}</div>
                  </div>
                </div>
              </div>
              <div v-else class="mt-4 rounded-lg border border-dashed border-slate-600 p-6 text-center text-sm text-slate-400">
                暂无随访计划
              </div>
            </div>
          </div>

          <div class="space-y-4">
            <div class="rounded-xl border border-slate-700/40 bg-[#091428] p-3">
              <!-- 信号统计信息 -->
              <div v-if="detailSignal.length > 0" class="mb-3 flex items-center justify-between text-xs text-slate-300">
                <span>信号总时长: {{ (waveformStats.totalSec || 0).toFixed(1) }}秒</span>
                <span>采样率: {{ waveformStats.fs }}Hz</span>
                <span>当前视图: {{ waveformStartSec.toFixed(1) }}s - {{ waveformEndSec.toFixed(1) }}s</span>
              </div>
              
              <div v-if="detailSignal.length > 0" class="mb-3 flex flex-wrap items-end gap-3">
                <label class="text-xs text-slate-300 w-24">
                  起点(秒)
                  <input v-model.number="inputStartSec" type="number" min="0" step="0.5" class="glass-input mt-1 text-sm w-full" />
                </label>
                <label class="text-xs text-slate-300 w-24">
                  终点(秒)
                  <input v-model.number="inputEndSec" type="number" min="1" step="0.5" class="glass-input mt-1 text-sm w-full" />
                </label>
                <label class="text-xs text-slate-300 w-24">
                  缩放(%)
                  <input v-model.number="inputZoomPercent" type="number" min="20" max="500" step="10" class="glass-input mt-1 text-sm w-full" />
                </label>
                <div class="flex items-center gap-2 h-[38px] mb-0.5">
                  <button
                    class="glass-btn text-xs px-4 h-full"
                    @click="loadWaveform"
                  >
                    加载波形
                  </button>
                  <button
                    class="glass-btn text-xs px-4 h-full"
                    @click="inputStartSec = 0; inputEndSec = waveformStats.totalSec; inputZoomPercent = 100; loadWaveform()"
                  >
                    全览
                  </button>
                  <button
                    class="glass-btn text-xs px-4 h-full"
                    @click="inputStartSec = 0; inputEndSec = 5; inputZoomPercent = 100; loadWaveform()"
                  >
                    前5秒
                  </button>
                </div>
                <div class="ml-auto rounded-lg border border-slate-700/40 bg-slate-900/40 px-3 py-2.5 text-xs text-slate-300 flex items-center h-[38px] mb-0.5">
                  <div class="text-cyan-100">{{ detailSignal.length }} 点 @ {{ waveformStats.fs }}Hz</div>
                </div>
              </div>

              <div v-if="detailLoading" class="flex h-56 items-center justify-center text-sm text-slate-300">
                正在加载波形...
              </div>
              <v-chart v-else-if="detailSignal.length > 0" class="h-56 w-full" :option="chartOption" autoresize />
              <div v-else class="flex h-56 items-center justify-center text-sm text-slate-300">
                暂无波形数据。
              </div>
            </div>

            <div class="rounded-xl border border-slate-700/40 bg-slate-900/30 p-4">
              <div class="flex items-center justify-between cursor-pointer" @click="showExplainWindows = !showExplainWindows">
                <h4 class="text-sm font-semibold text-white">可解释窗口</h4>
                <div class="flex items-center gap-2 text-xs text-slate-400">
                  <span v-if="explainWindows.length > 0">{{ explainWindows.length }} 个窗口</span>
                  <span class="text-lg">{{ showExplainWindows ? '−' : '+' }}</span>
                </div>
              </div>
              <div v-if="!showExplainWindows && explainWindows.length === 0" class="mt-2 text-xs text-slate-300">暂无可解释窗口。</div>
              <div v-show="showExplainWindows && explainWindows.length > 0" class="mt-2 max-h-40 overflow-y-auto space-y-1 text-xs text-slate-200">
                <p v-for="(item, idx) in explainWindows" :key="idx">
                  窗口 {{ item.start }} - {{ item.end }} 点 ({{ (item.start / waveformStats.fs).toFixed(2) }}s - {{ (item.end / waveformStats.fs).toFixed(2) }}s)，得分 {{ item.score.toFixed(4) }}
                </p>
              </div>
              <p v-if="detailError" class="mt-2 text-xs text-rose-100">{{ detailError }}</p>
            </div>
          </div>
        </div>
      </div>
    </div>
  </main>
</template>