import axios, { AxiosError, AxiosInstance, AxiosResponse, InternalAxiosRequestConfig } from 'axios'
import router from '../router'
import { useAuthStore } from '../stores/authStore'
import { message } from './message'

const PUBLIC_AUTH_PATHS = ['/api/auth/login', '/api/auth/register', '/api/auth/refresh', '/api/auth/public/tenants', '/api/auth/avatars/', '/api/auth/logout']

function isPublicAuthPath(url?: string) {
  if (!url) return false
  return PUBLIC_AUTH_PATHS.some((path) => url.startsWith(path))
}

// 防止重复处理认证错误
let isRedirecting = false
let isLoggingOut = false

const request: AxiosInstance = axios.create({
  timeout: 60000
})

request.interceptors.request.use(
  (config: InternalAxiosRequestConfig) => {
    const token = localStorage.getItem('token')
    const url = config.url || ''
    if (token && config.headers && !isPublicAuthPath(url)) {
      config.headers.Authorization = `Bearer ${token}`
    }
    return config
  },
  (error: AxiosError) => Promise.reject(error)
)

async function refreshAuthToken() {
  const refreshToken = localStorage.getItem('refreshToken')
  if (!refreshToken) return null

  try {
    const response = await axios.post('/api/auth/refresh', { refreshToken })
    const data = response.data as any
    const authStore = useAuthStore()
    authStore.setAuthData(data)
    return data
  } catch (refreshError) {
    console.warn('Token刷新失败，请重新登录')
    return null
  }
}

request.interceptors.response.use(
  (response: AxiosResponse) => {
    const data = response.data
    // Auto-unwrap ApiResult envelope from case-service: {code, message, data}
    if (data && typeof data === 'object' && 'code' in data && 'message' in data && 'data' in data) {
      if (data.code === 0 || data.code === 200) {
        return data.data
      }
      return Promise.reject(new Error(data.message || '请求失败'))
    }
    return data
  },
  async (error: AxiosError) => {
    if (error.response) {
      const status = error.response.status
      const url = (error.config?.url || '') as string
      const isAuthRoute = router.currentRoute.value.path === '/login' || router.currentRoute.value.path === '/register'
      const hasToken = !!localStorage.getItem('token')
      const originalRequest: any = error.config

      // 如果已经在跳转中或登出中，直接拒绝请求
      if (isRedirecting || isLoggingOut) {
        return Promise.reject(new Error('登录已过期，请重新登录'))
      }

      if ((status === 401 || status === 403) && !isPublicAuthPath(url) && !isAuthRoute) {
        if (!originalRequest._retry && hasToken) {
          originalRequest._retry = true
          const refreshed = await refreshAuthToken()
          if (refreshed) {
            originalRequest.headers = originalRequest.headers || {}
            originalRequest.headers.Authorization = `Bearer ${refreshed.token}`
            return request(originalRequest)
          }
        }

        // 设置跳转标志，防止重复处理
        isRedirecting = true
        localStorage.clear()
        message.warning('登录已过期，请重新登录')
        router.push('/login').finally(() => {
          // 跳转完成后重置标志
          setTimeout(() => {
            isRedirecting = false
          }, 1000)
        })
      }

      const data: any = error.response.data
      const message = data?.message || error.message || '请求失败'
      return Promise.reject(new Error(message))
    }
    return Promise.reject(new Error('网络连接异常，请检查服务是否已启动'))
  }
)

// 导出登出状态控制函数
export function setLoggingOut(value: boolean) {
  isLoggingOut = value
}

export default request
