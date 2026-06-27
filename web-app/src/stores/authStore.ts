import { defineStore } from 'pinia'
import { ref } from 'vue'
import { logout as logoutApi } from '../api/auth'
import { setLoggingOut } from '../utils/request'
import router from '../router'

const DEFAULT_AVATAR_URL = '/default-avatar.svg'

export const useAuthStore = defineStore('auth', () => {
  const token = ref(localStorage.getItem('token') || '')
  const refreshToken = ref(localStorage.getItem('refreshToken') || '')
  const username = ref(localStorage.getItem('username') || '')
  const realName = ref(localStorage.getItem('realName') || '')
  const role = ref(localStorage.getItem('role') || '')
  const avatarUrl = ref(localStorage.getItem('avatarUrl') || DEFAULT_AVATAR_URL)
  const tenantId = ref(localStorage.getItem('tenantId') || '')
  const roles = ref<string[]>(JSON.parse(localStorage.getItem('roles') || '[]'))
  const permissions = ref<string[]>(JSON.parse(localStorage.getItem('permissions') || '[]'))
  const isLoggingOut = ref(false)

  function setAuthData(data: any) {
    token.value = data.token
    refreshToken.value = data.refreshToken || ''
    username.value = data.username
    realName.value = data.realName
    role.value = data.role
    avatarUrl.value = data.avatarUrl || DEFAULT_AVATAR_URL
    tenantId.value = data.tenantId
    roles.value = Array.isArray(data.roles) ? data.roles : (data.role ? [data.role] : [])
    permissions.value = Array.isArray(data.permissions) ? data.permissions : []

    localStorage.setItem('token', data.token)
    localStorage.setItem('refreshToken', refreshToken.value)
    localStorage.setItem('username', data.username)
    localStorage.setItem('realName', data.realName)
    localStorage.setItem('role', data.role)
    localStorage.setItem('avatarUrl', avatarUrl.value)
    localStorage.setItem('tenantId', data.tenantId)
    localStorage.setItem('roles', JSON.stringify(roles.value))
    localStorage.setItem('permissions', JSON.stringify(permissions.value))
  }

  function setProfileData(data: any) {
    realName.value = data.realName
    avatarUrl.value = data.avatarUrl || DEFAULT_AVATAR_URL
    tenantId.value = data.tenantId
    roles.value = Array.isArray(data.roles) ? data.roles : roles.value
    permissions.value = Array.isArray(data.permissions) ? data.permissions : permissions.value
    role.value = roles.value.includes('ADMIN') ? 'ADMIN' : (roles.value[0] || role.value)

    localStorage.setItem('realName', realName.value)
    localStorage.setItem('avatarUrl', avatarUrl.value || DEFAULT_AVATAR_URL)
    localStorage.setItem('tenantId', tenantId.value || '')
    localStorage.setItem('role', role.value || '')
    localStorage.setItem('roles', JSON.stringify(roles.value))
    localStorage.setItem('permissions', JSON.stringify(permissions.value))
  }

  function hasRole(roleKey: string) {
    return roles.value.includes(roleKey)
  }

  function hasPermission(permissionCode: string) {
    return permissions.value.includes(permissionCode)
  }

  async function logout() {
    // 防止重复调用
    if (isLoggingOut.value) return
    
    isLoggingOut.value = true
    setLoggingOut(true)
    
    try {
      // 调用后端 logout 接口
      await logoutApi()
    } catch (error) {
      console.error('Logout API error:', error)
    } finally {
      // 无论后端是否成功，都清除本地状态
      token.value = ''
      refreshToken.value = ''
      username.value = ''
      realName.value = ''
      role.value = ''
      avatarUrl.value = DEFAULT_AVATAR_URL
      tenantId.value = ''
      roles.value = []
      permissions.value = []
      localStorage.clear()
      
      isLoggingOut.value = false
      setLoggingOut(false)
      
      // 如果当前不在登录页面，跳转到登录页
      if (router.currentRoute.value.path !== '/login') {
        router.push('/login')
      }
    }
  }

  return {
    token,
    refreshToken,
    username,
    realName,
    role,
    avatarUrl,
    tenantId,
    roles,
    permissions,
    isLoggingOut,
    setAuthData,
    setProfileData,
    hasRole,
    hasPermission,
    logout
  }
})

