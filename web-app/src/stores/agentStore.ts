import { defineStore } from 'pinia'
import { ref, computed } from 'vue'
import {
  startDiagnosis,
  streamDiagnosis,
  submitHumanReview,
  getDiagnosisSession,
  getPatientMemory,
  findSimilarCases,
  type DiagnosisRequest,
  type DiagnosisResponse,
  type SSEEvent,
  type ReviewDecision,
  type SimilarCase,
} from '../api/agent'

// #region debug-point instrumentation
const DEBUG_SERVER_URL = 'http://127.0.0.1:7777/event'
const DEBUG_SESSION_ID = 'agent-fetch-failed'
function debugLog(hypothesisId: string, location: string, msg: string, data?: any) {
  fetch(DEBUG_SERVER_URL, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ sessionId: DEBUG_SESSION_ID, runId: 'pre', hypothesisId, location, msg: `[DEBUG] ${msg}`, data, ts: Date.now() }),
  }).catch(() => {})
}
// #endregion
import { message } from '../utils/message'

export type AgentStep = 'triage' | 'analysis' | 'reflection' | 'debate' | 'explanation' | 'review' | 'followup' | 'completed' | 'error'
export type AgentStatus = 'PENDING' | 'RUNNING' | 'WAITING_HUMAN' | 'COMPLETED' | 'FAILED'

export interface AgentStepState {
  step: AgentStep
  status: AgentStatus
  data: any
  timestamp: string
}

const STEP_LABELS: Record<string, string> = {
  triage: '分诊评估',
  analysis: 'AI推理',
  reflection: '自我反思',
  debate: '多Agent辩论',
  explanation: '诊断解释',
  review: '审核决策',
  followup: '随访规划',
  completed: '诊断完成',
  error: '诊断异常',
}

const STEP_ICONS: Record<string, string> = {
  triage: '🏥',
  analysis: '🧠',
  reflection: '🔍',
  debate: '⚖️',
  explanation: '📋',
  review: '👨‍⚕️',
  followup: '📅',
  completed: '✅',
  error: '❌',
}

export const useAgentStore = defineStore('agent', () => {
  const sessionId = ref('')
  const requestId = ref('')
  const patientId = ref('')
  const currentStep = ref<AgentStep>('triage')
  const status = ref<AgentStatus>('PENDING')
  const loading = ref(false)
  const streaming = ref(false)
  const error = ref('')

  const stepTimeline = ref<AgentStepState[]>([])

  const triageResult = ref<any>(null)
  const analysisResult = ref<any>(null)
  const debateResult = ref<any>(null)
  const reflectionResult = ref<any>(null)
  const explanationResult = ref<any>(null)
  const reviewDecision = ref<any>(null)
  const followupPlan = ref<any>(null)

  const patientMemory = ref<any[]>([])
  const similarCases = ref<SimilarCase[]>([])

  const abortController = ref<AbortController | null>(null)

  const isWaitingHuman = computed(() => status.value === 'WAITING_HUMAN')
  const isCompleted = computed(() => status.value === 'COMPLETED')
  const isFailed = computed(() => status.value === 'FAILED' || currentStep.value === 'error')

  const currentStepLabel = computed(() => STEP_LABELS[currentStep.value] || currentStep.value)
  const currentStepIcon = computed(() => STEP_ICONS[currentStep.value] || '⏳')

  const stepProgress = computed(() => {
    const steps: AgentStep[] = ['triage', 'analysis', 'reflection', 'debate', 'explanation', 'review', 'followup']
    const idx = steps.indexOf(currentStep.value)
    if (currentStep.value === 'completed') return 100
    if (currentStep.value === 'error') return 0
    return Math.round(((idx + 0.5) / steps.length) * 100)
  })

  function addStepEvent(event: SSEEvent) {
    const stepState: AgentStepState = {
      step: event.step as AgentStep,
      status: event.status as AgentStatus,
      data: event.data,
      timestamp: event.timestamp,
    }
    stepTimeline.value.push(stepState)

    currentStep.value = event.step as AgentStep
    status.value = event.status as AgentStatus

    if (event.step === 'triage' && event.data) {
      triageResult.value = event.data
    } else if (event.step === 'analysis' && event.data) {
      debugLog('D', 'agentStore:addStepEvent:analysis', '收到 analysis SSE 事件', { data: event.data })
      analysisResult.value = event.data
    } else if (event.step === 'reflection' && event.data) {
      reflectionResult.value = event.data
    } else if (event.step === 'debate' && event.data) {
      debateResult.value = event.data
    } else if (event.step === 'explanation' && event.data) {
      explanationResult.value = event.data
    } else if (event.step === 'review' && event.data) {
      reviewDecision.value = event.data
    } else if (event.step === 'followup' && event.data) {
      debugLog('D', 'agentStore:addStepEvent:followup', '收到 followup SSE 事件', { data: event.data })
      followupPlan.value = event.data
    }

    if (event.error) {
      error.value = event.error
    }
  }

  async function startStreamingDiagnosis(request: DiagnosisRequest) {
    resetState()
    loading.value = true
    streaming.value = true
    requestId.value = request.requestId
    patientId.value = request.patientId
    status.value = 'RUNNING'

    try {
      const controller = await streamDiagnosis(
        request,
        (event) => {
          sessionId.value = event.sessionId
          addStepEvent(event)
        },
        (err) => {
          error.value = err.message
          status.value = 'FAILED'
          streaming.value = false
          loading.value = false
          message.error(`Agent诊断失败: ${err.message}`)
        },
        () => {
          streaming.value = false
          loading.value = false
          if (status.value !== 'FAILED' && status.value !== 'WAITING_HUMAN') {
            status.value = 'COMPLETED'
          }
        }
      )
      abortController.value = controller
    } catch (err: any) {
      error.value = err.message
      status.value = 'FAILED'
      streaming.value = false
      loading.value = false
      message.error(`启动Agent诊断失败: ${err.message}`)
    }
  }

  async function startSyncDiagnosis(request: DiagnosisRequest) {
    resetState()
    loading.value = true
    requestId.value = request.requestId
    patientId.value = request.patientId
    status.value = 'RUNNING'

    try {
      const response = await startDiagnosis(request)
      sessionId.value = response.sessionId
      currentStep.value = response.currentStep as AgentStep
      status.value = response.status as AgentStatus
      triageResult.value = response.triageResult
      analysisResult.value = response.analysisResult
      debateResult.value = response.debateResult
      reflectionResult.value = response.reflectionResult
      explanationResult.value = response.explanationResult
      reviewDecision.value = response.reviewDecision
      followupPlan.value = response.followupPlan

      if (response.stepHistory) {
        stepTimeline.value = response.stepHistory.map((s) => ({
          step: s.step as AgentStep,
          status: s.status as AgentStatus,
          data: s.outputData,
          timestamp: s.startedAt,
        }))
      }
    } catch (err: any) {
      error.value = err.message
      status.value = 'FAILED'
      message.error(`Agent诊断失败: ${err.message}`)
    } finally {
      loading.value = false
    }
  }

  async function submitReview(decision: ReviewDecision) {
    if (!sessionId.value) return
    loading.value = true
    try {
      const response = await submitHumanReview(sessionId.value, decision)
      reviewDecision.value = response.reviewDecision
      status.value = response.status as AgentStatus
      currentStep.value = response.currentStep as AgentStep
      followupPlan.value = response.followupPlan
      message.success('审核已提交')
    } catch (err: any) {
      message.error(`审核提交失败: ${err.message}`)
    } finally {
      loading.value = false
    }
  }

  async function loadPatientMemory(pid: string, limit = 20) {
    try {
      const data = await getPatientMemory(pid, limit)
      patientMemory.value = data.history || []
    } catch (err: any) {
      console.warn('加载患者记忆失败:', err.message)
    }
  }

  async function searchSimilarCases(pid: string, query: string, k = 5) {
    try {
      const data = await findSimilarCases(pid, query, k)
      similarCases.value = data.similarCases || []
    } catch (err: any) {
      console.warn('搜索相似病例失败:', err.message)
    }
  }

  function cancelStream() {
    abortController.value?.abort()
    streaming.value = false
    loading.value = false
  }

  function resetState() {
    sessionId.value = ''
    requestId.value = ''
    patientId.value = ''
    currentStep.value = 'triage'
    status.value = 'PENDING'
    loading.value = false
    streaming.value = false
    error.value = ''
    stepTimeline.value = []
    triageResult.value = null
    analysisResult.value = null
    debateResult.value = null
    reflectionResult.value = null
    explanationResult.value = null
    reviewDecision.value = null
    followupPlan.value = null
    patientMemory.value = []
    similarCases.value = []
    abortController.value?.abort()
    abortController.value = null
  }

  return {
    sessionId,
    requestId,
    patientId,
    currentStep,
    currentStepLabel,
    currentStepIcon,
    status,
    loading,
    streaming,
    error,
    stepTimeline,
    stepProgress,
    triageResult,
    analysisResult,
    debateResult,
    reflectionResult,
    explanationResult,
    reviewDecision,
    followupPlan,
    patientMemory,
    similarCases,
    isWaitingHuman,
    isCompleted,
    isFailed,
    startStreamingDiagnosis,
    startSyncDiagnosis,
    submitReview,
    loadPatientMemory,
    searchSimilarCases,
    cancelStream,
    resetState,
  }
})
