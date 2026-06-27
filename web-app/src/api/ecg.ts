import request from '../utils/request';

export const analyzeEcg = (data: any) => {
  return request.post('/api/cases/analyses', data);
};

export interface HistoryFilterParams {
  limit?: number;
  offset?: number;
  patientId?: string;
  deviceId?: string;
  predictedClass?: string;
  riskLevel?: string;
}

export const getEcgHistory = (params?: HistoryFilterParams) => {
  return request.get('/api/cases/history', { params });
};

export const getCaseAlerts = (limit = 12) => {
  return request.get('/api/cases/alerts', { params: { limit } });
};

export const getCaseTrends = (patientId: string, limit = 60) => {
  return request.get(`/api/cases/trends/${patientId}`, { params: { limit } });
};

export const getClusterStats = (limit = 300) => {
  return request.get('/api/cases/clusters', { params: { limit } });
};

export const getModelStats = (limit = 300) => {
  return request.get('/api/cases/models/stats', { params: { limit } });
};

export const getCaseSignal = (requestId: string) => {
  return request.get(`/api/cases/${requestId}/signal`);
};

export const getCaseExplain = (requestId: string) => {
  return request.get(`/api/cases/${requestId}/explain`);
};

export const getCaseReview = (requestId: string) => {
  return request.get(`/api/reviews/${requestId}`);
};

export const saveCaseReview = (requestId: string, payload: any) => {
  return request.post(`/api/reviews/${requestId}`, payload);
};

export const getBatchReviewStatus = (requestIds: string[]) => {
  return request.get('/api/reviews/batch', { params: { requestIds: requestIds.join(',') } });
};

export const updateFinalDiagnosis = (requestId: string, data: {
  finalClass?: string;
  finalLabel?: string;
  finalRiskLevel?: string;
  doctorComment?: string;
}) => {
  return request.put(`/api/cases/${requestId}/final-diagnosis`, data);
};
