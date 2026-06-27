import { defineStore } from 'pinia'
import { ref } from 'vue'
import { analyzeEcg, getCaseSignal, getEcgHistory } from '../api/ecg'
import { usePatientStore } from './patientStore'
import { message } from '../utils/message'
import { parseMitbihRecordGroup, type ParseWindowOptions } from '../utils/mitbihRecordParser'

export type AnalyzeResponse = {
  requestId: string;
  predictedClass: string;
  predictedLabel: string;
  confidence: number;
  rejected: boolean;
  riskLevel: string;
  latencyMs: number;
  modelVersion: string;
  timestamp: string;
};

export type BatchAnalyzeRow = {
  fileName: string;
  patientId: string;
  status: 'SUCCESS' | 'FAILED';
  result: AnalyzeResponse | null;
  error: string;
};

export type CompareResult = {
  title: string;
  requestId: string;
  samplingRate: number;
  signal: number[];
  result: AnalyzeResponse | null;
  error: string;
};

type HistorySnapshot = {
  requestId: string;
  patientId: string;
  signal: number[];
  result: AnalyzeResponse;
  createdAt: string;
  source: string;
  fileName?: string;
};

type RecordGroupInput = {
  recordName: string;
  files: File[];
}

export const useEcgStore = defineStore('ecg', () => {
  const signalData = ref<number[]>([])
  const samplingRate = ref(250)
  const recordName = ref('')
  const annotationBeats = ref<Array<{ sample: number; symbol: string }>>([])
  const signalSource = ref<'UPLOAD' | ''>('')
  const sourceRequestId = ref('')
  const deviceId = ref('EDGE-SIM-001')

  // Internal matrix strictly used for analyze payload [L,2].
  const analysisSignal = ref<number[][]>([])

  const loadingData = ref(false)
  const patientId = ref('')
  const analyzeLoading = ref(false)
  const errorMessage = ref('')
  const analyzeResult = ref<AnalyzeResponse | null>(null)

  const batchLoading = ref(false)
  const batchResults = ref<BatchAnalyzeRow[]>([])
  const compareLoading = ref(false)
  const compareResults = ref<CompareResult[]>([])
  const demoRunning = ref(false)

  const historyStorageKey = 'fhg.ecg.history.snapshots'

  function resetState() {
    signalData.value = []
    samplingRate.value = 250
    recordName.value = ''
    annotationBeats.value = []
    signalSource.value = ''
    sourceRequestId.value = ''
    deviceId.value = 'EDGE-SIM-001'
    analysisSignal.value = []
    loadingData.value = false
    patientId.value = ''
    analyzeLoading.value = false
    errorMessage.value = ''
    analyzeResult.value = null
    batchLoading.value = false
    batchResults.value = []
    compareLoading.value = false
    compareResults.value = []
    demoRunning.value = false
  }

  function toDisplaySignal(matrix: number[][]) {
    return matrix.map((row) => row[0])
  }

  function validateSignalForAnalyze() {
    if (!patientId.value || !patientId.value.trim()) {
      throw new Error('请先填写患者编号，再执行 AI 推理')
    }
    if (signalSource.value !== 'UPLOAD') {
      throw new Error('请先上传 .dat 文件')
    }
    validateMatrix(analysisSignal.value)
  }

  function validateMatrix(matrix: number[][]) {
    if (!Array.isArray(matrix) || matrix.length < 64) {
      throw new Error('分析数据无效，记录采样点不足（<64）')
    }
    if (matrix.some((row) => !Array.isArray(row) || row.length !== 2 || row.some((v) => !Number.isFinite(v)))) {
      throw new Error('上传数据格式错误：必须可解析为 [L,2] 数值序列')
    }
  }

  function buildPayload(matrix: number[][], targetPatientId: string, requestId?: string, source = 'WEB_UPLOAD') {
    const fs = samplingRate.value || 250

    return {
      requestId: requestId || (typeof crypto !== 'undefined' && crypto.randomUUID ? crypto.randomUUID() : Date.now().toString(36) + Math.random().toString(36).slice(2)),
      patientId: targetPatientId,
      samplingRate: fs,
      signal: matrix,
      metadata: {
        source,
        uploadTime: new Date().toISOString()
      }
    }
  }

  function setDeviceId(next: string) {
    const trimmed = (next || '').trim()
    deviceId.value = trimmed || 'EDGE-SIM-001'
  }

  function saveHistorySnapshot(snapshot: HistorySnapshot) {
    try {
      const raw = localStorage.getItem(historyStorageKey)
      const list: HistorySnapshot[] = raw ? JSON.parse(raw) : []
      const filtered = list.filter(item => item.requestId !== snapshot.requestId)
      filtered.unshift(snapshot)
      localStorage.setItem(historyStorageKey, JSON.stringify(filtered.slice(0, 60)))
    } catch (_error) {
      return
    }
  }

  function getHistorySnapshots() {
    try {
      const raw = localStorage.getItem(historyStorageKey)
      const list: HistorySnapshot[] = raw ? JSON.parse(raw) : []
      return Array.isArray(list) ? list : []
    } catch (_error) {
      return []
    }
  }

  async function uploadRecordGroup(files: File[], options: ParseWindowOptions = {}) {
    loadingData.value = true
    errorMessage.value = ''
    try {
      const parsed = await parseMitbihRecordGroup(files, options)
      validateMatrix(parsed.signal)
      analysisSignal.value = parsed.signal
      signalData.value = toDisplaySignal(parsed.signal)
      samplingRate.value = parsed.samplingRate
      recordName.value = parsed.recordName
      annotationBeats.value = parsed.annotations || []
      signalSource.value = 'UPLOAD'
      sourceRequestId.value = ''
      message.success(`记录加载成功：${parsed.recordName}（${parsed.signal.length} 点, ${parsed.samplingRate}Hz）`)
    } catch (error: any) {
      errorMessage.value = error.message || '记录文件解析失败'
      message.error(errorMessage.value)
      analysisSignal.value = []
      signalData.value = []
      recordName.value = ''
      annotationBeats.value = []
      signalSource.value = ''
    } finally {
      loadingData.value = false
    }
  }

  async function analyze() {
    try {
      validateSignalForAnalyze()
    } catch (error: any) {
      errorMessage.value = error.message || '请先上传有效数据'
      return
    }

    analyzeLoading.value = true
    errorMessage.value = ''
    analyzeResult.value = null
    try {
      const payload = buildPayload(analysisSignal.value, patientId.value, sourceRequestId.value || undefined)
      const result: any = await analyzeEcg(payload)
      analyzeResult.value = result

      saveHistorySnapshot({
        requestId: result.requestId,
        patientId: patientId.value,
        signal: [...signalData.value],
        result,
        createdAt: new Date().toISOString(),
        source: 'uploaded-record-group-analysis'
      })

      const patientStore = usePatientStore()
      if (patientStore.currentPatient?.patientId) {
        await patientStore.loadDiagnosisHistory(patientId.value)
      }
    } catch (error: any) {
      errorMessage.value = error.message || '请求失败，请检查服务是否启动'
    } finally {
      analyzeLoading.value = false
    }
  }

  async function analyzeBatchRecordGroups(groups: RecordGroupInput[], options: ParseWindowOptions = {}) {
    if (!groups || groups.length === 0) {
      errorMessage.value = '请先选择至少一组记录文件'
      return
    }

    batchLoading.value = true
    errorMessage.value = ''
    batchResults.value = []

    const rows: BatchAnalyzeRow[] = []
    for (let i = 0; i < groups.length; i++) {
      const group = groups[i]
      const rowPatientId = `${patientId.value || 'P'}-B${String(i + 1).padStart(2, '0')}`
      try {
        const parsed = await parseMitbihRecordGroup(group.files, options)
        validateMatrix(parsed.signal)

        const payload = buildPayload(parsed.signal, rowPatientId, undefined, 'upload-file-only')
        payload.samplingRate = parsed.samplingRate

        const result: any = await analyzeEcg(payload)

        rows.push({
          fileName: group.recordName,
          patientId: rowPatientId,
          status: 'SUCCESS',
          result,
          error: ''
        })
      } catch (error: any) {
        rows.push({
          fileName: group.recordName,
          patientId: rowPatientId,
          status: 'FAILED',
          result: null,
          error: error.message || '批量分析失败'
        })
      }
    }

    batchResults.value = rows
    batchLoading.value = false
  }

  async function loadSignalByRequestId(requestId: string) {
    if (!requestId) return
    loadingData.value = true
    errorMessage.value = ''
    try {
      const res: any = await getCaseSignal(requestId)
      const lead0 = Array.isArray(res?.signal) ? res.signal.map((v: any) => Number(v)).filter((v: number) => Number.isFinite(v)) : []
      if (lead0.length < 64) {
        throw new Error('历史信号不足，无法展示')
      }
      const matrix = lead0.map((v: number) => [v, v])
      analysisSignal.value = matrix
      signalData.value = lead0
      samplingRate.value = Number(res?.samplingRate) > 0 ? Number(res.samplingRate) : 250
      recordName.value = requestId
      annotationBeats.value = []
      signalSource.value = 'UPLOAD'
      sourceRequestId.value = requestId
      message.success(`已加载历史案例 ${requestId}`)
    } catch (error: any) {
      errorMessage.value = error.message || '历史信号加载失败'
      message.error(errorMessage.value)
    } finally {
      loadingData.value = false
    }
  }

  async function runCompareDemo() {
    compareLoading.value = true
    compareResults.value = []
    errorMessage.value = ''

    try {
      const history: any = await getEcgHistory()
      const list = Array.isArray(history) ? history.slice(0, 8) : []
      if (list.length === 0) {
        throw new Error('暂无可用历史分析结果')
      }

      const high = list.find((x: any) => x.riskLevel === 'HIGH')
      const other = list.find((x: any) => x.requestId !== high?.requestId) || list[0]
      const targets = [high, other].filter(Boolean).slice(0, 2)

      const output: CompareResult[] = []
      for (const item of targets as any[]) {
        try {
          const signalRes: any = await getCaseSignal(item.requestId)
          const sig = Array.isArray(signalRes?.signal)
            ? signalRes.signal.map((v: any) => Number(v)).filter((v: number) => Number.isFinite(v))
            : []
          output.push({
            title: `${item.patientId || 'Unknown'} / ${item.riskLevel || 'NA'}`,
            requestId: item.requestId,
            samplingRate: Number(signalRes?.samplingRate) > 0 ? Number(signalRes.samplingRate) : 250,
            signal: sig,
            result: {
              requestId: item.requestId,
              predictedClass: item.predictedClass,
              predictedLabel: item.predictedLabel,
              confidence: Number(item.confidence || 0),
              rejected: Boolean(item.rejected),
              riskLevel: item.riskLevel,
              latencyMs: Number(item.latencyMs || 0),
              modelVersion: item.modelVersion || '',
              timestamp: item.createdAt || new Date().toISOString()
            },
            error: ''
          })
        } catch (error: any) {
          output.push({
            title: item?.patientId || 'Case',
            requestId: item?.requestId || '',
            samplingRate: 250,
            signal: [],
            result: null,
            error: error.message || '加载失败'
          })
        }
      }

      compareResults.value = output
    } catch (error: any) {
      errorMessage.value = error.message || '对比数据加载失败'
      message.error(errorMessage.value)
    } finally {
      compareLoading.value = false
    }
  }

  async function runDemo() {
    await runCompareDemo()
  }

  async function uploadCsv(_file: File) {
    errorMessage.value = '请上传 .dat 文件'
    message.error(errorMessage.value)
  }

  async function analyzeBatch(_files: File[]) {
    errorMessage.value = '请使用 .dat 批量上传入口'
    message.error(errorMessage.value)
  }

  return {
    signalData,
    samplingRate,
    analysisSignal,
    recordName,
    annotationBeats,
    signalSource,
    sourceRequestId,
    deviceId,
    loadingData,
    patientId,
    analyzeLoading,
    errorMessage,
    analyzeResult,
    batchLoading,
    batchResults,
    compareLoading,
    compareResults,
    demoRunning,
    loadSignalByRequestId,
    analyzeBatchRecordGroups,
    uploadRecordGroup,
    setDeviceId,
    loadMortisSignal: () => Promise.resolve(),
    loadSample: () => Promise.resolve(),
    loadMockData: () => Promise.resolve(),
    getHistorySnapshots,
    analyze,
    analyzeBatch,
    uploadCsv,
    runDemo,
    runCompareDemo,
    resetState
  }
})
