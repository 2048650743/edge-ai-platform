import request from '../utils/request'

/**
 * 获取患者信息（如果不存在则自动创建）
 */
export const getPatient = (patientId: string) => {
  return request.get(`/api/patients/${patientId}`)
}

/**
 * 更新患者信息（科室始终为心内科）
 */
export const updatePatient = (patientId: string, data: any) => {
  return request.put(`/api/patients/${patientId}`, data)
}

/**
 * 获取患者诊断历史
 */
export const getPatientDiagnosisHistory = (patientId: string) => {
  return request.get(`/api/patients/${patientId}/diagnosis-history`)
}

/**
 * 创建诊断记录
 */
export const createDiagnosisRecord = (patientId: string, data: any) => {
  return request.post(`/api/patients/${patientId}/diagnosis`, data)
}

/**
 * 获取单条诊断记录
 */
export const getDiagnosisRecord = (patientId: string, requestId: string) => {
  return request.get(`/api/patients/${patientId}/diagnosis/${requestId}`)
}

/**
 * 更新医生备注
 */
export const updateDoctorComment = (patientId: string, requestId: string, doctorComment: string, recommendedAction?: string) => {
  return request.put(`/api/patients/${patientId}/diagnosis/${requestId}/comment`, {
    doctorComment,
    recommendedAction
  })
}

/**
 * 患者服务健康检查
 */
export const patientServiceHealth = () => {
  return request.get('/api/patients/health')
}

export const getPatientSelfTests = () => {
  return request.get('/api/agent/self-tests')
}

export const deleteSelfTest = (requestId: string) => {
  return request.delete(`/api/agent/self-tests/${requestId}`)
}
