import { describe, it, expect, beforeEach, vi } from 'vitest'
import { useAuthStore } from '../stores/authStore'
import { createPinia, setActivePinia } from 'pinia'

const DEFAULT_AVATAR_URL = '/default-avatar.svg'

describe('authStore', () => {
  beforeEach(() => {
    setActivePinia(createPinia())
    localStorage.clear()
    vi.restoreAllMocks()
  })

  describe('setAuthData - 设置认证数据', () => {
    it('正常场景：完整认证数据应正确设置所有字段', () => {
      const store = useAuthStore()
      store.setAuthData({
        token: 'jwt-token-123',
        refreshToken: 'refresh-456',
        username: 'admin',
        realName: '系统管理员',
        role: 'ADMIN',
        avatarUrl: 'https://avatar.url/admin.svg',
        tenantId: 'GLOBAL',
        roles: ['ADMIN', 'DOCTOR'],
        permissions: ['AUTH_ROLE_READ', 'AUTH_USER_MANAGE'],
      })

      expect(store.token).toBe('jwt-token-123')
      expect(store.refreshToken).toBe('refresh-456')
      expect(store.username).toBe('admin')
      expect(store.realName).toBe('系统管理员')
      expect(store.role).toBe('ADMIN')
      expect(store.avatarUrl).toBe('https://avatar.url/admin.svg')
      expect(store.tenantId).toBe('GLOBAL')
      expect(store.roles).toEqual(['ADMIN', 'DOCTOR'])
      expect(store.permissions).toEqual(['AUTH_ROLE_READ', 'AUTH_USER_MANAGE'])
    })

    it('边界场景：avatarUrl为null时使用默认值', () => {
      const store = useAuthStore()
      store.setAuthData({
        token: 'jwt-token',
        username: 'user',
        realName: '用户',
        role: 'PATIENT',
        avatarUrl: null,
        tenantId: 'HOSPITAL-001',
        roles: ['PATIENT'],
        permissions: [],
      })

      expect(store.avatarUrl).toBe(DEFAULT_AVATAR_URL)
    })

    it('边界场景：roles为非数组时自动转为数组', () => {
      const store = useAuthStore()
      store.setAuthData({
        token: 'jwt-token',
        username: 'user',
        realName: '用户',
        role: 'DOCTOR',
        avatarUrl: null,
        tenantId: 'HOSPITAL-001',
        roles: 'DOCTOR',
        permissions: [],
      })

      expect(store.roles).toEqual(['DOCTOR'])
    })

    it('边界场景：roles为null时使用role构造数组', () => {
      const store = useAuthStore()
      store.setAuthData({
        token: 'jwt-token',
        username: 'user',
        realName: '用户',
        role: 'DOCTOR',
        avatarUrl: null,
        tenantId: 'HOSPITAL-001',
        roles: null,
        permissions: [],
      })

      expect(store.roles).toEqual(['DOCTOR'])
    })

    it('持久化：认证数据应写入localStorage', () => {
      const store = useAuthStore()
      store.setAuthData({
        token: 'jwt-token',
        username: 'admin',
        realName: '管理员',
        role: 'ADMIN',
        avatarUrl: null,
        tenantId: 'GLOBAL',
        roles: ['ADMIN'],
        permissions: ['AUTH_ROLE_READ'],
      })

      expect(localStorage.getItem('token')).toBe('jwt-token')
      expect(localStorage.getItem('username')).toBe('admin')
      expect(localStorage.getItem('roles')).toBe(JSON.stringify(['ADMIN']))
    })
  })

  describe('hasRole / hasPermission - 权限判断', () => {
    it('正常场景：拥有指定角色时返回true', () => {
      const store = useAuthStore()
      store.setAuthData({
        token: 'jwt-token',
        username: 'admin',
        realName: '管理员',
        role: 'ADMIN',
        avatarUrl: null,
        tenantId: 'GLOBAL',
        roles: ['ADMIN', 'DOCTOR'],
        permissions: ['AUTH_ROLE_READ'],
      })

      expect(store.hasRole('ADMIN')).toBe(true)
      expect(store.hasRole('DOCTOR')).toBe(true)
    })

    it('正常场景：不拥有指定角色时返回false', () => {
      const store = useAuthStore()
      store.setAuthData({
        token: 'jwt-token',
        username: 'doctor',
        realName: '医生',
        role: 'DOCTOR',
        avatarUrl: null,
        tenantId: 'HOSPITAL-001',
        roles: ['DOCTOR'],
        permissions: [],
      })

      expect(store.hasRole('ADMIN')).toBe(false)
    })

    it('正常场景：拥有指定权限时返回true', () => {
      const store = useAuthStore()
      store.setAuthData({
        token: 'jwt-token',
        username: 'admin',
        realName: '管理员',
        role: 'ADMIN',
        avatarUrl: null,
        tenantId: 'GLOBAL',
        roles: ['ADMIN'],
        permissions: ['AUTH_ROLE_READ', 'AUTH_USER_MANAGE'],
      })

      expect(store.hasPermission('AUTH_ROLE_READ')).toBe(true)
    })

    it('边界场景：空权限列表时返回false', () => {
      const store = useAuthStore()
      expect(store.hasPermission('ANY')).toBe(false)
    })
  })

  describe('setProfileData - 更新个人资料', () => {
    it('正常场景：更新realName和avatarUrl', () => {
      const store = useAuthStore()
      store.setAuthData({
        token: 'jwt-token',
        username: 'admin',
        realName: '旧名字',
        role: 'ADMIN',
        avatarUrl: null,
        tenantId: 'GLOBAL',
        roles: ['ADMIN'],
        permissions: [],
      })

      store.setProfileData({
        realName: '新名字',
        avatarUrl: 'https://new-avatar.url',
        tenantId: 'GLOBAL',
        roles: ['ADMIN', 'DOCTOR'],
        permissions: ['AUTH_ROLE_READ'],
      })

      expect(store.realName).toBe('新名字')
      expect(store.avatarUrl).toBe('https://new-avatar.url')
      expect(store.roles).toEqual(['ADMIN', 'DOCTOR'])
    })

    it('边界场景：avatarUrl为null时使用默认值', () => {
      const store = useAuthStore()
      store.setProfileData({
        realName: '名字',
        avatarUrl: null,
        tenantId: 'GLOBAL',
        roles: ['ADMIN'],
        permissions: [],
      })

      expect(store.avatarUrl).toBe(DEFAULT_AVATAR_URL)
    })

    it('边界场景：roles包含ADMIN时role应设为ADMIN', () => {
      const store = useAuthStore()
      store.setProfileData({
        realName: '名字',
        avatarUrl: null,
        tenantId: 'GLOBAL',
        roles: ['DOCTOR', 'ADMIN'],
        permissions: [],
      })

      expect(store.role).toBe('ADMIN')
    })
  })

  describe('logout - 登出', () => {
    it('正常场景：登出后清除所有状态', async () => {
      const store = useAuthStore()
      store.setAuthData({
        token: 'jwt-token',
        username: 'admin',
        realName: '管理员',
        role: 'ADMIN',
        avatarUrl: null,
        tenantId: 'GLOBAL',
        roles: ['ADMIN'],
        permissions: ['AUTH_ROLE_READ'],
      })

      const mockLogoutApi = vi.fn().mockResolvedValue({})
      vi.mock('../api/auth', () => ({
        logout: () => mockLogoutApi(),
      }))

      await store.logout()

      expect(store.token).toBe('')
      expect(store.username).toBe('')
      expect(store.roles).toEqual([])
      expect(store.permissions).toEqual([])
      expect(localStorage.getItem('token')).toBeNull()
    })

    it('异常场景：logout API失败时仍清除本地状态', async () => {
      const store = useAuthStore()
      store.setAuthData({
        token: 'jwt-token',
        username: 'admin',
        realName: '管理员',
        role: 'ADMIN',
        avatarUrl: null,
        tenantId: 'GLOBAL',
        roles: ['ADMIN'],
        permissions: [],
      })

      await store.logout()

      expect(store.token).toBe('')
      expect(localStorage.getItem('token')).toBeNull()
    })

    it('并发场景：重复调用logout不会出错', async () => {
      const store = useAuthStore()
      store.setAuthData({
        token: 'jwt-token',
        username: 'admin',
        realName: '管理员',
        role: 'ADMIN',
        avatarUrl: null,
        tenantId: 'GLOBAL',
        roles: ['ADMIN'],
        permissions: [],
      })

      await Promise.all([store.logout(), store.logout()])
      expect(store.token).toBe('')
    })
  })
})
