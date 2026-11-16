<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref, shallowRef, unref, watch, nextTick } from 'vue'
import { storeToRefs } from 'pinia'
import { useEcgStore } from '../../stores/ecgStore'
import { usePatientStore } from '../../stores/patientStore'
import { useAuthStore } from '../../stores/authStore'
import { useAgentStore } from '../../stores/agentStore'
import PatientCard from '../../components/PatientCard/index.vue'
import DiagnosisHistory from '../../components/DiagnosisHistory/index.vue'
import PatientRecordModal from '../../components/PatientRecordModal/index.vue'
import DiagnosisComparison from '../../components/DiagnosisComparison/index.vue'

import ConfidenceExplain from '../../components/ConfidenceExplain/index.vue'
import { ChevronDown, ChevronUp, Cpu, FileText, Sparkles, Upload, User, RefreshCw, BarChart3, Brain, Scale, Stethoscope, Search, Shield, CalendarCheck2, Loader2, CheckCircle, XCircle, AlertTriangle, X } from 'lucide-vue-next'
import { getCaseExplain, getCaseReview, getEcgHistory, updateFinalDiagnosis } from '../../api/ecg'
import { resolvePatientByName } from '../../api/auth'
import { createAdvice, createFollowup } from '../../api/advice'
import { message } from '../../utils/message'
import { getDiagnosisLabel, getDiagnosisLabelByClass, getFollowupLabel, DIAGNOSIS_CLASS_OPTIONS } from '../../utils/diagnosis'
import * as echarts from 'echarts/core'
import { LineChart } from 'echarts/charts'
import { GridComponent, TooltipComponent, DataZoomComponent } from 'echarts/components'
import { CanvasRenderer } from 'echarts/renderers'
import VChart from 'vue-echarts'
import {
  attachBeatLabelsToRPeaks,
  calculateRRStats,
  buildPatchWindows,
  detectRPeaksPanTompkins,
  extractPatch,
  mapBeatColor,
  optimizePatchLength,
  preprocessSignal
} from '../../utils/ecgVisualizer'
import type { ParseWindowOptions } from '../../utils/mitbihRecordParser'

echarts.use([GridComponent, TooltipComponent, DataZoomComponent, LineChart, CanvasRenderer])

type SectionKey = 'realtime' | 'comparison' | 'confidence' | 'agent'

const agentStore = useAgentStore()

const sectionMeta: Record<SectionKey, { title: string; desc: string }> = {
  realtime: {
    title: '心电分析',
    desc: '基于记录组上传、波形可视化与 AI 推理的标准化诊断流程。'
  },
  comparison: {
    title: '历史诊断',
    desc: '与历史诊断记录对比，呈现患者状态变化趋势。'
  },
  confidence: {
    title: '置信度分析',
    desc: '展示 AI 诊断置信度及异常特征分布。'
  },
  agent: {
    title: 'Agent 智能诊断',
    desc: '多Agent协作 · ReAct推理 · RAG增强 · Human-in-the-Loop'
  }
}

const activeSection = ref<SectionKey>('realtime')
const ecgStore = useEcgStore()
const patientStore = usePatientStore()
const authStore = useAuthStore()

// Agent 诊断自动触发
const agentAutoRun = ref(false)
const agentRunning = ref(false)

const {
  signalData,
  samplingRate,
  analysisSignal,
  recordName,
  annotationBeats,
  signalSource,
  loadingData,
  patientId,
  analyzeLoading,
  errorMessage,
  analyzeResult
} = storeToRefs(ecgStore)

// 使用 store 中的采样率
const fs = computed(() => samplingRate.value || 250)

// MORTIS-main 风格的显示控制计算属性
const displayViewDuration = computed(() => {
  const zoom = Number.isFinite(displayZoomLevel.value) ? displayZoomLevel.value : 1
  const windowSize = Number.isFinite(displayWindowSize.value) ? displayWindowSize.value : 5
  return Math.max(windowSize, 1) / Math.max(zoom, 0.1)
})
const displayViewSamples = computed(() => Math.floor(displayViewDuration.value * fs.value))



const { currentPatient, diagnosisHistory, loading: patientLoading } = storeToRefs(patientStore)

const zoomPercent = ref(100)
const showOriginal = ref(true)
const showProcessed = ref(true)
const showRPeaks = ref(true)
const showPatchWindows = ref(true)
const useNotch = ref(true)
const useHighpass = ref(true)
const useDenoise = ref(true)
const normalization = ref<'none' | 'minmax' | 'zscore' | 'robust'>('minmax')
const uploadStartSec = ref(null)      // 默认起始时间：空（表示完整数据）
const uploadDurationSec = ref(null)    // 默认持续时间：空（表示完整数据）

// MORTIS-main 风格的显示控制
const displayWindowSize = ref(5) // 默认显示窗口大小（秒）
const displayZoomLevel = ref(1) // 默认缩放级别
const displayStartTime = ref(0) // 当前显示窗口的起始时间
const parsedStartSec = ref(0)
const pendingRecordFiles = ref<File[]>([])
const selectedPatchIndex = ref(0)
const showRecordModal = ref(false)
const showAdvancedViz = ref(false)
const showPatchDetail = ref(false)
const showPatientExtras = ref(false)

// 新增：历史诊断功能
const previousDiagnosis = ref<any>(null)
const loadingComparison = ref(false)

// 状态控制
const showPatientSection = ref(true)
const showWaveformSection = ref(true)
const showAnalyzeSection = ref(true)

// 患者下拉选择
const patientDropdownOpen = ref(false)
const allPatientList = ref<any[]>([])

const patientOptions = computed(() => {
  const values = new Set<string>()
  for (const item of allPatientList.value) {
    if (item?.patientId) values.add(item.patientId)
  }
  return Array.from(values)
})

function handlePatientDropdownClickOutside(event: MouseEvent) {
  const target = event.target as HTMLElement
  if (!target.closest('.patient-select-wrapper')) {
    patientDropdownOpen.value = false
  }
}

function selectPatientFromDropdown(pid: string) {
  patientId.value = pid
  patientDropdownOpen.value = false
}

// 新增：置信度可视化功能
const explainData = ref<any>(null)
const loadingExplain = ref(false)

const activeTitle = computed(() => sectionMeta[activeSection.value].title)
const activeDesc = computed(() => sectionMeta[activeSection.value].desc)

let isUpdating = false
function safeUpdateAll() {
  if (isUpdating) return
  isUpdating = true
  try {
    safeUpdateSignalProcessing()
    safeUpdateChartOption()
  } catch (e) {
    console.error('safeUpdateAll error:', e)
  } finally {
    isUpdating = false
  }
}

watch(signalData, safeUpdateAll)
watch([useNotch, useHighpass, useDenoise, normalization, selectedPatchIndex], safeUpdateAll)

onMounted(async () => {
  document.addEventListener('click', handlePatientDropdownClickOutside)
  try {
    const history: any = await getEcgHistory()
    allPatientList.value = Array.isArray(history) ? history : []
  } catch (e) {
    console.error('Failed to load patient list:', e)
  }
})

// 重名患者选择弹窗
const showPatientConflictDialog = ref(false)
const patientCandidates = ref<Array<{ patientId: string; realName: string; tenantId: string }>>([])
const patientSearchName = ref('')

function selectCandidate(candidate: { patientId: string; realName: string }) {
  showPatientConflictDialog.value = false
  patientId.value = candidate.patientId
  handleLoadPatient()
}

/**
 * 判断输入是否为患者编号而非姓名。
 * 编号形态：字母开头 + 连字符分段（PHOSP-1 / PGLOB-123 / P-1 / PT-DEMO-001），中文姓名不会命中。
 * 原先用固定前缀黑名单（PHOSP-/PGLOB-/P-），演示编号 PT-DEMO-001 会被误判成姓名并解析到其他患者。
 */
function isPatientId(input: string): boolean {
  return /^[A-Za-z][A-Za-z0-9]*-[A-Za-z0-9]+(?:-[A-Za-z0-9]+)*$/.test(input.trim())
}

onUnmounted(() => {
  document.removeEventListener('click', handlePatientDropdownClickOutside)
})

const handleLoadPatient = async () => {
  if (!patientId.value.trim()) {
    patientStore.error = '请输入患者编号或姓名'
    return
  }

  const input = patientId.value.trim()

  // 如果是姓名（非编号格式），先调用 resolvePatient
  if (!isPatientId(input)) {
    try {
      patientSearchName.value = input
      const result = await resolvePatientByName(input)
      if (result && result.conflict && result.candidates) {
        // 重名：弹窗选择
        patientCandidates.value = result.candidates
        showPatientConflictDialog.value = true
        return
      }
      if (result && result.patientId) {
        // 唯一匹配，用解析出的 patientId
        patientId.value = result.patientId
        // 如果是新创建的，提示初始密码
        if (result.isNew) {
          message.success(`已创建患者「${result.realName}」\n登录账号：${result.username}\n初始密码：${result.initialPassword || '123456'}`, 0)
        }
      }
    } catch (err: any) {
      console.warn('Resolve patient failed, using raw input:', err)
    }
  }

  const result = await patientStore.loadPatient(patientId.value)
  if (result) {
    setTimeout(() => {
      const element = document.querySelector('[data-patient-card]')
      if (element) element.scrollIntoView({ behavior: 'smooth', block: 'start' })
    }, 200)
  }

  // ── 串联：切换患者时清除旧分析结果，防止串数据 ──
  analyzeResult.value = null
  originalAnalysisRequestId.value = ''
  agentAutoRun.value = false
  agentStore.resetState()
}

function handleRecordGroupUpload(event: Event) {
  const input = event.target as HTMLInputElement
  if (input.files && input.files.length > 0) {
    pendingRecordFiles.value = Array.from(input.files)
  }
}

async function parseSelectedRecordGroup() {
  if (pendingRecordFiles.value.length === 0) return
  
  const options: ParseWindowOptions = {}
  
  // 如果用户输入了起点，使用用户输入的值；如果为空，上传完整数据
  if (uploadStartSec.value !== null && uploadStartSec.value !== undefined) {
    options.startSec = Math.max(0, Number(uploadStartSec.value))
  }
  
  // 如果用户输入了时长，使用用户输入的值；如果为空，上传完整数据
  if (uploadDurationSec.value !== null && uploadDurationSec.value !== undefined) {
    options.durationSec = Math.max(1, Number(uploadDurationSec.value))
  }
  
  // 如果用户没有输入任何值（都为 null），上传完整数据
  // 如果用户输入了值，按照输入的值进行截断
  await ecgStore.uploadRecordGroup(pendingRecordFiles.value, options)
  parsedStartSec.value = options.startSec || 0
  selectedPatchIndex.value = 0
  
  // 上传数据后更新波形显示
  safeUpdateSignalProcessing()
  safeUpdateChartOption()
}

function resolvePatchSymbol(centerSample: number, patchIdx: number, labels: string[], annotations: Array<{ sample: number; symbol: string }>): string {
  if (labels[patchIdx] && labels[patchIdx] !== '?') {
    return labels[patchIdx]
  }
  let best = '?'
  let bestDist = Number.POSITIVE_INFINITY
  for (const ann of annotations) {
    const d = Math.abs(ann.sample - centerSample)
    if (d < bestDist) {
      best = ann.symbol
      bestDist = d
    }
  }
  return best
}

const processedSignal = shallowRef<number[]>([])
const rPeaks = shallowRef<number[]>([])
const rPeakLabels = shallowRef<string[]>([])
const rrStats = shallowRef<{ meanRR: number; stdRR: number }>({ meanRR: 800, stdRR: 100 })
const patchLen = shallowRef<number>(128)
const patchWindows = shallowRef<Array<{ start: number; end: number }>>([])
const patchDisplayWindows = shallowRef<Array<{ start: number; end: number }>>([])
const patchSummaries = shallowRef<Array<{ start: number; end: number; idx: number; center: number; symbol: string; color: string }>>([])
const selectedPatch = shallowRef<{ start: number; end: number; idx: number; center: number; symbol: string; color: string } | null>(null)
const patchDetailOption = shallowRef<any>(null)

function safeUpdateSignalProcessing() {
  try {
    const currentSignal = unref(signalData)
    console.log('safeUpdateSignalProcessing - signalData length:', currentSignal.length)
    const currentNotch = unref(useNotch)
    const currentHighpass = unref(useHighpass)
    const currentDenoise = unref(useDenoise)
    const currentNorm = unref(normalization)
    const currentBeats = unref(annotationBeats)
    const currentPatchIdx = unref(selectedPatchIndex)
    const currentFs = unref(fs)
    
    const processed = preprocessSignal(currentSignal, currentFs, {
      useNotch: currentNotch,
      useHighpass: currentHighpass,
      useDenoise: currentDenoise,
      normalization: currentNorm
    })
    processedSignal.value = processed
    console.log('processed length:', processed.length)
    
    const peaks = detectRPeaksPanTompkins(processed, currentFs)
    rPeaks.value = peaks
    console.log('peaks count:', peaks.length)
    
    const labels = attachBeatLabelsToRPeaks(peaks, currentBeats, currentFs)
    rPeakLabels.value = labels
    
    const stats = calculateRRStats(peaks, currentFs)
    rrStats.value = stats
    
    const len = optimizePatchLength(stats.meanRR, currentFs, 32, 256, true)
    patchLen.value = len
    
    const windows = processed.length === 0 ? [] : buildPatchWindows(peaks, len, processed.length)
    patchWindows.value = windows
    
    const maxShow = 140
    const displayWindows = windows.length <= maxShow ? windows : windows.filter((_, idx) => idx % Math.ceil(windows.length / maxShow) === 0)
    patchDisplayWindows.value = displayWindows
    
    const summaries = windows.map((w, idx) => {
      const center = Math.floor((w.start + w.end) / 2)
      const symbol = resolvePatchSymbol(center, idx, labels, currentBeats)
      return {
        ...w,
        idx,
        center,
        symbol,
        color: mapBeatColor(symbol)
      }
    })
    patchSummaries.value = summaries
    
    const idx = Math.max(0, Math.min(currentPatchIdx, summaries.length - 1))
    selectedPatch.value = summaries.length > 0 ? summaries[idx] : null
    
    const patch = selectedPatch.value
    if (!patch) {
      patchDetailOption.value = {
        title: { text: 'Patch Detail', left: 'center', textStyle: { color: '#cbd5e1', fontSize: 12 } },
        xAxis: { type: 'value', show: false },
        yAxis: { type: 'value', show: false },
        series: []
      }
    } else {
      const segment = extractPatch(processed, patch.start, patch.end)
      const before = Math.max(1, peaks[patch.idx] - patch.start)
      const points = segment.map((v, i) => [(i - before) / currentFs, v])
      patchDetailOption.value = {
        tooltip: { trigger: 'axis' },
        grid: { left: 36, right: 16, top: 24, bottom: 32 },
        xAxis: {
          type: 'value',
          axisLabel: { color: '#94a3b8', formatter: (v: number) => `${v.toFixed(2)}s` },
          splitLine: { lineStyle: { color: 'rgba(71,85,105,0.35)' } }
        },
        yAxis: {
          type: 'value',
          axisLabel: { color: '#94a3b8' },
          splitLine: { lineStyle: { color: 'rgba(71,85,105,0.35)' } }
        },
        series: [
          {
            type: 'line',
            data: points,
            showSymbol: false,
            lineStyle: { width: 1.3, color: patch.color },
            markLine: {
              symbol: 'none',
              label: { show: false },
              lineStyle: { color: '#f8fafc', type: 'dashed', width: 1.2 },
              data: [{ xAxis: 0 }]
}
          }
        ]
      }
    }
  } catch (e) {
    console.error('updateSignalProcessing error:', e)
  }
}

const chartOption = shallowRef<any>(null)

function safeUpdateChartOption() {
  try {
    const currentFs = unref(fs)
    const currentSignal = unref(signalData)
    const currentProcessed = unref(processedSignal)
    const values = currentSignal.length > 0 ? currentSignal : [0, 0, 0, 0]
    const valuesProcessed = currentProcessed.length > 0 ? currentProcessed : values
    const xStart = Math.max(0, Number(unref(parsedStartSec)) || 0)
    const currentAnalyzeResult = unref(analyzeResult)
    const isAbnormal = currentAnalyzeResult?.riskLevel === 'HIGH' || currentAnalyzeResult?.riskLevel === 'MEDIUM'
    const processedColor = isAbnormal ? '#ef4444' : '#22d3ee'

    const maxRenderPoints = 7000
    const renderStep = Math.max(1, Math.ceil(values.length / maxRenderPoints))
    const points: Array<[number, number]> = []
    const pointsProcessed: Array<[number, number]> = []
    for (let i = 0; i < values.length; i += renderStep) {
      points.push([xStart + i / currentFs, values[i]])
      pointsProcessed.push([xStart + i / currentFs, valuesProcessed[i]])
    }
    const totalSec = Math.max(1, values.length / currentFs)
    const currentZoom = Number.isFinite(unref(zoomPercent)) ? unref(zoomPercent) : 100
    const zoomScale = Math.max(currentZoom / 100, 0.1)
    const viewSec = Math.min(totalSec, Math.max(1, totalSec / zoomScale))
    const xMax = xStart + totalSec

    const currentRPeaks = unref(rPeaks)
    const currentRPeakLabels = unref(rPeakLabels)
    const currentShowRPeaks = unref(showRPeaks)
    const maxPeakMarks = 1000
    const peakStep = Math.max(1, Math.ceil(currentRPeaks.length / maxPeakMarks))
    const peakPoints = currentShowRPeaks
      ? currentRPeaks
          .map((idx, i) => ({ idx, label: currentRPeakLabels[i] || '?' }))
          .filter((item) => item.idx >= 0 && item.idx < values.length)
          .filter((_, i) => i % peakStep === 0)
          .map((item) => ({ coord: [xStart + item.idx / currentFs, valuesProcessed[item.idx]], value: item.label }))
      : []

    const currentPatchDisplayWindows = unref(patchDisplayWindows)
    const currentPatchSummaries = unref(patchSummaries)
    const currentShowPatchWindows = unref(showPatchWindows)
    const visiblePatchKeySet = new Set(
      currentPatchDisplayWindows.map((w) => `${w.start}-${w.end}`)
    )
    const displayedPatchSummaries = currentShowPatchWindows
      ? currentPatchSummaries.filter((w) => visiblePatchKeySet.has(`${w.start}-${w.end}`))
      : []

    const markAreas = currentShowPatchWindows
      ? displayedPatchSummaries.map((w) => [
          { xAxis: xStart + w.start / currentFs, itemStyle: { color: `${w.color}26`, borderColor: w.color, borderWidth: 1 } },
          { xAxis: xStart + w.end / currentFs }
        ])
      : []
    const patchBoundaryLines = currentShowPatchWindows
      ? displayedPatchSummaries.flatMap((w) => [
          { xAxis: xStart + w.start / currentFs, lineStyle: { color: w.color, type: 'dashed', width: 1 } },
          { xAxis: xStart + w.end / currentFs, lineStyle: { color: w.color, type: 'dashed', width: 1 } }
        ])
      : []

    const currentShowOriginal = unref(showOriginal)
    const currentShowProcessed = unref(showProcessed)
    chartOption.value = {
      tooltip: {
        trigger: 'axis',
        backgroundColor: 'rgba(15, 23, 42, 0.95)',
        borderColor: '#334155',
        textStyle: { color: '#f8fafc' }
      },
      grid: { top: 12, bottom: 48, left: 40, right: 20 },
      dataZoom: [
        { type: 'inside', xAxisIndex: 0, startValue: xStart, endValue: xStart + viewSec },
        { type: 'slider', xAxisIndex: 0, bottom: 6, height: 18, startValue: xStart, endValue: xStart + viewSec }
      ],
      xAxis: {
        type: 'value',
        min: xStart,
        max: xMax,
        axisLabel: { color: '#64748b', formatter: (v: number) => `${v.toFixed(1)}s` },
        splitLine: { lineStyle: { color: 'rgba(51,65,85,0.25)' } }
      },
      yAxis: {
        type: 'value',
        splitLine: { lineStyle: { color: 'rgba(51, 65, 85, 0.5)' } },
        axisLabel: { color: '#64748b' }
      },
      series: [
        {
          data: currentShowOriginal ? points : [],
          type: 'line',
          smooth: 0.08,
          showSymbol: false,
          lineStyle: { color: '#1e40af', width: 1.1, opacity: 0.8 },
          name: 'Original',
          markArea: {
            data: markAreas
          },
          markLine: {
            symbol: 'none',
            lineStyle: {
              color: 'rgba(148,163,184,0.5)',
              width: 1,
              type: 'dashed'
            },
            label: { show: false },
            data: patchBoundaryLines
          }
        },
        {
          data: currentShowProcessed ? pointsProcessed : [],
          type: 'line',
          smooth: 0.08,
          showSymbol: false,
          lineStyle: { color: processedColor, width: 1.5 },
          name: 'Processed',
          markPoint: {
            symbol: 'circle',
            symbolSize: 8,
            itemStyle: { color: '#000000', borderColor: '#ffffff', borderWidth: 1.5 },
            label: { show: true, color: '#f8fafc', fontSize: 9, formatter: (p: any) => p?.value || '?' },
            data: peakPoints.map((p) => ({ coord: p.coord, value: p.value }))
          },
          markLine: {
            symbol: 'none',
            lineStyle: {
              color: 'rgba(0,0,0,0.35)',
              width: 1,
              type: 'solid'
            },
            label: { show: false },
            data: peakPoints.map((p) => ({ xAxis: p.coord[0] }))
          },
          areaStyle: undefined
        },
        {
          type: 'line',
          data: [],
          markLine: { symbol: 'none', label: { show: false }, data: [] }
        }
      ]
    }
  } catch (e) {
    console.error('updateChartOption error:', e)
  }
}

watch([showOriginal, showProcessed, showRPeaks, showPatchWindows, zoomPercent], safeUpdateChartOption, { deep: false })

const riskClass = computed(() => {
  if (!analyzeResult.value) return 'text-slate-300'
  if (analyzeResult.value.riskLevel === 'HIGH') return 'text-rose-300'
  if (analyzeResult.value.riskLevel === 'MEDIUM') return 'text-amber-300'
  return 'text-emerald-300'
})

const aiAdvice = computed(() => {
  if (!analyzeResult.value) return '请先上传记录并完成一次 AI 推理。'
  if (analyzeResult.value.rejected) return '信号质量或特征分布超出可置信范围，建议重新上传更清晰波形后复测。'
  if (analyzeResult.value.riskLevel === 'HIGH') return '检测到高风险节律模式，建议立即复核并结合临床进行处置。'
  if (analyzeResult.value.riskLevel === 'MEDIUM') return '检测到中风险异常，建议持续监测并尽快完成复核。'
  return '当前片段未发现高风险模式，建议继续常规监测。'
})

// Agent 诊断：实时分析完成后自动触发
const originalAnalysisRequestId = ref<string>('')

// 包装 analyze 方法，在开始新分析时重置状态
async function startNewAnalysis() {
  agentAutoRun.value = false
  draftSubmitted.value = false
  await ecgStore.analyze()
}

async function autoRunAgentDiagnosis() {
  if (!analyzeResult.value?.requestId || agentRunning.value) return
  if (!signalData.value.length) return
  agentRunning.value = true
  agentAutoRun.value = true

  // 保存原始 ECG 分析的 requestId，供 submitDrafts 使用
  originalAnalysisRequestId.value = analyzeResult.value.requestId

  const signal = analysisSignal.value?.length > 0
    ? analysisSignal.value
    : signalData.value.map((v) => [v, v])

  const req = {
    requestId: `agent-${Date.now()}`,
    patientId: currentPatient.value?.patientId || patientId.value,
    samplingRate: samplingRate.value,
    signal,
    existingAnalysis: analyzeResult.value || undefined,
  }

  try {
    await agentStore.startStreamingDiagnosis(req)
  } catch (err: any) {
    console.warn('Agent auto-diagnosis failed:', err)
  } finally {
    agentRunning.value = false
  }
}

// Agent 诊断草稿：医生可编辑后提交
const draftAdviceType = ref<string>('MEDICATION')
const draftAdvicePriority = ref<string>('MEDIUM')
const draftAdviceContent = ref<string>('')
const draftFollowupTitle = ref<string>('')
const draftFollowupDescription = ref<string>('')
const draftFollowupDate = ref<string>('')
const draftSubmitting = ref(false)
const draftSubmitted = ref(false)

// 诊断纠正：医生可修改模型预测结果
const overrideClass = ref<string>('')
const overrideRiskLevel = ref<string>('')
const overrideNotes = ref<string>('')

const diagnosisClassOptions = [
  { value: '', label: '不修改（保留原结果）' },
  ...DIAGNOSIS_CLASS_OPTIONS,
]

const riskLevelOptions = [
  { value: '', label: '不修改（保留原结果）' },
  { value: 'LOW', label: '低风险' },
  { value: 'MEDIUM', label: '中风险' },
  { value: 'HIGH', label: '高风险' },
]

function initDrafts() {
  // 从 Agent 结果初始化草稿
  const explanation = agentStore.explanationResult
  const followup = agentStore.followupPlan
  const analysis = agentStore.analysisResult

  // 建议内容：优先用 explanation summary，否则为空
  draftAdviceContent.value = explanation?.summary || ''
  draftAdviceType.value = 'MEDICATION'
  draftAdvicePriority.value = analysis?.riskLevel === 'HIGH' ? 'HIGH' : analysis?.riskLevel === 'MEDIUM' ? 'MEDIUM' : 'LOW'

  // 随访内容
  const followupType = followup?.followupType || 'MONITORING'
  const followupTypeMap: Record<string, string> = {
    RECHECK: '复查', MONITORING: '持续监测', CONSULTATION: '专科会诊',
    LIFESTYLE: '生活方式调整', EMERGENCY: '紧急处理'
  }
  draftFollowupTitle.value = `${followupTypeMap[followupType] || followupType} - ${analysis?.predictedLabel || ''}`
  const descParts: string[] = []
  if (followup?.instructions?.length) descParts.push('注意事项：' + followup.instructions.join('；'))
  if (followup?.alertConditions?.length) descParts.push('警示条件：' + followup.alertConditions.join('；'))
  draftFollowupDescription.value = descParts.join('\n')
  // 默认30天后
  const d = new Date(); d.setDate(d.getDate() + 30)
  draftFollowupDate.value = d.toISOString().slice(0, 16)

  // 诊断纠正：默认不修改
  overrideClass.value = ''
  overrideRiskLevel.value = ''
  overrideNotes.value = ''
}

async function submitDrafts() {
  if (!patientId.value && !currentPatient.value?.patientId) {
    message.error('请先选择患者')
    return
  }

  // ── 串联：统一患者上下文 ──
  // 优先用 agentStore 的结果（Agent 诊断的最终版本）
  const agentDone = agentStore.isCompleted
  const pid = agentDone
    ? (agentStore.patientId || currentPatient.value?.patientId || patientId.value)
    : (currentPatient.value?.patientId || patientId.value)
  const reqId = originalAnalysisRequestId.value || agentStore.requestId || analyzeResult.value?.requestId || `agent-${Date.now()}`
  const analysis = agentStore.analysisResult
  draftSubmitting.value = true
  try {
    // 建议内容只包含医生写的医嘱，诊断纠正单独存到病例结果里（不推送给患者）
    let adviceContent = draftAdviceContent.value.trim()

    // 提交建议
    if (adviceContent) {
      await createAdvice({
        patientId: pid,
        caseId: reqId,
        type: draftAdviceType.value as any,
        content: adviceContent,
        priority: draftAdvicePriority.value as any,
      })
    }

    // 如果有诊断纠正，同时更新 case_result 的最终诊断
    if (overrideClass.value || overrideRiskLevel.value || overrideNotes.value.trim()) {
      const classLabels: Record<string, string> = { N: getDiagnosisLabelByClass('N'), S: getDiagnosisLabelByClass('S'), V: getDiagnosisLabelByClass('V'), F: getDiagnosisLabelByClass('F'), Q: getDiagnosisLabelByClass('Q') }
      try {
        await updateFinalDiagnosis(reqId, {
          finalClass: overrideClass.value || undefined,
          finalLabel: overrideClass.value ? (classLabels[overrideClass.value] || overrideClass.value) : undefined,
          finalRiskLevel: overrideRiskLevel.value || undefined,
          doctorComment: overrideNotes.value.trim() || undefined,
        })
      } catch (e) {
        console.warn('Failed to update final diagnosis:', e)
      }
    }
    // 提交随访
    if (draftFollowupTitle.value.trim()) {
      await createFollowup({
        patientId: pid,
        title: draftFollowupTitle.value.trim(),
        description: draftFollowupDescription.value.trim() || undefined,
        scheduledAt: draftFollowupDate.value || new Date().toISOString(),
      })
    }
    draftSubmitted.value = true
    message.success('诊断建议与随访计划已提交')
  } catch (err: any) {
    message.error(err.message || '提交失败')
  } finally {
    draftSubmitting.value = false
  }
}

// Agent 完成后自动初始化草稿
watch(() => agentStore.isCompleted, (completed) => {
  if (completed && !draftSubmitted.value) {
    // 将 Agent 结果同步回流到实时诊断的显示区域
    if (agentStore.analysisResult) {
      analyzeResult.value = agentStore.analysisResult
    }
    initDrafts()
  }
}, { immediate: true })

// Agent 步骤定义和状态函数
const STEP_LIST = [
  { key: 'triage', label: '分诊评估', icon: Stethoscope, desc: '评估紧急程度与诊断类别' },
  { key: 'analysis', label: 'AI推理', icon: Brain, desc: '深度学习模型ECG分类推理' },
  { key: 'reflection', label: '自我反思', icon: Search, desc: 'Self-Reflection质量校验' },
  { key: 'debate', label: '多Agent辩论', icon: Scale, desc: '挑战-辩护-裁决三方辩论' },
  { key: 'explanation', label: '诊断解释', icon: FileText, desc: 'RAG增强的循证医学解释' },
  { key: 'review', label: '审核决策', icon: Shield, desc: 'Human-in-the-Loop审核' },
  { key: 'followup', label: '随访规划', icon: CalendarCheck2, desc: '智能随访计划生成' },
]

function getStepState(stepKey: string): string {
  const steps = ['triage', 'analysis', 'reflection', 'debate', 'explanation', 'review', 'followup']
  const currentIdx = steps.indexOf(agentStore.currentStep)
  const stepIdx = steps.indexOf(stepKey)
  if (agentStore.isFailed && stepKey === agentStore.currentStep) return 'failed'
  if (stepIdx < currentIdx || agentStore.isCompleted) return 'completed'
  if (stepIdx === currentIdx && (agentStore.status === 'RUNNING' || agentStore.streaming)) return 'running'
  if (stepIdx === currentIdx && agentStore.status === 'WAITING_HUMAN') return 'running'
  return 'pending'
}

function getStepColor(state: string): string {
  switch (state) {
    case 'completed': return 'text-emerald-400'
    case 'running': return 'text-purple-400'
    case 'failed': return 'text-rose-400'
    default: return 'text-slate-500'
  }
}

function getStepBg(state: string): string {
  switch (state) {
    case 'completed': return 'bg-emerald-400/15 border-emerald-400/30'
    case 'running': return 'bg-purple-400/15 border-purple-400/30 animate-pulse'
    case 'failed': return 'bg-rose-400/15 border-rose-400/30'
    default: return 'bg-slate-800/50 border-slate-600/30'
  }
}

// 监听实时诊断结果，自动触发 Agent（避免 Agent 结果回流时再次触发）
watch(analyzeResult, async (result) => {
  if (result?.requestId && result?.confidence > 0 && !agentAutoRun.value) {
    // 等 DOM 更新完再触发 Agent
    await nextTick()
    setTimeout(() => autoRunAgentDiagnosis(), 500)
  }
})

// 新增：加载上次诊断用于对比
async function loadPreviousDiagnosis() {
  if (!patientId.value || !analyzeResult.value) return
  
  loadingComparison.value = true
  try {
    const history: any = await getEcgHistory()
    const list = Array.isArray(history) ? history : []
    const currentRequestId = analyzeResult.value?.requestId
    const currentPatientId = patientId.value

    const getTime = (item: any) => {
      const raw = item?.timestamp || item?.createdAt || item?.updatedAt
      const value = raw ? new Date(raw).getTime() : Number.NEGATIVE_INFINITY
      return Number.isFinite(value) ? value : Number.NEGATIVE_INFINITY
    }

    const candidates = list
      .filter((item: any) => item && item.requestId && item.requestId !== currentRequestId)
      .sort((a: any, b: any) => getTime(b) - getTime(a))

    const samePatientCandidates = candidates.filter((item: any) => item.patientId && item.patientId === currentPatientId)
    previousDiagnosis.value = (samePatientCandidates[0] || candidates[0] || null)
  } catch (err: any) {
    message.error(err.message || '加载诊断记录失败')
    previousDiagnosis.value = null
  } finally {
    loadingComparison.value = false
  }
}

// 新增：加载置信度解释数据
async function loadConfidenceExplain() {
  if (!analyzeResult.value?.requestId) return
  
  loadingExplain.value = true
  try {
    const explain: any = await getCaseExplain(analyzeResult.value.requestId)
    explainData.value = explain
  } catch (err: any) {
    message.error(err.message || '加载置信度分析失败')
    explainData.value = null
  } finally {
    loadingExplain.value = false
  }
}


</script>

<template>
  <main class="mx-auto w-full max-w-7xl px-4 py-8 sm:px-6 lg:px-8">
    <!-- 重名患者选择弹窗 -->
    <div v-if="showPatientConflictDialog" class="fixed inset-0 z-50 flex items-center justify-center bg-black/60 backdrop-blur-sm" @click.self="showPatientConflictDialog = false">
      <div class="w-full max-w-md rounded-2xl border border-slate-700/40 bg-slate-900/95 p-6 shadow-2xl">
        <div class="flex items-center justify-between mb-4">
          <h3 class="text-lg font-semibold text-white">选择患者</h3>
          <button class="rounded-lg p-1 text-slate-400 hover:bg-slate-800 hover:text-white transition" @click="showPatientConflictDialog = false">
            <X class="h-5 w-5" />
          </button>
        </div>
        <p class="mb-4 text-sm text-slate-300">找到多个名为「<span class="font-medium text-cyan-200">{{ patientSearchName }}</span>」的患者，请选择：</p>
        <div class="space-y-2 max-h-60 overflow-y-auto">
          <div v-for="c in patientCandidates" :key="c.patientId"
            class="flex cursor-pointer items-center justify-between rounded-xl border border-slate-700/40 bg-slate-800/40 p-3 transition hover:border-cyan-400/30 hover:bg-cyan-400/10"
            @click="selectCandidate(c)">
            <div>
              <p class="text-sm font-medium text-white">{{ c.realName }}</p>
              <p class="text-xs text-slate-400">{{ c.patientId }}</p>
            </div>
            <span class="text-xs text-cyan-300">选择</span>
          </div>
        </div>
      </div>
    </div>
    <section class="glass-panel rise-in relative overflow-hidden p-6">
      <div class="relative flex flex-wrap items-start justify-between gap-4">
        <div class="max-w-3xl">
          <p class="text-xs uppercase tracking-[0.16em] text-cyan-100/80">实时心电工作台</p>
          <h2 class="mt-1 text-2xl font-semibold text-white">AI 临床诊断中心</h2>
          <p class="mt-2 text-sm text-slate-300">支持记录组上传、波形预览与实时 AI 推理分析。</p>
        </div>
      </div>
    </section>

    <div v-if="errorMessage" class="mt-5 rounded-xl border border-rose-400/30 bg-rose-500/10 px-4 py-3 text-sm text-rose-100">
      {{ errorMessage }}
    </div>

    <div class="mt-6 grid gap-6 lg:grid-cols-[260px_1fr]">
      <aside class="glass-panel rise-in space-y-3 p-3">
        <div class="mb-4 rounded-lg border border-cyan-500/30 bg-cyan-500/10 p-3">
          <p class="mb-2 text-xs font-medium text-cyan-200">当前患者</p>
          <p class="truncate text-sm font-semibold text-white">{{ currentPatient?.name || '未选择' }}</p>
          <p class="mt-1 text-xs text-slate-400">{{ currentPatient?.patientId ? `${currentPatient.patientId}` : '-' }}</p>
        </div>

        <button class="mb-2 w-full rounded-xl border px-4 py-3 text-left text-sm transition" :class="activeSection === 'realtime' ? 'border-cyan-300/40 bg-cyan-400/20 text-white' : 'border-slate-700/40 bg-slate-900/30 text-slate-300 hover:bg-slate-900/55'" @click="activeSection = 'realtime'">心电分析</button>
        
        <div v-if="analyzeResult" class="border-t border-slate-700/40 pt-3 mt-3">
          <button class="mb-2 w-full rounded-xl border px-4 py-3 text-left text-sm transition" :class="activeSection === 'comparison' ? 'border-cyan-300/40 bg-cyan-400/20 text-white' : 'border-slate-700/40 bg-slate-900/30 text-slate-300 hover:bg-slate-900/55'" @click="() => { activeSection = 'comparison'; if (!previousDiagnosis) loadPreviousDiagnosis() }">
            <span class="inline-flex items-center gap-1"><BarChart3 class="h-4 w-4" /> 历史诊断</span>
          </button>
          <button class="mb-2 w-full rounded-xl border px-4 py-3 text-left text-sm transition" :class="activeSection === 'confidence' ? 'border-cyan-300/40 bg-cyan-400/20 text-white' : 'border-slate-700/40 bg-slate-900/30 text-slate-300 hover:bg-slate-900/55'" @click="() => { activeSection = 'confidence'; if (!explainData) loadConfidenceExplain() }">
            <span class="inline-flex items-center gap-1"><Sparkles class="h-4 w-4" /> 置信度分析</span>
          </button>
          <button class="mb-2 w-full rounded-xl border px-4 py-3 text-left text-sm transition" :class="activeSection === 'agent' ? 'border-purple-300/40 bg-purple-400/20 text-white' : 'border-slate-700/40 bg-slate-900/30 text-slate-300 hover:bg-slate-900/55'" @click="activeSection = 'agent'">
            <span class="inline-flex items-center gap-1"><Brain class="h-4 w-4" /> 智能分析</span>
            <span v-if="agentStore.loading || agentStore.streaming" class="ml-1 inline-block h-2 w-2 animate-pulse rounded-full bg-purple-400"></span>
          </button>
        </div>
      </aside>

      <section class="glass-panel rise-in p-6">
        <header class="mb-5 border-b border-slate-700/40 pb-4">
          <h3 class="text-lg font-semibold text-white">{{ activeTitle }}</h3>
          <p class="mt-1 text-sm text-slate-300">{{ activeDesc }}</p>
        </header>

        <div v-if="activeSection === 'realtime'" class="grid gap-5 xl:grid-cols-[minmax(0,1fr)_300px]">
          <div class="space-y-4">
            <div class="rounded-xl border border-cyan-300/25 bg-cyan-500/10 p-4">
              <div class="grid gap-2 text-xs md:grid-cols-3">
                <div class="rounded-lg border border-cyan-300/30 bg-cyan-400/10 px-3 py-2 text-cyan-100">患者选择与记录解析</div>
                <div class="rounded-lg border border-cyan-300/30 bg-cyan-400/10 px-3 py-2 text-cyan-100">波形预览与参数调节</div>
                <div class="rounded-lg border border-cyan-300/30 bg-cyan-400/10 px-3 py-2 text-cyan-100">AI 推理与结果输出</div>
              </div>
            </div>

            <div class="rounded-xl border border-slate-700/40 bg-slate-900/30">
              <button class="flex w-full items-center justify-between p-4 text-sm font-semibold text-white" @click="showPatientSection = !showPatientSection">
                <span>患者与记录组</span>
                <ChevronUp v-if="showPatientSection" class="h-4 w-4" />
                <ChevronDown v-else class="h-4 w-4" />
              </button>
              
              <div v-show="showPatientSection" class="p-4 pt-0">
                <div class="grid gap-3 md:grid-cols-[1fr_auto]">
                  <div class="patient-select-wrapper relative">
                    <User class="pointer-events-none absolute left-3 top-1/2 h-4 w-4 -translate-y-1/2 text-slate-400 z-10" />
                    <div class="relative">
                      <input v-model="patientId" class="glass-input has-icon w-full text-sm pr-8" placeholder="请输入患者编号或姓名" @focus="patientDropdownOpen = true" @click.stop="patientDropdownOpen = !patientDropdownOpen" />
                      <div class="absolute right-3 top-1/2 -translate-y-1/2 pointer-events-none">
                        <svg class="w-4 h-4 text-slate-400" :class="{ 'rotate-180': patientDropdownOpen }" fill="none" stroke="currentColor" viewBox="0 0 24 24">
                          <path stroke-linecap="round" stroke-linejoin="round" stroke-width="2" d="M19 9l-7 7-7-7"></path>
                        </svg>
                      </div>
                    </div>
                    <div v-if="patientDropdownOpen && patientOptions.length > 0" class="absolute z-50 mt-1 w-full max-h-60 overflow-y-auto rounded-lg border border-slate-700/40 bg-slate-900/95 backdrop-blur-sm shadow-xl">
                      <div v-for="item in patientOptions" :key="item" 
                        class="px-3 py-2 text-sm text-slate-300 hover:bg-cyan-400/15 hover:text-white cursor-pointer transition-colors"
                        :class="{ 'bg-cyan-400/20 text-white': item === patientId }"
                        @click="selectPatientFromDropdown(item)">
                        {{ item }}
                      </div>
                    </div>
                  </div>
                  <button :disabled="patientLoading || !patientId.trim()" class="glass-btn min-w-24 text-sm disabled:opacity-60" @click="handleLoadPatient">
                    <span class="inline-flex items-center gap-1">
                      <RefreshCw class="h-4 w-4" :class="{ 'animate-spin': patientLoading }" />
                      {{ patientLoading ? '加载中' : '加载患者' }}
                    </span>
                  </button>
                </div>

                <div class="mt-3 grid gap-3 md:grid-cols-3">
                  <label class="cursor-pointer flex items-center gap-2 rounded-lg border border-slate-600/40 bg-slate-800/40 px-3 py-2 text-xs text-slate-300 hover:bg-slate-700/50 transition">
                    <Upload class="h-4 w-4" />
                    <div>
                      <div class="font-medium">上传 .dat 文件</div>
                      <div class="text-[10px] text-slate-400">.dat 文件</div>
                    </div>
                    <input type="file" accept=".dat" class="hidden" @change="handleRecordGroupUpload" />
                  </label>
                  <label class="rounded-lg border border-slate-600/40 bg-slate-800/40 px-3 py-2 text-xs text-slate-300">
                    解析起点 (秒)
                    <input v-model.number="uploadStartSec" type="number" min="0" step="1" class="glass-input mt-1 text-sm" />
                  </label>
                  <label class="rounded-lg border border-slate-600/40 bg-slate-800/40 px-3 py-2 text-xs text-slate-300">
                    解析时长 (秒)
                    <input v-model.number="uploadDurationSec" type="number" min="1" step="1" class="glass-input mt-1 text-sm" />
                  </label>
                </div>

                <div class="mt-3 flex flex-wrap items-center gap-3 text-xs text-slate-300">
                  <div class="rounded-lg border border-slate-700/40 bg-slate-800/40 px-3 py-2">数据源：<span class="font-medium" :class="signalSource ? 'text-emerald-300' : 'text-slate-400'">{{ signalSource || '未上传' }}</span></div>
                  <div class="rounded-lg border border-slate-700/40 bg-slate-800/40 px-3 py-2">采样率：<span class="font-medium text-cyan-200">{{ samplingRate }} Hz</span></div>
                  <div class="rounded-lg border border-slate-700/40 bg-slate-800/40 px-3 py-2">已选择：<span class="font-medium text-cyan-100">{{ pendingRecordFiles.length }}</span> 个文件</div>
                  <button :disabled="loadingData || pendingRecordFiles.length === 0" class="glass-btn text-sm disabled:opacity-60" @click="parseSelectedRecordGroup">
                    {{ loadingData ? '解析中...' : '解析记录' }}
                  </button>
                </div>
              </div>
            </div>

            <div class="rounded-xl border border-slate-700/40 bg-slate-900/30">
              <button class="flex w-full items-center justify-between p-4 text-sm font-semibold text-white" @click="showWaveformSection = !showWaveformSection">
                <span>波形预览与控制</span>
                <ChevronUp v-if="showWaveformSection" class="h-4 w-4" />
                <ChevronDown v-else class="h-4 w-4" />
              </button>

              <div v-show="showWaveformSection" class="p-4 pt-0">
                <div class="mb-3 flex items-center justify-end">
                  <button class="inline-flex items-center gap-1 text-xs text-cyan-100" @click="showAdvancedViz = !showAdvancedViz">
                    {{ showAdvancedViz ? '收起高级设置' : '展开高级设置' }}
                    <ChevronUp v-if="showAdvancedViz" class="h-3.5 w-3.5" />
                    <ChevronDown v-else class="h-3.5 w-3.5" />
                  </button>
                </div>

                <!-- 智能显示控制 -->
                <div class="mb-4 grid gap-3 md:grid-cols-3">
                  <div class="rounded-lg border border-slate-600/40 bg-slate-800/40 px-3 py-2">
                    <div class="text-xs text-slate-300">数据总量</div>
                    <div class="mt-1 text-sm font-semibold text-cyan-200">{{ signalData.length }} 点</div>
                  </div>
                  <div class="rounded-lg border border-slate-600/40 bg-slate-800/40 px-3 py-2">
                    <div class="text-xs text-slate-300">缩放级别</div>
                    <input v-model.number="zoomPercent" type="number" min="10" max="500" step="10" class="mt-1 w-full bg-transparent text-lg font-semibold text-cyan-200" />
                  </div>
                  <div class="rounded-lg border border-slate-600/40 bg-slate-800/40 px-3 py-2">
                    <div class="text-xs text-slate-300">总时长</div>
                    <div class="mt-1 text-sm font-semibold text-cyan-200">{{ (signalData.length / fs).toFixed(1) }} s</div>
                  </div>
                </div>

                <!-- 波形显示区域 -->
                <div class="mb-4">
                  <div class="relative h-[400px] rounded-lg border border-slate-600/40 bg-[#091428] p-2">
                    <div v-if="loadingData" class="flex h-full items-center justify-center text-sm text-cyan-200">正在加载上传数据...</div>
                    <div v-else-if="signalData.length === 0" class="flex h-full flex-col items-center justify-center gap-3 text-sm text-slate-400">
                      <Upload class="h-8 w-8 text-slate-500" />
                      <p>请上传 .dat 文件</p>
                    </div>
                    <template v-else>
                      <v-chart class="h-full w-full" :option="chartOption" :update-options="{ notMerge: true }" autoresize />
                      <div class="absolute right-2 top-2 rounded bg-slate-900/80 px-2 py-1 text-[10px] text-slate-300">
                        {{ signalData.length }} 点 ({{ (signalData.length / fs).toFixed(1) }}s)
                      </div>
                    </template>
                  </div>
                </div>

                <div class="grid gap-3 md:grid-cols-4">
                  <div class="rounded-lg border border-slate-600/40 bg-slate-800/40 px-3 py-2">
                    <div class="text-xs text-slate-300">采样点数量</div>
                    <div class="mt-1 text-lg font-semibold text-cyan-200">{{ signalData.length || 0 }}</div>
                  </div>
                  <div class="rounded-lg border border-slate-600/40 bg-slate-800/40 px-3 py-2">
                    <div class="text-xs text-slate-300">R 波数量</div>
                    <div class="mt-1 text-lg font-semibold text-cyan-200">{{ rPeaks.length }}</div>
                  </div>
                  <div class="rounded-lg border border-slate-600/40 bg-slate-800/40 px-3 py-2">
                    <div class="text-xs text-slate-300">均值 RR</div>
                    <div class="mt-1 text-sm font-semibold text-cyan-200">{{ rrStats.meanRR.toFixed(1) }} ms</div>
                  </div>
                  <div class="rounded-lg border border-slate-600/40 bg-slate-800/40 px-3 py-2">
                    <div class="text-xs text-slate-300">窗口分段数</div>
                    <div class="mt-1 text-lg font-semibold text-cyan-200">{{ patchWindows.length }}</div>
                  </div>
                </div>

                <div class="mt-3 grid gap-3 md:grid-cols-2">
                  <label class="rounded-lg border border-slate-600/40 bg-slate-800/40 px-3 py-2 text-xs text-slate-300">
                    显示控制
                    <div class="mt-2 flex flex-wrap gap-3">
                      <label class="inline-flex items-center gap-1"><input v-model="showOriginal" type="checkbox" /> 原始波形</label>
                      <label class="inline-flex items-center gap-1"><input v-model="showProcessed" type="checkbox" /> 处理后波形</label>
                      <label class="inline-flex items-center gap-1"><input v-model="showRPeaks" type="checkbox" /> 标记 R 波</label>
                      <label class="inline-flex items-center gap-1"><input v-model="showPatchWindows" type="checkbox" /> 标记窗口分段</label>
                    </div>
                  </label>
                  <div class="rounded-lg border border-slate-600/40 bg-slate-800/40 px-3 py-2 text-xs text-slate-300">
                    <div>当前记录信息</div>
                    <div class="mt-1 text-sm font-medium text-cyan-200">{{ recordName || '-' }}</div>
                    <div class="mt-1 text-[11px] text-slate-400">总共解析到的标记/注释数：{{ annotationBeats.length }}</div>
                  </div>
                </div>

                <div v-if="showAdvancedViz" class="mt-3 rounded-lg border border-slate-700/40 bg-slate-950/40 p-3 text-xs text-slate-300">
                  <div class="grid gap-2 md:grid-cols-2">
                    <label class="inline-flex items-center gap-2"><input v-model="useNotch" type="checkbox" /> 60Hz陷波</label>
                    <label class="inline-flex items-center gap-2"><input v-model="useHighpass" type="checkbox" /> 0.5Hz高通</label>
                    <label class="inline-flex items-center gap-2"><input v-model="useDenoise" type="checkbox" /> 去噪</label>
                    <label class="flex items-center gap-2">
                      <span>归一化</span>
                      <select v-model="normalization" class="glass-input text-xs">
                        <option value="none">None</option>
                        <option value="minmax">Min-Max</option>
                        <option value="zscore">Z-Score</option>
                        <option value="robust">Robust</option>
                      </select>
                    </label>
                  </div>
                  <p class="mt-2 text-[11px] text-slate-400">窗口抽样显示：{{ patchDisplayWindows.length }} / {{ patchWindows.length }}</p>
                </div>
              </div>
            </div>

            <div class="rounded-xl border border-slate-700/40 bg-slate-900/30">
              <button class="flex w-full items-center justify-between p-4 text-sm font-semibold text-white" @click="showAnalyzeSection = !showAnalyzeSection">
                <span>推理分析</span>
                <ChevronUp v-if="showAnalyzeSection" class="h-4 w-4" />
                <ChevronDown v-else class="h-4 w-4" />
              </button>

              <div v-show="showAnalyzeSection" class="p-4 pt-0">
                <div class="flex flex-wrap items-center justify-between gap-3">
                  <p class="text-sm font-semibold text-white">执行推理</p>
                  <button :disabled="analyzeLoading || signalData.length < 64 || signalSource !== 'UPLOAD' || !patientId.trim()" class="glass-btn-primary text-sm disabled:opacity-60" @click="startNewAnalysis">
                    <span class="inline-flex items-center gap-2">
                      <Cpu class="h-4 w-4" />
                      {{ analyzeLoading ? '分析中...' : '执行 AI 推理' }}
                    </span>
                  </button>
                </div>
                <p class="mt-2 text-xs text-slate-400">先完成“解析记录组”，再执行推理。未填写患者编号时按钮自动禁用。</p>
              </div>
            </div>

            <div v-if="currentPatient || diagnosisHistory.length > 0" class="rounded-xl border border-slate-700/40 bg-slate-900/30 p-4">
              <button class="flex w-full items-center justify-between text-sm font-semibold text-white" @click="showPatientExtras = !showPatientExtras">
                <span>患者信息与诊断记录（可选查看）</span>
                <ChevronUp v-if="showPatientExtras" class="h-4 w-4" />
                <ChevronDown v-else class="h-4 w-4" />
              </button>
              <div v-if="showPatientExtras" class="mt-3 space-y-3">
                <div v-if="currentPatient" data-patient-card class="overflow-hidden rounded-xl border border-cyan-300/20 bg-cyan-500/5 animate-fadeIn">
                  <PatientCard :patient="currentPatient" @view-details="showRecordModal = true" />
                </div>
                <div v-if="currentPatient && diagnosisHistory.length > 0" class="overflow-hidden rounded-xl border border-slate-700/40 bg-slate-900/20">
                  <div class="border-b border-slate-700/40 px-4 py-3">
                    <h3 class="text-sm font-semibold text-white">诊断记录</h3>
                    <p class="mt-1 text-xs text-slate-400">共 {{ diagnosisHistory.length }} 条记录</p>
                  </div>
                  <div class="max-h-96 overflow-y-auto p-4">
                    <DiagnosisHistory />
                  </div>
                </div>
              </div>
            </div>

            <div class="rounded-xl border border-slate-700/40 bg-[#091428] p-3">
              <button class="mb-2 flex w-full items-center justify-between text-xs text-slate-300" @click="showPatchDetail = !showPatchDetail">
                <span>窗口分段详情（高级）</span>
                <ChevronUp v-if="showPatchDetail" class="h-3.5 w-3.5" />
                <ChevronDown v-else class="h-3.5 w-3.5" />
              </button>
              <div v-if="showPatchDetail">
                <div class="mb-2 flex items-center justify-between">
                  <div class="text-[11px] text-slate-400">
                    {{ selectedPatch ? `#${selectedPatch.idx + 1} / ${patchWindows.length}${selectedPatch.symbol !== '?' ? ` (${selectedPatch.symbol})` : ''}` : '暂无可用分段' }}
                  </div>
                </div>
                <input
                  v-model.number="selectedPatchIndex"
                  :max="Math.max(0, patchWindows.length - 1)"
                  min="0"
                  type="range"
                  class="mb-3 w-full"
                />
                <div class="h-[220px]">
                  <v-chart class="h-full w-full" :option="patchDetailOption" :update-options="{ notMerge: true }" autoresize />
                </div>
              </div>
            </div>
          </div>

          <aside class="space-y-4 xl:sticky xl:top-20">
            <article class="rounded-xl border border-slate-700/40 bg-slate-900/30 p-4">
              <p class="text-xs text-slate-300">当前风险级别</p>
              <p class="mt-2 text-2xl font-semibold" :class="riskClass">{{ analyzeResult?.riskLevel || '待分析' }}</p>
            </article>
            <article class="rounded-xl border border-slate-700/40 bg-slate-900/30 p-4">
              <p class="text-xs text-slate-300">置信度</p>
              <p class="mt-2 text-2xl font-semibold text-cyan-200">{{ analyzeResult ? `${(analyzeResult.confidence * 100).toFixed(1)}%` : '-' }}</p>
              <p class="mt-2 text-xs text-slate-400">延迟 {{ analyzeResult?.latencyMs ?? '-' }} ms</p>
            </article>
            <article class="rounded-xl border border-cyan-300/20 bg-cyan-500/10 p-4">
              <div class="mb-2 inline-flex items-center gap-2 text-sm font-medium text-cyan-100">
                <Sparkles class="h-4 w-4" />
                临床辅助解释
              </div>
              <p class="text-sm leading-6 text-slate-100">{{ aiAdvice }}</p>
            </article>

          </aside>
        </div>

        <!-- 历史诊断 -->
        <div v-if="activeSection === 'comparison'" class="space-y-5">
          <DiagnosisComparison :current="analyzeResult as any" :previous="previousDiagnosis" :loading="loadingComparison" />
        </div>

        <!-- Agent 智能诊断 -->
        <div v-if="activeSection === 'agent'" class="space-y-5">
          <div v-if="!analyzeResult" class="rounded-xl border border-dashed border-slate-600 p-8 text-center text-sm text-slate-300">
            请先在「实时诊断」中完成一次分析。
          </div>

          <template v-else>
            <!-- Progress -->
            <div v-if="agentStore.loading || agentStore.isCompleted || agentStore.isFailed" class="space-y-2">
              <div class="flex items-center justify-between text-xs text-slate-400">
                <span>Agent 工作流进度</span>
                <span>{{ agentStore.stepProgress }}%</span>
              </div>
              <div class="h-2 overflow-hidden rounded-full bg-slate-800">
                <div class="h-full rounded-full bg-gradient-to-r from-purple-500 to-blue-500 transition-all duration-500"
                  :class="{ 'from-rose-500 to-red-600': agentStore.isFailed }"
                  :style="{ width: agentStore.stepProgress + '%' }" />
              </div>
            </div>

            <!-- Error -->
            <div v-if="agentStore.error" class="rounded-xl border border-rose-400/30 bg-rose-400/10 p-4">
              <div class="flex items-center gap-2 text-rose-300">
                <XCircle class="h-5 w-5" />
                <span class="font-medium">诊断异常</span>
              </div>
              <p class="mt-1 text-sm text-rose-200">{{ agentStore.error }}</p>
            </div>

            <!-- Step Timeline -->
            <div class="space-y-3">
              <h3 class="text-sm font-medium text-slate-300">Agent 执行链路</h3>
              <div class="space-y-2">
                <div v-for="step in STEP_LIST" :key="step.key"
                  class="flex items-start gap-3 rounded-xl border p-3 transition-all duration-300"
                  :class="getStepBg(getStepState(step.key))">
                  <div class="mt-0.5">
                    <component :is="step.icon" class="h-5 w-5" :class="getStepColor(getStepState(step.key))" />
                  </div>
                  <div class="flex-1 min-w-0">
                    <div class="flex items-center gap-2">
                      <span class="text-sm font-medium" :class="getStepColor(getStepState(step.key))">{{ step.label }}</span>
                      <Loader2 v-if="getStepState(step.key) === 'running'" class="h-3.5 w-3.5 animate-spin text-purple-400" />
                      <CheckCircle v-else-if="getStepState(step.key) === 'completed'" class="h-3.5 w-3.5 text-emerald-400" />
                      <XCircle v-else-if="getStepState(step.key) === 'failed'" class="h-3.5 w-3.5 text-rose-400" />
                    </div>
                    <p class="text-xs text-slate-400">{{ step.desc }}</p>
                  </div>
                </div>
              </div>
            </div>

            <!-- Waiting for human review -->
            <div v-if="agentStore.isWaitingHuman" class="rounded-2xl border border-amber-400/30 bg-amber-400/10 p-6">
              <div class="flex items-center gap-3">
                <Shield class="h-8 w-8 text-amber-400" />
                <div>
                  <h3 class="text-lg font-semibold text-amber-300">等待医生审核</h3>
                  <p class="text-sm text-amber-200/80">该病例已被标记为需要人工审核</p>
                </div>
              </div>
            </div>

            <!-- Completed Summary -->
            <div v-if="agentStore.isCompleted && agentStore.explanationResult" class="space-y-4">
              <div class="rounded-2xl border border-emerald-400/30 bg-emerald-400/5 p-6">
                <div class="flex items-center gap-3 mb-4">
                  <CheckCircle class="h-8 w-8 text-emerald-400" />
                  <h3 class="text-lg font-semibold text-emerald-300">诊断完成</h3>
                </div>
                <div class="grid gap-4 sm:grid-cols-2 lg:grid-cols-4">
                  <div class="rounded-xl border border-white/10 bg-white/5 p-3">
                    <div class="text-xs text-slate-400">分类结果</div>
                    <div class="mt-1 text-lg font-bold text-white">{{ getDiagnosisLabel(agentStore.analysisResult?.predictedLabel, agentStore.analysisResult?.predictedClass) }}</div>
                  </div>
                  <div class="rounded-xl border border-white/10 bg-white/5 p-3">
                    <div class="text-xs text-slate-400">置信度</div>
                    <div class="mt-1 text-lg font-bold" :class="(agentStore.analysisResult?.confidence || 0) > 0.85 ? 'text-emerald-400' : 'text-amber-400'">
                      {{ ((agentStore.analysisResult?.confidence || 0) * 100).toFixed(1) }}%
                    </div>
                  </div>
                  <div class="rounded-xl border border-white/10 bg-white/5 p-3">
                    <div class="text-xs text-slate-400">风险等级</div>
                    <div class="mt-1 text-lg font-bold" :class="agentStore.analysisResult?.riskLevel === 'HIGH' ? 'text-rose-400' : agentStore.analysisResult?.riskLevel === 'MEDIUM' ? 'text-amber-400' : 'text-emerald-400'">
                      {{ agentStore.analysisResult?.riskLevel || '-' }}
                    </div>
                  </div>
                  <div class="rounded-xl border border-white/10 bg-white/5 p-3">
                    <div class="text-xs text-slate-400">随访类型</div>
                    <div class="mt-1 text-lg font-bold text-white">{{ getFollowupLabel(agentStore.followupPlan?.followupType) }}</div>
                  </div>
                </div>
                <div v-if="agentStore.explanationResult?.summary" class="mt-4">
                  <h4 class="text-sm font-medium text-slate-300">诊断摘要</h4>
                  <p class="mt-1 text-sm text-slate-400">{{ agentStore.explanationResult.summary }}</p>
                </div>
                <div v-if="agentStore.explanationResult?.recommendations?.length" class="mt-3">
                  <h4 class="text-sm font-medium text-slate-300">建议</h4>
                  <ul class="mt-1 space-y-1">
                    <li v-for="(rec, i) in agentStore.explanationResult.recommendations" :key="i" class="text-sm text-slate-400">• {{ rec }}</li>
                  </ul>
                </div>
              </div>
            </div>

            <!-- 可编辑草稿：医生就地修改后提交 -->
            <div v-if="agentStore.isCompleted && !draftSubmitted" class="space-y-4">
              <div class="rounded-2xl border border-cyan-400/30 bg-cyan-400/5 p-6">
                <div class="flex items-center gap-3 mb-4">
                  <FileText class="h-6 w-6 text-cyan-400" />
                  <h3 class="text-lg font-semibold text-cyan-300">诊断草稿（可编辑）</h3>
                </div>
                <p class="mb-4 text-sm text-slate-400">以下内容由 Agent 自动生成，请审核后修改并提交。如需纠正模型诊断结果，请在下方修改。</p>

                <!-- 诊断纠正 -->
                <div class="mb-5 rounded-xl border border-amber-400/20 bg-amber-400/5 p-4 space-y-3">
                  <h4 class="text-sm font-medium text-amber-200 flex items-center gap-2">
                    <AlertTriangle class="h-4 w-4" /> 诊断纠正（可选）
                  </h4>
                  <p class="text-xs text-slate-400">如模型诊断有误，可在此处纠正预测类别和风险等级。</p>
                  <div class="grid gap-3 sm:grid-cols-2">
                    <div>
                      <label class="text-xs text-slate-400">预测类别</label>
                      <div class="mt-1 flex items-center gap-2">
                        <span class="text-xs text-slate-500">原结果：{{ agentStore.analysisResult?.predictedClass || '-' }}</span>
                        <span class="text-xs text-slate-600">→</span>
                      </div>
                      <select v-model="overrideClass" class="mt-1 w-full rounded-xl border border-white/10 bg-slate-800/50 p-2.5 text-sm text-white focus:border-cyan-400/50 focus:outline-none">
                        <option v-for="opt in diagnosisClassOptions" :key="opt.value" :value="opt.value">{{ opt.label }}</option>
                      </select>
                    </div>
                    <div>
                      <label class="text-xs text-slate-400">风险等级</label>
                      <div class="mt-1 flex items-center gap-2">
                        <span class="text-xs text-slate-500">原结果：{{ agentStore.analysisResult?.riskLevel || '-' }}</span>
                        <span class="text-xs text-slate-600">→</span>
                      </div>
                      <select v-model="overrideRiskLevel" class="mt-1 w-full rounded-xl border border-white/10 bg-slate-800/50 p-2.5 text-sm text-white focus:border-cyan-400/50 focus:outline-none">
                        <option v-for="opt in riskLevelOptions" :key="opt.value" :value="opt.value">{{ opt.label }}</option>
                      </select>
                    </div>
                  </div>
                  <div>
                    <label class="text-xs text-slate-400">纠正说明</label>
                    <textarea v-model="overrideNotes" rows="2" class="mt-1 w-full rounded-xl border border-white/10 bg-slate-800/50 p-3 text-sm text-white placeholder-slate-500 focus:border-cyan-400/50 focus:outline-none" placeholder="请说明纠正原因（如：心电图显示室性早搏，非正常心律）" />
                  </div>
                </div>

                <!-- 建议部分 -->
                <div class="mb-5 rounded-xl border border-white/10 bg-white/5 p-4 space-y-3">
                  <h4 class="text-sm font-medium text-white">医嘱建议</h4>
                  <div class="grid gap-3 sm:grid-cols-2">
                    <div>
                      <label class="text-xs text-slate-400">建议类型</label>
                      <select v-model="draftAdviceType" class="mt-1 w-full rounded-xl border border-white/10 bg-slate-800/50 p-2.5 text-sm text-white focus:border-cyan-400/50 focus:outline-none">
                        <option value="MEDICATION">药物咨询</option>
                        <option value="RETEST">复测</option>
                        <option value="CONSULTATION">就诊</option>
                        <option value="LIFESTYLE">生活方式</option>
                      </select>
                    </div>
                    <div>
                      <label class="text-xs text-slate-400">优先级</label>
                      <select v-model="draftAdvicePriority" class="mt-1 w-full rounded-xl border border-white/10 bg-slate-800/50 p-2.5 text-sm text-white focus:border-cyan-400/50 focus:outline-none">
                        <option value="HIGH">高</option>
                        <option value="MEDIUM">中</option>
                        <option value="LOW">低</option>
                      </select>
                    </div>
                  </div>
                  <div>
                    <label class="text-xs text-slate-400">建议内容</label>
                    <textarea v-model="draftAdviceContent" rows="4" class="mt-1 w-full rounded-xl border border-white/10 bg-slate-800/50 p-3 text-sm text-white placeholder-slate-500 focus:border-cyan-400/50 focus:outline-none" placeholder="请输入医嘱建议内容..." />
                  </div>
                </div>

                <!-- 随访部分 -->
                <div class="mb-5 rounded-xl border border-white/10 bg-white/5 p-4 space-y-3">
                  <h4 class="text-sm font-medium text-white">随访计划</h4>
                  <div class="grid gap-3 sm:grid-cols-2">
                    <div>
                      <label class="text-xs text-slate-400">随访标题</label>
                      <input v-model="draftFollowupTitle" class="mt-1 w-full rounded-xl border border-white/10 bg-slate-800/50 p-2.5 text-sm text-white placeholder-slate-500 focus:border-cyan-400/50 focus:outline-none" placeholder="随访标题" />
                    </div>
                    <div>
                      <label class="text-xs text-slate-400">计划日期</label>
                      <input v-model="draftFollowupDate" type="datetime-local" class="mt-1 w-full rounded-xl border border-white/10 bg-slate-800/50 p-2.5 text-sm text-white focus:border-cyan-400/50 focus:outline-none" />
                    </div>
                  </div>
                  <div>
                    <label class="text-xs text-slate-400">随访说明</label>
                    <textarea v-model="draftFollowupDescription" rows="3" class="mt-1 w-full rounded-xl border border-white/10 bg-slate-800/50 p-3 text-sm text-white placeholder-slate-500 focus:border-cyan-400/50 focus:outline-none" placeholder="请输入随访说明..." />
                  </div>
                </div>

                <!-- 提交按钮 -->
                <div class="flex items-center gap-3">
                  <button
                    @click="submitDrafts"
                    :disabled="draftSubmitting"
                    class="flex items-center gap-2 rounded-xl bg-gradient-to-r from-cyan-500 to-blue-500 px-6 py-3 text-sm font-semibold text-white shadow-lg shadow-cyan-500/25 hover:shadow-cyan-500/40 transition disabled:opacity-50 disabled:cursor-not-allowed"
                  >
                    <Loader2 v-if="draftSubmitting" class="h-4 w-4 animate-spin" />
                    <CheckCircle v-else class="h-4 w-4" />
                    {{ draftSubmitting ? '提交中...' : '确认提交' }}
                  </button>
                  <span class="text-xs text-slate-500">提交后将写入数据库，可在建议管理/随访计划页面查看</span>
                </div>
              </div>
            </div>

            <!-- 已提交提示 -->
            <div v-if="draftSubmitted" class="rounded-2xl border border-emerald-400/30 bg-emerald-400/5 p-6 text-center">
              <CheckCircle class="mx-auto h-10 w-10 text-emerald-400" />
              <h3 class="mt-2 text-lg font-semibold text-emerald-300">已提交</h3>
              <p class="mt-1 text-sm text-slate-400">诊断建议与随访计划已写入数据库</p>
            </div>
          </template>
        </div>

        <!-- 置信度分析 -->
        <div v-if="activeSection === 'confidence'" class="space-y-5">
          <ConfidenceExplain
            :confidence="analyzeResult?.confidence || 0"
            :windows="explainData?.windows || []"
            :sampling-rate="samplingRate"
            :risk-level="(analyzeResult?.riskLevel as 'HIGH' | 'MEDIUM' | 'LOW' | undefined)"
            :loading="loadingExplain"
          />
        </div>
      </section>
    </div>

    <PatientRecordModal v-model:visible="showRecordModal" :patient="currentPatient" @saved="patientStore.loadDiagnosisHistory(patientId)" />
  </main>
</template>
