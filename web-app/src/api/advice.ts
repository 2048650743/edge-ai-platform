import request from '../utils/request'

export type AdviceType = 'RETEST' | 'CONSULTATION' | 'MEDICATION' | 'LIFESTYLE'
export type AdvicePriority = 'LOW' | 'MEDIUM' | 'HIGH'
export type AdviceStatus = 'PENDING' | 'ACKNOWLEDGED' | 'COMPLETED' | 'EXPIRED'
export type FeedbackStatus = 'READ' | 'EXECUTED' | 'NOT_EXECUTED'

export interface AdvicePayload {
  patientId: string
  caseId?: string
  type: AdviceType
  content: string
  priority: AdvicePriority
  validUntil?: string
}

export interface AdviceItem {
  id: string
  patientId: string
  caseId?: string
  type: AdviceType
  content: string
  priority: AdvicePriority
  validUntil?: string
  status: AdviceStatus
  createdAt: string
  acknowledgedAt?: string
  completedAt?: string
}

export interface FollowupPayload {
  patientId: string
  title: string
  description?: string
  scheduledAt: string
}

function unwrapResponse<T>(response: any): T {
  if (response && typeof response === 'object' && 'data' in response && 'code' in response) {
    return response.data as T
  }
  return response as T
}

export const createAdvice = (payload: AdvicePayload) =>
  request.post('/api/advice', payload).then((response: any) => unwrapResponse(response))

export const getPatientAdvices = (patientId: string, params?: { page?: number; size?: number }) =>
  request.get(`/api/advice/patient/${encodeURIComponent(patientId)}`, { params }).then((response: any) => unwrapResponse(response))

export const acknowledgeAdvice = (id: string) =>
  request.post(`/api/advice/${encodeURIComponent(id)}/ack`).then((response: any) => unwrapResponse(response))

export const completeAdvice = (id: string) =>
  request.post(`/api/advice/${encodeURIComponent(id)}/complete`).then((response: any) => unwrapResponse(response))

export const cancelAdvice = (id: string) =>
  request.post(`/api/advice/${encodeURIComponent(id)}/cancel`).then((response: any) => unwrapResponse(response))

export const updateAdvice = (id: string, payload: Partial<AdvicePayload>) =>
  request.put(`/api/advice/${encodeURIComponent(id)}`, payload).then((response: any) => unwrapResponse(response))

export const getAdviceById = (id: string) =>
  request.get(`/api/advice/${encodeURIComponent(id)}`).then((response: any) => unwrapResponse(response))

export const submitFeedback = (payload: { adviceId: string; status: FeedbackStatus; reason?: string }) =>
  request.post('/api/feedback', payload).then((response: any) => unwrapResponse(response))

export const getAdviceFeedback = (adviceId: string) =>
  request.get(`/api/feedback/advice/${encodeURIComponent(adviceId)}`).then((response: any) => unwrapResponse(response))

export const getCaseFeedback = (caseId: string) =>
  request.get(`/api/feedback/case/${encodeURIComponent(caseId)}`).then((response: any) => unwrapResponse(response))

export const createFollowup = (payload: FollowupPayload) =>
  request.post('/api/followups', payload).then((response: any) => unwrapResponse(response))

export const getPatientFollowups = (patientId: string, params?: { page?: number; size?: number }) =>
  request.get(`/api/followups/patient/${encodeURIComponent(patientId)}`, { params }).then((response: any) => unwrapResponse(response))

export const updateFollowup = (id: string, payload: FollowupPayload) =>
  request.put(`/api/followups/${encodeURIComponent(id)}`, payload).then((response: any) => unwrapResponse(response))

export const completeFollowup = (id: string) =>
  request.post(`/api/followups/${encodeURIComponent(id)}/complete`).then((response: any) => unwrapResponse(response))

export const cancelFollowup = (id: string) =>
  request.post(`/api/followups/${encodeURIComponent(id)}/cancel`).then((response: any) => unwrapResponse(response))

export const getWorklist = (params?: { status?: string; riskLevel?: string; page?: number; size?: number }) =>
  request.get('/api/worklist', { params }).then((response: any) => unwrapResponse(response))

export const getPatientFeedbackSummary = (patientId: string) =>
  request.get(`/api/worklist/patient/${encodeURIComponent(patientId)}/feedback`).then((response: any) => unwrapResponse(response))

export const getDeviceMetrics = (deviceId: string) =>
  request.get(`/api/worklist/device/${encodeURIComponent(deviceId)}/metrics`).then((response: any) => unwrapResponse(response))

export const batchProcessAdvice = (payload: { adviceIds: string[]; action: 'ACKNOWLEDGE' | 'COMPLETE' }) =>
  request.post('/api/worklist/batch/process', payload).then((response: any) => unwrapResponse(response))
