import { createRouter, createWebHistory, RouteRecordRaw } from 'vue-router'
import MainLayout from '../layout/MainLayout.vue'
import Dashboard from '../views/Dashboard/index.vue'
import { useAuthStore } from '../stores/authStore'
import { useEcgStore } from '../stores/ecgStore'
import { refreshToken as refreshAuthToken } from '../api/auth'

const routes: Array<RouteRecordRaw> = [
  {
    path: '/login',
    name: 'Login',
    component: () => import('../views/Login/index.vue'),
    meta: { title: 'Sign In - MORTIS Clinical' }
  },
  {
    path: '/register',
    name: 'Register',
    component: () => import('../views/Register/index.vue'),
    meta: { title: 'Create Account - MORTIS Clinical' }
  },
  {
    path: '/',
    component: MainLayout,
    meta: { requiresAuth: true },
    children: [
      {
        path: '',
        name: 'Dashboard',
        component: Dashboard,
        meta: { title: 'Realtime Diagnostics - MORTIS Clinical' }
      },
      {
        path: 'history',
        name: 'History',
        component: () => import('../views/History/index.vue'),
        meta: { title: 'Diagnosis History - MORTIS Clinical' }
      },
      {
        path: 'patients',
        name: 'Patients',
        component: () => import('../views/Patients/index.vue'),
        meta: { title: 'Patient Archives - MORTIS Clinical' }
      },
      {
        path: 'alerts',
        name: 'Alerts',
        component: () => import('../views/Alerts/index.vue'),
        meta: { title: 'Risk Alerts - MORTIS Clinical' }
      },
      {
        path: 'trends',
        name: 'Trends',
        component: () => import('../views/Trends/index.vue'),
        meta: { title: 'Trend Analysis - MORTIS Clinical' }
      },
      {
        path: 'worklist',
        name: 'Worklist',
        component: () => import('../views/Worklist/index.vue'),
        meta: { title: 'Task Board - MORTIS Clinical' }
      },
      {
        path: 'advice',
        name: 'Advice',
        component: () => import('../views/Advice/index.vue'),
        meta: { title: 'Advice Dispatch - MORTIS Clinical' }
      },
      {
        path: 'followup',
        name: 'Followup',
        component: () => import('../views/Followup/index.vue'),
        meta: { title: 'Follow-up Plan - MORTIS Clinical' }
      },
      {
        path: 'patient-memory',
        name: 'PatientMemory',
        component: () => import('../views/PatientMemory/index.vue'),
        meta: { title: 'Patient Memory - MORTIS Clinical' }
      },
      {
        path: 'admin/access',
        name: 'AdminAccess',
        component: () => import('../views/AdminAccess/index.vue'),
        meta: { title: 'Access Admin - MORTIS Clinical', requiresPermission: 'AUTH_ROLE_READ' }
      },
      {
        path: 'self-tests',
        name: 'PatientSelfTest',
        component: () => import('../views/PatientSelfTest/index.vue'),
        meta: { title: 'Patient Self-Tests - MORTIS Clinical' }
      },
      {
        path: 'profile',
        name: 'Profile',
        component: () => import('../views/Profile/index.vue'),
        meta: { title: 'Profile - MORTIS Clinical' }
      }
    ]
  },
  {
    // 404 兜底：未知路径回到首页
    path: '/:pathMatch(.*)*',
    name: 'NotFound',
    redirect: '/'
  }
]

const router = createRouter({
  history: createWebHistory(),
  routes
})

function decodeJwtPayload(token: string): any | null {
  try {
    const payload = token.split('.')[1]
    const decoded = atob(payload.replace(/-/g, '+').replace(/_/g, '/'))
    return JSON.parse(decodeURIComponent(decoded.split('').map((c) => `%${(`00${c.charCodeAt(0).toString(16)}`).slice(-2)}`).join('')))
  } catch {
    return null
  }
}

function isTokenExpired(token: string): boolean {
  const payload = decodeJwtPayload(token)
  if (!payload || !payload.exp) return true
  return payload.exp * 1000 <= Date.now() + 5000
}

async function refreshTokenIfNeeded(authStore: ReturnType<typeof useAuthStore>): Promise<boolean> {
  const refreshToken = localStorage.getItem('refreshToken') || authStore.refreshToken
  if (!refreshToken) return false
  try {
    const response: any = await refreshAuthToken({ refreshToken })
    authStore.setAuthData(response)
    return true
  } catch {
    await authStore.logout()
    useEcgStore().resetState()
    return false
  }
}

router.beforeEach(async (to, _from, next) => {
  document.title = (to.meta.title as string) || 'MORTIS Clinical'

  const authStore = useAuthStore()
  const token = localStorage.getItem('token') || authStore.token
  const refreshToken = localStorage.getItem('refreshToken') || authStore.refreshToken

  if (to.meta.requiresAuth) {
    if (!token && refreshToken) {
      const refreshed = await refreshTokenIfNeeded(authStore)
      if (refreshed) {
        return next()
      }
      return next('/login')
    }

    if (!token) {
      return next('/login')
    }

    if (isTokenExpired(token)) {
      const refreshed = await refreshTokenIfNeeded(authStore)
      if (!refreshed) {
        return next('/login')
      }
    }
  }

  if (to.meta.requiresPermission && !authStore.hasPermission(to.meta.requiresPermission as string)) {
    return next('/')
  }

  if (to.path === '/login' && token) {
    return next('/')
  }

  next()
})

export default router
