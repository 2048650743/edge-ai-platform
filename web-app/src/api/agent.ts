import request from '../utils/request'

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

export interface DiagnosisRequest {
  requestId: string
  patientId: string
  samplingRate: number
  signal: number[][]
  metadata?: Record<string, any>
  existingAnalysis?: Record<string, any>
}

export interface TriageResult {
  urgency: string
  category: string
  reasoning: string
  recommendedActions: string[]
}

export interface AnalysisResult {
  predictedClass: string
  predictedLabel: string
  confidence: number
  rejected: boolean
  riskLevel: string
  latencyMs: number
  modelVersion: string
}

export interface ExplanationResult {
  summary: string
  detailedFindings: string
  knowledgeReferences: string[]
  clinicalSignificance: string
  recommendations: string[]
}

export interface ReviewDecision {
  approved: boolean
  requiresHuman: boolean
  reviewerComment?: string
  overrideRiskLevel?: string
}

export interface FollowupPlan {
  followupType: string
  scheduledDate?: string
  instructions: string[]
  alertConditions: string[]
}

export interface StepRecord {
  step: string
  status: string
  startedAt: string
  completedAt?: string
  inputData?: any
  outputData?: any
  reasoning?: string
  toolCalls?: any[]
  error?: string
}

export interface DebateResult {
  debateOutcome: string
  challengeStrength?: number
  challengeReasoning?: string
  defenseReasoning?: string
}

export interface ReflectionResult {
  passed: boolean
  issues: string[]
  retryCount: number
  feedback?: string
}

export interface DiagnosisResponse {
  sessionId: string
  requestId: string
  patientId: string
  status: string
  currentStep: string
  triageResult?: TriageResult
  analysisResult?: AnalysisResult
  debateResult?: DebateResult
  reflectionResult?: ReflectionResult
  explanationResult?: ExplanationResult
  reviewDecision?: ReviewDecision
  followupPlan?: FollowupPlan
  stepHistory: StepRecord[]
  sagaStatus?: string
}

export interface SSEEvent {
  sessionId: string
  requestId: string
  step: string
  status: string
  data?: any
  error?: string
  timestamp: string
}

export interface PatientMemory {
  patientId: string
  history: any[]
}

export interface SimilarCase {
  content: string
  patientId: string
  sessionId: string
  requestId: string
  predictedClass: string
  riskLevel: string
  finalClass?: string
  finalLabel?: string
  finalRiskLevel?: string
}

export const startDiagnosis = (data: DiagnosisRequest): Promise<DiagnosisResponse> => {
  return request.post('/api/agent/diagnosis', data)
}

export const submitHumanReview = (sessionId: string, decision: ReviewDecision): Promise<DiagnosisResponse> => {
  return request.post(`/api/agent/diagnosis/${sessionId}/review`, decision)
}

export const getDiagnosisSession = (sessionId: string): Promise<DiagnosisResponse> => {
  return request.get(`/api/agent/diagnosis/${sessionId}`)
}

export const getPatientMemory = (patientId: string, limit = 20): Promise<PatientMemory> => {
  return request.get(`/api/agent/memory/${patientId}`, { params: { limit } })
}

export const findSimilarCases = (patientId: string, query: string, k = 5): Promise<{ patientId: string; similarCases: SimilarCase[] }> => {
  return request.get(`/api/agent/memory/${patientId}/similar`, { params: { query, k } })
}

export function createSSEConnection(requestData: DiagnosisRequest): EventSource | null {
  const token = localStorage.getItem('token')
  const baseUrl = (request as any).defaults?.baseURL || ''

  const params = new URLSearchParams({
    requestId: requestData.requestId,
    patientId: requestData.patientId,
    samplingRate: String(requestData.samplingRate),
    signal: JSON.stringify(requestData.signal),
  })

  return null
}

function normalizeFetchError(err: any): Error {
  if (err instanceof Error) {
    const msg = err.message || ''
    if (msg.includes('Failed to fetch') || msg.includes('NetworkError') || msg.includes('net::ERR')) {
      return new Error('无法连接到 Agent 诊断服务，请检查 api-gateway / agent-service 是否已启动')
    }
    return err
  }
  return new Error(String(err))
}

export async function streamDiagnosis(
  requestData: DiagnosisRequest,
  onEvent: (event: SSEEvent) => void,
  onError?: (error: Error) => void,
  onComplete?: () => void
): Promise<AbortController> {
  const controller = new AbortController()
  const token = localStorage.getItem('token')
  const bodyString = JSON.stringify(requestData)
  debugLog('A', 'agent.ts:streamDiagnosis', '即将发起 Agent 流式诊断请求', { url: '/api/agent/diagnosis/stream', bodyBytes: bodyString.length, hasToken: !!token })

  try {
    const response = await fetch('/api/agent/diagnosis/stream', {
      method: 'POST',
      headers: {
        'Content-Type': 'application/json',
        ...(token ? { Authorization: `Bearer ${token}` } : {}),
      },
      body: bodyString,
      signal: controller.signal,
    })
    debugLog('B', 'agent.ts:streamDiagnosis', '收到 HTTP 响应', { status: response.status, statusText: response.statusText, ok: response.ok })

    if (!response.ok) {
      let detail = response.statusText
      try {
        const body = await response.clone().json()
        if (Array.isArray(body?.detail)) {
          detail = body.detail.map((d: any) => d.msg || JSON.stringify(d)).join('; ')
        } else if (body?.detail) {
          detail = JSON.stringify(body.detail)
        } else if (body?.message) {
          detail = body.message
        } else {
          const text = await response.text()
          if (text) detail = text
        }
      } catch {
        try {
          const text = await response.text()
          if (text) detail = text
        } catch {}
      }
      throw new Error(`HTTP ${response.status}: ${detail}`)
    }

    const reader = response.body?.getReader()
    if (!reader) throw new Error('No readable stream')

    const decoder = new TextDecoder()
    let buffer = ''

    const processChunk = async () => {
      while (true) {
        const { done, value } = await reader.read()
        if (done) break

        buffer += decoder.decode(value, { stream: true })
        const lines = buffer.split('\n')
        buffer = lines.pop() || ''

        for (const line of lines) {
          if (line.startsWith('data: ')) {
            try {
              const event: SSEEvent = JSON.parse(line.slice(6))
              onEvent(event)
              if (event.step === 'completed' || event.step === 'error') {
                onComplete?.()
                return
              }
            } catch {
              // skip malformed data
            }
          }
        }
      }
      onComplete?.()
    }

    processChunk().catch((err) => {
      if (err.name !== 'AbortError') {
        debugLog('C', 'agent.ts:streamDiagnosis:processChunk', '流处理异常', { name: err.name, message: err.message })
        onError?.(normalizeFetchError(err))
      }
    })
  } catch (err: any) {
    if (err.name !== 'AbortError') {
      debugLog('C', 'agent.ts:streamDiagnosis', '请求异常', { name: err.name, message: err.message })
      onError?.(normalizeFetchError(err))
    }
  }

  return controller
}

export async function getEvaluationDashboard() {
  return request.get('/api/agent/evaluation/dashboard')
}

export async function getRecentDiagnoses(limit: number = 20) {
  return request.get('/api/agent/evaluation/recent', { params: { limit } })
}

export async function getLatencyTrend(hours: number = 24) {
  return request.get('/api/agent/evaluation/latency', { params: { hours } })
}
