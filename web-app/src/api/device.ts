import request from '../utils/request'

export interface DeviceBindPayload {
  deviceId: string
  patientId: string
  alias?: string
}

export const bindDevice = (payload: DeviceBindPayload) => {
  return request.post('/api/devices/bind', payload)
}

export const getDeviceBinding = (deviceId: string) => {
  return request.get(`/api/devices/${encodeURIComponent(deviceId)}/binding`)
}

export const getPatientBindings = (patientId: string) => {
  return request.get(`/api/devices/patients/${encodeURIComponent(patientId)}/bindings`)
}

export const getDeviceHistory = (deviceId: string, params?: { limit?: number; offset?: number }) => {
  return request.get(`/api/devices/${encodeURIComponent(deviceId)}/history`, { params })
}

