<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref } from 'vue'
import { BarChart3, Layers, RefreshCw, TrendingUp } from 'lucide-vue-next'
import { getCaseTrends, getClusterStats, getEcgHistory } from '../../api/ecg'
import * as echarts from 'echarts/core'
import { BarChart, LineChart } from 'echarts/charts'
import { GridComponent, TooltipComponent } from 'echarts/components'
import { CanvasRenderer } from 'echarts/renderers'
import VChart from 'vue-echarts'

echarts.use([GridComponent, TooltipComponent, LineChart, BarChart, CanvasRenderer])

type TabKey = 'patient' | 'cluster' | 'risk'

const activeTab = ref<TabKey>('patient')
const loading = ref(true)
const errorMsg = ref('')
const historyList = ref<any[]>([])
const trendPoints = ref<any[]>([])
const clusterStats = ref<any[]>([])
const selectedPatient = ref('')
const patientQuery = ref('')
const patientDropdownOpen = ref(false)

// 永远显示所有患者列表，不管当前选中的是什么
const patientOptions = computed(() => {
  const values = new Set<string>()
  for (const item of historyList.value) {
    if (item?.patientId) values.add(item.patientId)
  }
  return Array.from(values)
})

// 点击外部关闭下拉框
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
  patientQuery.value = patientId
  patientDropdownOpen.value = false
}

const riskSummary = computed(() => {
  const total = historyList.value.length
  const high = historyList.value.filter((item) => (item.finalRiskLevel || item.riskLevel) === 'HIGH').length
  const medium = historyList.value.filter((item) => (item.finalRiskLevel || item.riskLevel) === 'MEDIUM').length
  const low = historyList.value.filter((item) => (item.finalRiskLevel || item.riskLevel) === 'LOW').length
  return { total, high, medium, low }
})

const trendOption = computed(() => {
  const labels = trendPoints.value.map((item: any) => formatDate(item.createdAt))
  const colorMap: any = { HIGH: '#f87171', MEDIUM: '#fbbf24', LOW: '#4ade80' }
  const riskLevelMap: any = { HIGH: '高风险', MEDIUM: '中风险', LOW: '低风险' }
  
  // 为每个数据点创建对象，包含值、风险等级和颜色
  const seriesData = trendPoints.value.map((item: any) => {
    const effectiveRisk = item.finalRiskLevel || item.riskLevel
    const value = effectiveRisk === 'HIGH' ? 3 : effectiveRisk === 'MEDIUM' ? 2 : 1
    const color = colorMap[effectiveRisk]
    return {
      value,
      itemStyle: { color },
      riskLevel: effectiveRisk,
      displayName: riskLevelMap[effectiveRisk]
    }
  })
  
  return {
    tooltip: { 
      trigger: 'axis', 
      backgroundColor: 'rgba(15,23,42,0.95)', 
      borderColor: '#334155', 
      textStyle: { color: '#f8fafc' },
      formatter: (params: any) => {
        if (!params || params.length === 0) return ''
        const item = params[0]
        const dataIndex = item.dataIndex
        const dataInfo = seriesData[dataIndex]
        if (dataInfo) {
          return `${item.axisValue}<br/>${dataInfo.displayName} (${dataInfo.value}级)`
        }
        return item.value
      }
    },
    grid: { top: 8, bottom: 30, left: 34, right: 10 },
    xAxis: { type: 'category', data: labels, axisLabel: { color: '#64748b' } },
    yAxis: { 
      type: 'value', 
      min: 0.5, 
      max: 3.5,
      splitLine: { lineStyle: { color: 'rgba(51,65,85,0.5)' } }, 
      axisLabel: { 
        color: '#64748b',
        formatter: (value: number) => {
          const mapping: any = { 1: '低风险', 2: '中风险', 3: '高风险' }
          return mapping[value] || ''
        }
      }
    },
    series: [{ 
      type: 'line', 
      data: seriesData,
      smooth: 0.35, 
      showSymbol: true,
      symbolSize: 10,
      lineStyle: { width: 3 }
    }]
  }
})

const riskOption = computed(() => {
  return {
    tooltip: { trigger: 'axis', backgroundColor: 'rgba(15,23,42,0.95)', borderColor: '#334155', textStyle: { color: '#f8fafc' } },
    grid: { top: 16, bottom: 30, left: 34, right: 10 },
    xAxis: { type: 'category', data: ['高风险', '中风险', '低风险'], axisLabel: { color: '#64748b' } },
    yAxis: { type: 'value', splitLine: { lineStyle: { color: 'rgba(51,65,85,0.5)' } }, axisLabel: { color: '#64748b' } },
    series: [
      {
        type: 'bar',
        data: [riskSummary.value.high, riskSummary.value.medium, riskSummary.value.low],
        itemStyle: {
          color: (params: any) => {
            if (params.dataIndex === 0) return '#f87171'  // 更鲜艳的红色
            if (params.dataIndex === 1) return '#fbbf24'  // 更鲜艳的黄色
            return '#4ade80'  // 更鲜艳的绿色
          }
        }
      }
    ]
  }
})

const hourlyOption = computed(() => {
  const buckets = new Array(24).fill(0)
  historyList.value.forEach((item) => {
    const hour = getLocalHour(item.createdAt)
    if (hour >= 0 && hour <= 23) buckets[hour] += 1
  })

  return {
    tooltip: { trigger: 'axis', backgroundColor: 'rgba(15,23,42,0.95)', borderColor: '#334155', textStyle: { color: '#f8fafc' } },
    grid: { top: 16, bottom: 30, left: 34, right: 10 },
    xAxis: { type: 'category', data: Array.from({ length: 24 }, (_, i) => `${String(i).padStart(2, '0')}:00`), axisLabel: { color: '#64748b' } },
    yAxis: { type: 'value', splitLine: { lineStyle: { color: 'rgba(51,65,85,0.5)' } }, axisLabel: { color: '#64748b' } },
    series: [{ 
      type: 'line', 
      data: buckets, 
      smooth: 0.3, 
      showSymbol: false, 
      lineStyle: { color: '#a78bfa', width: 2 },
      areaStyle: { color: 'rgba(167, 139, 250, 0.2)' }
    }]
  }
})

async function loadAll() {
  loading.value = true
  errorMsg.value = ''
  try {
    const [historyRes, clusterRes] = (await Promise.all([getEcgHistory(), getClusterStats(300)])) as any
  historyList.value = historyRes
  clusterStats.value = clusterRes
  // 进入页面自动加载最新患者
  if (!selectedPatient.value && patientOptions.value.length > 0) {
    selectedPatient.value = patientOptions.value[0]
    patientQuery.value = patientOptions.value[0]
    await loadPatientTrends(patientOptions.value[0])
  }
  } catch (err: any) {
    errorMsg.value = err.message || '趋势数据加载失败'
  } finally {
    loading.value = false
  }
}

async function loadPatientTrends(patientId: string) {
  if (!patientId) return
  try {
    const res: any = await getCaseTrends(patientId, 60)
    trendPoints.value = res
  } catch (err: any) {
    errorMsg.value = err.message || '患者趋势加载失败'
  }
}

async function searchPatientTrends() {
  const id = (patientQuery.value || '').trim()
  if (!id) {
    errorMsg.value = '请输入患者编号后再查询'
    trendPoints.value = []
    return
  }
  selectedPatient.value = id
  await loadPatientTrends(id)
}

function formatDate(value: string) {
  if (!value) return ''
  return new Date(value).toLocaleString('zh-CN', {
    month: '2-digit',
    day: '2-digit',
    hour: '2-digit',
    minute: '2-digit'
  })
}

function getRiskColor(riskLevel: string) {
  const colorMap: any = {
    HIGH: '#f87171',
    MEDIUM: '#fbbf24',
    LOW: '#4ade80'
  }
  return colorMap[riskLevel] || '#64748b'
}

function getLocalHour(value: string) {
  if (!value) return -1
  const date = new Date(value)
  if (Number.isNaN(date.getTime())) return -1
  const hourText = new Intl.DateTimeFormat('en-GB', { hour: '2-digit', hour12: false }).format(date)
  return Number(hourText)
}

onMounted(async () => {
  await loadAll()
  if (selectedPatient.value) {
    await loadPatientTrends(selectedPatient.value)
  }
})
</script>

<template>
  <main class="w-full mx-auto max-w-7xl px-2 py-4 sm:px-6 lg:px-8 sm:py-8">
    <section class="glass-panel rise-in p-4 sm:p-6">
      <div class="flex flex-wrap items-center justify-between gap-4">
        <div>
          <p class="text-xs uppercase tracking-[0.16em] text-cyan-100/80">分析中心</p>
          <h2 class="mt-1 text-2xl font-semibold text-white">趋势智能分析</h2>
          <p class="mt-2 text-sm text-slate-300">用于查看个体趋势、群体分布和风险结构，辅助临床决策。</p>
        </div>
        <button class="glass-btn text-sm" @click="loadAll"><span class="inline-flex items-center gap-2"><RefreshCw class="h-4 w-4" /> 刷新</span></button>
      </div>
    </section>

    <div class="mt-6 grid gap-6 lg:grid-cols-[260px_1fr]">
      <aside class="glass-panel rise-in p-3">
        <button class="mb-2 w-full rounded-xl px-4 py-3 text-left text-sm" :class="activeTab === 'patient' ? 'bg-cyan-400/20 border border-cyan-300/40 text-white' : 'bg-slate-900/30 border border-slate-700/40 text-slate-300'" @click="activeTab = 'patient'">
          <span class="inline-flex items-center gap-2"><TrendingUp class="h-4 w-4" /> 患者趋势</span>
        </button>
        <button class="mb-2 w-full rounded-xl px-4 py-3 text-left text-sm" :class="activeTab === 'cluster' ? 'bg-cyan-400/20 border border-cyan-300/40 text-white' : 'bg-slate-900/30 border border-slate-700/40 text-slate-300'" @click="activeTab = 'cluster'">
          <span class="inline-flex items-center gap-2"><Layers class="h-4 w-4" /> 分群分布</span>
        </button>
        <button class="w-full rounded-xl px-4 py-3 text-left text-sm" :class="activeTab === 'risk' ? 'bg-cyan-400/20 border border-cyan-300/40 text-white' : 'bg-slate-900/30 border border-slate-700/40 text-slate-300'" @click="activeTab = 'risk'">
          <span class="inline-flex items-center gap-2"><BarChart3 class="h-4 w-4" /> 风险结构</span>
        </button>
      </aside>

      <section class="glass-panel rise-in p-6">
        <div v-if="loading" class="flex items-center justify-center py-20">
          <div class="h-8 w-8 animate-spin rounded-full border-2 border-cyan-300 border-t-transparent"></div>
        </div>
        <div v-else-if="errorMsg" class="rounded-xl border border-rose-400/30 bg-rose-500/10 px-4 py-3 text-sm text-rose-100">{{ errorMsg }}</div>

        <div v-else-if="activeTab === 'patient'" class="space-y-4">
          <div class="flex flex-wrap items-center gap-3">
            <label class="text-sm text-slate-200">患者</label>
            <div class="patient-select-wrapper relative">
              <div class="relative">
                <input
                  v-model="patientQuery"
                  class="glass-input max-w-[300px] text-sm pr-8"
                  placeholder="输入患者编号后查询"
                  @keyup.enter="searchPatientTrends"
                  @focus="patientDropdownOpen = true"
                  @click.stop="patientDropdownOpen = !patientDropdownOpen"
                />
                <div class="absolute right-3 top-1/2 -translate-y-1/2 pointer-events-none">
                  <svg class="w-4 h-4 text-slate-400" :class="{ 'rotate-180': patientDropdownOpen }" fill="none" stroke="currentColor" viewBox="0 0 24 24">
                    <path stroke-linecap="round" stroke-linejoin="round" stroke-width="2" d="M19 9l-7 7-7-7"></path>
                  </svg>
                </div>
              </div>
              <div v-if="patientDropdownOpen" class="absolute z-50 mt-1 w-full max-h-60 overflow-y-auto rounded-lg border border-slate-700/40 bg-slate-900/95 backdrop-blur-sm shadow-xl">
                <div v-for="item in patientOptions" :key="item" 
                  class="px-3 py-2 text-sm text-slate-300 hover:bg-cyan-400/15 hover:text-white cursor-pointer transition-colors"
                  :class="{ 'bg-cyan-400/20 text-white': item === patientQuery }"
                  @click="selectPatient(item)">
                  {{ item }}
                </div>
              </div>
            </div>
            <button class="glass-btn text-sm" @click="searchPatientTrends">查询</button>
          </div>

          <!-- 风险等级图例 -->
          <div class="flex flex-wrap items-center gap-4 rounded-lg border border-slate-700/40 bg-slate-900/20 p-3 text-xs text-slate-300">
            <span class="font-semibold text-slate-200">风险等级说明：</span>
            <div class="flex items-center gap-2">
              <div class="h-3 w-3 rounded-full" style="background-color: #4ade80;"></div>
              <span>1级 = 低风险 (LOW)</span>
            </div>
            <div class="flex items-center gap-2">
              <div class="h-3 w-3 rounded-full" style="background-color: #fbbf24;"></div>
              <span>2级 = 中风险 (MEDIUM)</span>
            </div>
            <div class="flex items-center gap-2">
              <div class="h-3 w-3 rounded-full" style="background-color: #f87171;"></div>
              <span>3级 = 高风险 (HIGH)</span>
            </div>
          </div>

          <div v-if="trendPoints.length > 0" class="h-72 rounded-xl border border-slate-700/40 bg-slate-900/30 p-2">
            <v-chart 
              class="h-full w-full" 
              :option="trendOption" 
              autoresize 
            />
          </div>
          <div v-else class="rounded-xl border border-dashed border-slate-600 p-8 text-center text-sm text-slate-300">
            该患者暂无趋势数据。
          </div>
        </div>

        <div v-else-if="activeTab === 'cluster'" class="space-y-3">
          <div class="grid gap-3 sm:grid-cols-2">
            <article v-for="item in clusterStats" :key="item.label" class="rounded-xl border border-slate-700/40 bg-slate-900/30 p-4">
              <h4 class="text-sm font-semibold text-white mb-3">{{ item.label }}</h4>
              <div class="grid grid-cols-3 gap-2">
                <div class="text-center">
                  <div class="text-xs text-rose-300 mb-1">高风险</div>
                  <div class="text-xl font-bold text-rose-400">{{ item.highCount || 0 }}</div>
                </div>
                <div class="text-center">
                  <div class="text-xs text-amber-300 mb-1">中风险</div>
                  <div class="text-xl font-bold text-amber-400">{{ item.mediumCount || 0 }}</div>
                </div>
                <div class="text-center">
                  <div class="text-xs text-emerald-300 mb-1">低风险</div>
                  <div class="text-xl font-bold text-emerald-400">{{ item.lowCount || 0 }}</div>
                </div>
              </div>
              <div class="mt-3 pt-2 border-t border-slate-700/40 text-center">
                <span class="text-xs text-slate-400">总计 </span>
                <span class="text-sm font-semibold text-white">{{ item.count }}</span>
                <span class="text-xs text-slate-400"> 条</span>
              </div>
            </article>
          </div>
          <div v-if="clusterStats.length === 0" class="rounded-xl border border-dashed border-slate-600 p-8 text-center text-sm text-slate-300">暂无分群数据。</div>
        </div>

        <div v-else class="space-y-4">
          <div class="grid gap-3 sm:grid-cols-4">
            <div class="rounded-xl border border-slate-700/40 bg-slate-900/30 p-3">
              <div class="text-xs text-slate-300">样本总数</div>
              <div class="mt-1 text-lg font-semibold text-white">{{ riskSummary.total }}</div>
            </div>
            <div class="rounded-xl border border-rose-400/30 bg-rose-500/10 p-3">
              <div class="text-xs text-rose-200">高风险</div>
              <div class="mt-1 text-lg font-semibold text-rose-100">{{ riskSummary.high }}</div>
            </div>
            <div class="rounded-xl border border-amber-400/30 bg-amber-500/10 p-3">
              <div class="text-xs text-amber-200">中风险</div>
              <div class="mt-1 text-lg font-semibold text-amber-100">{{ riskSummary.medium }}</div>
            </div>
            <div class="rounded-xl border border-emerald-400/30 bg-emerald-500/10 p-3">
              <div class="text-xs text-emerald-200">低风险</div>
              <div class="mt-1 text-lg font-semibold text-emerald-100">{{ riskSummary.low }}</div>
            </div>
          </div>

          <div class="grid gap-4 xl:grid-cols-2">
            <div class="h-72 rounded-xl border border-slate-700/40 bg-slate-900/30 p-2">
              <v-chart class="h-full w-full" :option="riskOption" autoresize />
            </div>
            <div class="h-72 rounded-xl border border-slate-700/40 bg-slate-900/30 p-2">
              <v-chart class="h-full w-full" :option="hourlyOption" autoresize />
            </div>
          </div>
        </div>
      </section>
    </div>
  </main>
</template>
