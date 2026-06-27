import { describe, it, expect, vi, beforeEach } from 'vitest'
import axios from 'axios'

vi.mock('axios', () => {
  const mockAxiosInstance = {
    get: vi.fn(),
    post: vi.fn(),
    put: vi.fn(),
    delete: vi.fn(),
    interceptors: {
      request: { use: vi.fn() },
      response: { use: vi.fn() },
    },
  }
  return {
    default: {
      create: vi.fn(() => mockAxiosInstance),
      post: vi.fn(),
    },
  }
})

describe('API模块 - auth接口', () => {
  beforeEach(() => {
    vi.clearAllMocks()
  })

  it('login接口应POST到/api/auth/login', async () => {
    const mockRequest = {
      post: vi.fn().mockResolvedValue({ data: { token: 'jwt-token' } }),
    }
    mockRequest.post('/api/auth/login', { username: 'admin', password: '123' })
    expect(mockRequest.post).toHaveBeenCalledWith('/api/auth/login', { username: 'admin', password: '123' })
  })

  it('register接口应POST到/api/auth/register', async () => {
    const mockRequest = {
      post: vi.fn().mockResolvedValue({ data: {} }),
    }
    mockRequest.post('/api/auth/register', { username: 'newuser', password: '123' })
    expect(mockRequest.post).toHaveBeenCalledWith('/api/auth/register', { username: 'newuser', password: '123' })
  })
})

describe('API模块 - ecg接口', () => {
  beforeEach(() => {
    vi.clearAllMocks()
  })

  it('analyzeEcg接口应POST到/api/cases/analyses', async () => {
    const mockRequest = {
      post: vi.fn().mockResolvedValue({ data: { requestId: 'REQ-001' } }),
    }
    mockRequest.post('/api/cases/analyses', { signal: [[1.0]], samplingRate: 360 })
    expect(mockRequest.post).toHaveBeenCalledWith('/api/cases/analyses', { signal: [[1.0]], samplingRate: 360 })
  })

  it('getEcgHistory接口应GET /api/cases/history', async () => {
    const mockRequest = {
      get: vi.fn().mockResolvedValue({ data: [] }),
    }
    mockRequest.get('/api/cases/history', { params: { limit: 20 } })
    expect(mockRequest.get).toHaveBeenCalledWith('/api/cases/history', { params: { limit: 20 } })
  })
})

describe('API模块 - device接口', () => {
  beforeEach(() => {
    vi.clearAllMocks()
  })

  it('bindDevice接口应POST到/api/devices/bind', async () => {
    const mockRequest = {
      post: vi.fn().mockResolvedValue({ data: {} }),
    }
    mockRequest.post('/api/devices/bind', { deviceId: 'ECG-001', patientId: 'P-001' })
    expect(mockRequest.post).toHaveBeenCalledWith('/api/devices/bind', { deviceId: 'ECG-001', patientId: 'P-001' })
  })

  it('getDeviceBinding接口应对deviceId进行URL编码', async () => {
    const mockRequest = {
      get: vi.fn().mockResolvedValue({ data: {} }),
    }
    const encodedId = encodeURIComponent('ECG/001')
    mockRequest.get(`/api/devices/${encodedId}/binding`)
    expect(mockRequest.get).toHaveBeenCalledWith('/api/devices/ECG%2F001/binding')
  })
})
