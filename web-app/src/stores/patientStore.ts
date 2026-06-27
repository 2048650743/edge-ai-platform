import { defineStore } from 'pinia'
import { ref } from 'vue'
import * as patientApi from '../api/patient'

// 扩展患者信息模型
export type PatientInfo = {
  patientId: string
  name: string
  age: number
  gender: 'M' | 'F' | 'O'  // Male, Female, Other
  department: string  // 科室 (固定为心内科)
  admitDate: string
  medicalHistory: string[]  // 既往史
  currentCondition: string  // 现病史
  allergies: string[]  // 过敏史
}

export type DiagnosisRecord = {
  requestId: string
  patientId?: string
  timestamp: string
  riskLevel: string
  confidence: number
  predictedClass: string
  predictedLabel: string
  finalClass?: string
  finalLabel?: string
  finalRiskLevel?: string
  rejected: boolean
  doctorComment?: string
  recommendedAction?: string
}

export const usePatientStore = defineStore('patient', () => {
  const currentPatient = ref<PatientInfo | null>(null)
  const diagnosisHistory = ref<DiagnosisRecord[]>([])
  const statisticsCache = ref<{
    totalTests: number
    highRiskCount: number
    mediumRiskCount: number
    normalCount: number
    lastUpdateTime: string
  } | null>(null)
  const loading = ref(false)
  const error = ref<string | null>(null)

  /**
   * 从后端加载患者信息（如果不存在则自动创建）
   */
  async function loadPatient(patientId: string): Promise<PatientInfo | null> {
    try {
      loading.value = true
      error.value = null
      
      const patientData = await patientApi.getPatient(patientId)
      currentPatient.value = patientData
      
      // 加载诊断历史
      await loadDiagnosisHistory(patientId)
      computeStatistics()
      
      return currentPatient.value
    } catch (err: any) {
      error.value = err?.message || '加载患者信息失败'
      console.error('Error loading patient:', err)
      return null
    } finally {
      loading.value = false
    }
  }

  /**
   * 更新患者信息
   */
  async function updatePatientInfo(patient: PatientInfo): Promise<PatientInfo | null> {
    try {
      loading.value = true
      error.value = null
      
      // 科室始终为心内科（后端会强制设置）
      const payload = {
        ...patient,
        department: '心内科'
      }
      
      const patientData = await patientApi.updatePatient(patient.patientId, payload)
      currentPatient.value = patientData
      
      return currentPatient.value
    } catch (err: any) {
      error.value = err?.message || '更新患者信息失败'
      console.error('Error updating patient:', err)
      return null
    } finally {
      loading.value = false
    }
  }

  /**
   * 从后端加载诊断历史
   */
  async function loadDiagnosisHistory(patientId: string): Promise<DiagnosisRecord[]> {
    try {
      const historyList = await patientApi.getPatientDiagnosisHistory(patientId)
      diagnosisHistory.value = Array.isArray(historyList) ? historyList : []
      computeStatistics()
      return diagnosisHistory.value
    } catch (err: any) {
      console.error('Error loading diagnosis history:', err)
      diagnosisHistory.value = []
      return []
    }
  }

  /**
   * 添加诊断记录到后端
   */
  async function addDiagnosisRecord(patientId: string, record: DiagnosisRecord): Promise<DiagnosisRecord | null> {
    try {
      loading.value = true
      error.value = null
      
      const recordData = await patientApi.createDiagnosisRecord(patientId, {
        requestId: record.requestId,
        patientId: record.patientId,
        predictedClass: record.predictedClass,
        predictedLabel: record.predictedLabel,
        confidence: record.confidence,
        riskLevel: record.riskLevel,
        rejected: record.rejected,
        doctorComment: record.doctorComment,
        recommendedAction: record.recommendedAction
      })
      
      // 更新本地列表
      diagnosisHistory.value.unshift(recordData)
      computeStatistics()
      
      return recordData
    } catch (err: any) {
      error.value = err?.message || '添加诊断记录失败'
      console.error('Error adding diagnosis record:', err)
      return null
    } finally {
      loading.value = false
    }
  }

  /**
   * 更新医生备注
   */
  async function updateDoctorComment(requestId: string, comment: string, action?: string): Promise<DiagnosisRecord | null> {
    if (!currentPatient.value) {
      error.value = '患者信息未加载'
      return null
    }
    
    try {
      loading.value = true
      error.value = null
      
      const recordData = await patientApi.updateDoctorComment(currentPatient.value.patientId, requestId, comment, action)
      
      // 更新本地列表中的记录
      const index = diagnosisHistory.value.findIndex(r => r.requestId === requestId)
      if (index >= 0) {
        diagnosisHistory.value[index] = recordData
      }
      
      return recordData
    } catch (err: any) {
      error.value = err?.message || '更新医生备注失败'
      console.error('Error updating doctor comment:', err)
      return null
    } finally {
      loading.value = false
    }
  }

  function computeStatistics() {
    if (!diagnosisHistory.value.length) {
      statisticsCache.value = {
        totalTests: 0,
        highRiskCount: 0,
        mediumRiskCount: 0,
        normalCount: 0,
        lastUpdateTime: new Date().toISOString()
      }
      return
    }
    
    const stats = {
      totalTests: diagnosisHistory.value.length,
      highRiskCount: diagnosisHistory.value.filter(r => r.riskLevel === 'HIGH').length,
      mediumRiskCount: diagnosisHistory.value.filter(r => r.riskLevel === 'MEDIUM').length,
      normalCount: diagnosisHistory.value.filter(r => r.riskLevel === 'LOW').length,
      lastUpdateTime: new Date().toISOString()
    }
    statisticsCache.value = stats
  }

  function getFormattedAge(age: number): string {
    return `${age}岁`
  }

  function getGenderLabel(gender: 'M' | 'F' | 'O'): string {
    const map: Record<string, string> = { M: '男', F: '女', O: '其他' }
    return map[gender] || '未知'
  }

  function getDiagnosisSummary(): string {
    if (!currentPatient.value || !statisticsCache.value) return '暂无数据'
    const { totalTests, highRiskCount } = statisticsCache.value
    if (highRiskCount > 0) {
      return `检查${totalTests}次，发现${highRiskCount}次高风险`
    }
    return `已完成${totalTests}次检查，未发现高风险`
  }

  return {
    currentPatient,
    diagnosisHistory,
    statisticsCache,
    loading,
    error,
    loadPatient,
    updatePatientInfo,
    addDiagnosisRecord,
    loadDiagnosisHistory,
    updateDoctorComment,
    computeStatistics,
    getFormattedAge,
    getGenderLabel,
    getDiagnosisSummary
  }
})
