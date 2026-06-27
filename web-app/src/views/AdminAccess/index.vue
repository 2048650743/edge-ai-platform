<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useAuthStore } from '../../stores/authStore'
import {
  assignUserRoles,
  createRole,
  createTenant,
  createUser,
  getPermissions,
  getRoles,
  getTenants,
  getUsers,
  updateRole
} from '../../api/auth'

type Permission = { id: number; code: string; name: string; description?: string }
type Role = { id: number; roleKey: string; roleName: string; description?: string; enabled: boolean; permissionCodes: string[] }
type User = { id: number; username: string; realName: string; avatarUrl?: string; tenantId: string; roles: string[] }
type Tenant = { tenantId: string; tenantName: string; enabled: boolean }
type PanelKey = 'overview' | 'roles' | 'users' | 'tenants'

const authStore = useAuthStore()
const activePanel = ref<PanelKey>('overview')

const loading = ref(false)
const errorMsg = ref('')
const successMsg = ref('')

const permissions = ref<Permission[]>([])
const roles = ref<Role[]>([])
const users = ref<User[]>([])
const tenants = ref<Tenant[]>([])

const selectedUserId = ref<number | null>(null)
const selectedRoleIds = ref<number[]>([])
const editingRoleId = ref<number | null>(null)

const showRoleModal = ref(false)
const showUserModal = ref(false)
const showTenantModal = ref(false)
const showAssignModal = ref(false)

const roleForm = ref({
  roleKey: '',
  roleName: '',
  description: '',
  enabled: true,
  permissionCodes: [] as string[]
})

const userForm = ref({
  username: '',
  realName: '',
  password: '',
  tenantId: '',
  roleIds: [] as number[]
})

const tenantForm = ref({
  tenantId: '',
  tenantName: ''
})

const canReadRoles = computed(() => authStore.hasPermission('AUTH_ROLE_READ'))
const canManageRoles = computed(() => authStore.hasPermission('AUTH_ROLE_MANAGE'))
const canReadUsers = computed(() => authStore.hasPermission('AUTH_USER_READ'))
const canManageUsers = computed(() => authStore.hasPermission('AUTH_USER_MANAGE'))
const canAssignRoles = computed(() => authStore.hasPermission('AUTH_USER_ASSIGN_ROLE'))
const isPlatformAdmin = computed(() => authStore.roles.includes('ADMIN') && authStore.tenantId === 'GLOBAL')

const selectedUser = computed(() => users.value.find(item => item.id === selectedUserId.value) || null)
const selectedTenant = computed(() => tenants.value.find(item => item.tenantId === userForm.value.tenantId) || null)

const panelItems = computed(() => {
  const items: Array<{ key: PanelKey; title: string; desc: string; show: boolean }> = [
    { key: 'overview', title: '控制中心', desc: '总览与快捷操作', show: true },
    { key: 'roles', title: '角色管理', desc: '权限与角色策略', show: canReadRoles.value },
    { key: 'users', title: '用户管理', desc: '机构用户与授权', show: canReadUsers.value },
    { key: 'tenants', title: '机构管理', desc: '机构目录与状态', show: canReadUsers.value || isPlatformAdmin.value }
  ]
  return items.filter(item => item.show)
})

function resetMessages() {
  errorMsg.value = ''
  successMsg.value = ''
}

function roleIdsByKeys(roleKeys: string[]) {
  return roles.value.filter(item => roleKeys.includes(item.roleKey)).map(item => item.id)
}

function applyTenantDefault() {
  if (userForm.value.tenantId) return
  if (tenants.value.length > 0) {
    userForm.value.tenantId = tenants.value[0].tenantId
  } else if (authStore.tenantId) {
    userForm.value.tenantId = authStore.tenantId
  }
}

function resetRoleForm() {
  editingRoleId.value = null
  roleForm.value = {
    roleKey: '',
    roleName: '',
    description: '',
    enabled: true,
    permissionCodes: []
  }
}

function resetUserForm() {
  userForm.value = {
    username: '',
    realName: '',
    password: '',
    tenantId: '',
    roleIds: []
  }
  applyTenantDefault()
}

async function loadAll() {
  loading.value = true
  resetMessages()
  try {
    const [permRes, roleRes, userRes, tenantRes] = await Promise.all([
      canReadRoles.value ? getPermissions() : Promise.resolve([]),
      canReadRoles.value ? getRoles() : Promise.resolve([]),
      canReadUsers.value ? getUsers() : Promise.resolve([]),
      canReadUsers.value ? getTenants() : Promise.resolve([])
    ])
    permissions.value = (permRes || []) as Permission[]
    roles.value = (roleRes || []) as Role[]
    users.value = (userRes || []) as User[]
    tenants.value = (tenantRes || []) as Tenant[]
    if (!selectedUserId.value && users.value.length > 0) {
      selectedUserId.value = users.value[0].id
      selectedRoleIds.value = roleIdsByKeys(users.value[0].roles)
    }
    applyTenantDefault()
  } catch (error: any) {
    errorMsg.value = error.message || '管理数据加载失败'
  } finally {
    loading.value = false
  }
}

function openCreateRoleModal() {
  resetRoleForm()
  showRoleModal.value = true
}

function openEditRole(role: Role) {
  editingRoleId.value = role.id
  roleForm.value = {
    roleKey: role.roleKey,
    roleName: role.roleName,
    description: role.description || '',
    enabled: role.enabled,
    permissionCodes: [...role.permissionCodes]
  }
  showRoleModal.value = true
}

async function submitRole() {
  resetMessages()
  try {
    if (editingRoleId.value) {
      await updateRole(editingRoleId.value, roleForm.value)
      successMsg.value = '角色更新成功'
    } else {
      await createRole(roleForm.value)
      successMsg.value = '角色创建成功'
    }
    showRoleModal.value = false
    await loadAll()
    resetRoleForm()
  } catch (error: any) {
    errorMsg.value = error.message || '角色保存失败'
  }
}

async function submitCreateUser() {
  resetMessages()
  try {
    await createUser(userForm.value)
    successMsg.value = `用户创建成功，所属机构：${selectedTenant.value?.tenantName || userForm.value.tenantId}`
    showUserModal.value = false
    resetUserForm()
    await loadAll()
  } catch (error: any) {
    errorMsg.value = error.message || '用户创建失败'
  }
}

async function submitCreateTenant() {
  resetMessages()
  try {
    await createTenant(tenantForm.value)
    successMsg.value = '机构创建成功'
    tenantForm.value = { tenantId: '', tenantName: '' }
    showTenantModal.value = false
    await loadAll()
  } catch (error: any) {
    errorMsg.value = error.message || '机构创建失败'
  }
}

function onSelectUser() {
  const user = selectedUser.value
  selectedRoleIds.value = user ? roleIdsByKeys(user.roles) : []
}

function openAssignRole(userId: number) {
  selectedUserId.value = userId
  onSelectUser()
  showAssignModal.value = true
}

async function submitAssignRoles() {
  if (!selectedUserId.value) return
  resetMessages()
  try {
    await assignUserRoles(selectedUserId.value, selectedRoleIds.value)
    successMsg.value = '用户角色更新成功'
    showAssignModal.value = false
    await loadAll()
    const user = users.value.find(item => item.id === selectedUserId.value)
    selectedRoleIds.value = user ? roleIdsByKeys(user.roles) : []
  } catch (error: any) {
    errorMsg.value = error.message || '用户角色更新失败'
  }
}

onMounted(async () => {
  await loadAll()
  resetUserForm()
})
</script>

<template>
  <main class="mx-auto max-w-7xl px-2 py-4 sm:px-6 lg:px-8 sm:py-8 w-full flex-1 space-y-6">
    <section class="glass-panel rise-in relative overflow-hidden p-4 sm:p-6">
      <div class="flex flex-wrap items-center justify-between gap-4">
        <div>
          <p class="text-xs uppercase tracking-[0.16em] text-cyan-200/80">权限管理</p>
          <h2 class="mt-1 text-2xl font-semibold text-white">分层管理工作台</h2>
          <p class="mt-2 text-sm text-slate-300">集中管理角色权限、机构账号与人员授权，支持按权限快速审计与配置。</p>
        </div>
        <button @click="loadAll" class="glass-btn-primary text-sm">刷新数据</button>
      </div>
    </section>

    <div v-if="errorMsg" class="rounded-xl border border-rose-400/30 bg-rose-500/10 px-4 py-3 text-sm text-rose-100">{{ errorMsg }}</div>
    <div v-if="successMsg" class="rounded-xl border border-emerald-400/30 bg-emerald-500/10 px-4 py-3 text-sm text-emerald-100">{{ successMsg }}</div>

    <section v-if="loading" class="glass-panel flex items-center justify-center py-20">
      <div class="h-8 w-8 animate-spin rounded-full border-2 border-cyan-300 border-t-transparent"></div>
    </section>

    <div v-else class="grid gap-6 lg:grid-cols-[260px_1fr]">
      <aside class="glass-panel rise-in p-3">
        <button
          v-for="item in panelItems"
          :key="item.key"
          @click="activePanel = item.key"
          class="mb-2 w-full rounded-xl px-4 py-3 text-left transition"
          :class="activePanel === item.key ? 'bg-cyan-400/20 border border-cyan-300/40' : 'bg-slate-900/30 border border-slate-700/40 hover:bg-slate-800/40'"
        >
          <div class="text-sm font-semibold text-white">{{ item.title }}</div>
          <div class="mt-1 text-xs text-slate-300">{{ item.desc }}</div>
        </button>
      </aside>

      <section class="glass-panel rise-in p-6">
        <div v-if="activePanel === 'overview'" class="space-y-6">
          <div class="grid gap-4 sm:grid-cols-2 xl:grid-cols-4">
            <div class="rounded-xl border border-slate-700/40 bg-slate-900/30 p-4">
              <div class="text-xs text-slate-300">角色数</div>
              <div class="mt-2 text-2xl font-semibold text-white">{{ roles.length }}</div>
            </div>
            <div class="rounded-xl border border-slate-700/40 bg-slate-900/30 p-4">
              <div class="text-xs text-slate-300">用户数</div>
              <div class="mt-2 text-2xl font-semibold text-white">{{ users.length }}</div>
            </div>
            <div class="rounded-xl border border-slate-700/40 bg-slate-900/30 p-4">
              <div class="text-xs text-slate-300">机构数</div>
              <div class="mt-2 text-2xl font-semibold text-white">{{ tenants.length }}</div>
            </div>
            <div class="rounded-xl border border-slate-700/40 bg-slate-900/30 p-4">
              <div class="text-xs text-slate-300">权限项</div>
              <div class="mt-2 text-2xl font-semibold text-white">{{ permissions.length }}</div>
            </div>
          </div>
          <div class="flex flex-wrap gap-3">
            <button v-if="canManageRoles" @click="openCreateRoleModal" class="glass-btn-primary text-sm">新建角色</button>
            <button v-if="canManageUsers" @click="showUserModal = true" class="glass-btn-primary text-sm">新建用户</button>
            <button v-if="isPlatformAdmin" @click="showTenantModal = true" class="glass-btn-primary text-sm">新建机构</button>
            <button v-if="canAssignRoles" @click="showAssignModal = true" class="glass-btn text-sm">分配角色</button>
          </div>
        </div>

        <div v-else-if="activePanel === 'roles'" class="space-y-4">
          <div class="flex items-center justify-between">
            <h3 class="text-lg font-semibold text-white">角色目录</h3>
            <button v-if="canManageRoles" @click="openCreateRoleModal" class="glass-btn-primary text-sm">新建角色</button>
          </div>
          <div class="grid gap-3 lg:grid-cols-2">
            <article v-for="roleItem in roles" :key="roleItem.id" class="rounded-xl border border-slate-700/40 bg-slate-900/30 p-4">
              <div class="flex items-start justify-between">
                <div>
                  <div class="text-sm font-semibold text-white">{{ roleItem.roleName }}</div>
                  <div class="text-xs text-slate-400">{{ roleItem.roleKey }}</div>
                </div>
                <span class="rounded-full px-2 py-1 text-[10px]" :class="roleItem.enabled ? 'bg-emerald-500/15 text-emerald-200' : 'bg-rose-500/15 text-rose-200'">
                  {{ roleItem.enabled ? '启用' : '停用' }}
                </span>
              </div>
              <p class="mt-2 text-xs text-slate-300">{{ roleItem.description || '暂无描述' }}</p>
              <p class="mt-3 text-[11px] text-slate-400">权限数：{{ roleItem.permissionCodes.length }}</p>
              <button v-if="canManageRoles" @click="openEditRole(roleItem)" class="mt-3 rounded-lg border border-cyan-300/40 px-3 py-1.5 text-xs text-cyan-100 hover:bg-cyan-400/15">编辑角色</button>
            </article>
          </div>
        </div>

        <div v-else-if="activePanel === 'users'" class="space-y-4">
          <div class="flex items-center justify-between">
            <h3 class="text-lg font-semibold text-white">用户目录</h3>
            <button v-if="canManageUsers" @click="showUserModal = true" class="glass-btn-primary text-sm">新建用户</button>
          </div>
          <div class="overflow-x-auto rounded-xl border border-slate-700/40 bg-slate-900/30">
            <table class="min-w-full text-sm">
              <thead class="bg-slate-900/60 text-slate-300">
                <tr>
                  <th class="px-4 py-3 text-left">用户名</th>
                  <th class="px-4 py-3 text-left">姓名</th>
                  <th class="px-4 py-3 text-left">所属机构</th>
                  <th class="px-4 py-3 text-left">角色</th>
                  <th class="px-4 py-3 text-left">操作</th>
                </tr>
              </thead>
              <tbody>
                <tr v-for="user in users" :key="user.id" class="border-t border-slate-700/30">
                  <td class="px-4 py-3 text-white">{{ user.username }}</td>
                  <td class="px-4 py-3 text-slate-300">{{ user.realName }}</td>
                  <td class="px-4 py-3 text-slate-300">{{ user.tenantId }}</td>
                  <td class="px-4 py-3 text-slate-300">{{ user.roles.join(', ') || '无' }}</td>
                  <td class="px-4 py-3">
                    <button v-if="canAssignRoles" @click="openAssignRole(user.id)" class="rounded-lg border border-cyan-300/40 px-3 py-1.5 text-xs text-cyan-100 hover:bg-cyan-400/15">分配角色</button>
                  </td>
                </tr>
              </tbody>
            </table>
          </div>
        </div>

        <div v-else class="space-y-4">
          <div class="flex items-center justify-between">
            <h3 class="text-lg font-semibold text-white">机构目录</h3>
            <button v-if="isPlatformAdmin" @click="showTenantModal = true" class="glass-btn-primary text-sm">新建机构</button>
          </div>
          <div class="grid gap-3 sm:grid-cols-2">
            <article v-for="tenant in tenants" :key="tenant.tenantId" class="rounded-xl border border-slate-700/40 bg-slate-900/30 p-4">
              <div class="flex items-center justify-between">
                <h4 class="text-sm font-semibold text-white">{{ tenant.tenantName }}</h4>
                <span class="rounded-full px-2 py-1 text-[10px]" :class="tenant.enabled ? 'bg-emerald-500/15 text-emerald-200' : 'bg-rose-500/15 text-rose-200'">
                  {{ tenant.enabled ? '启用' : '停用' }}
                </span>
              </div>
              <div class="mt-2 text-xs text-slate-300">{{ tenant.tenantId }}</div>
            </article>
          </div>
        </div>
      </section>
    </div>

    <div v-if="showRoleModal" class="fixed inset-0 z-50 flex items-center justify-center bg-slate-950/65 p-4 backdrop-blur-sm">
      <div class="glass-panel w-full sm:max-w-2xl h-[100vh] sm:h-auto sm:max-h-[calc(100vh-2rem)] overflow-y-auto p-4 sm:p-6 rounded-none sm:rounded-xl my-0 sm:my-4 flex flex-col">
        <h3 class="text-lg font-semibold text-white">{{ editingRoleId ? '编辑角色' : '新建角色' }}</h3>
        <div class="mt-4 space-y-3 flex-1 overflow-y-auto pr-1">
          <input v-model="roleForm.roleKey" :disabled="!!editingRoleId" class="glass-input" placeholder="角色标识，如 TENANT_ADMIN" />
          <input v-model="roleForm.roleName" class="glass-input" placeholder="角色名称" />
          <textarea v-model="roleForm.description" rows="2" class="glass-input" placeholder="角色描述"></textarea>
          <label class="flex items-center gap-2 text-xs text-slate-200">
            <input v-model="roleForm.enabled" type="checkbox" class="h-4 w-4 rounded border-slate-500 bg-transparent" />
            启用角色
          </label>
          <div class="h-52 sm:max-h-52 space-y-1 overflow-auto rounded-xl border border-slate-700/50 bg-slate-900/30 p-2">
            <label v-for="perm in permissions" :key="perm.code" class="flex items-start gap-2 rounded-md px-2 py-1 text-xs text-slate-200 hover:bg-slate-800/50">
              <input v-model="roleForm.permissionCodes" type="checkbox" :value="perm.code" class="mt-0.5 h-4 w-4 rounded border-slate-500 bg-transparent" />
              <span>{{ perm.code }} - {{ perm.name }}</span>
            </label>
          </div>
        </div>
        <div class="mt-5 flex justify-end gap-2">
          <button @click="showRoleModal = false" class="glass-btn text-sm">取消</button>
          <button @click="submitRole" class="glass-btn-primary text-sm">{{ editingRoleId ? '更新' : '创建' }}</button>
        </div>
      </div>
    </div>

    <div v-if="showUserModal" class="fixed inset-0 z-50 flex items-center justify-center bg-slate-950/65 p-4 backdrop-blur-sm">
      <div class="glass-panel w-full sm:max-w-2xl h-[100vh] sm:h-auto sm:max-h-[calc(100vh-2rem)] overflow-y-auto p-4 sm:p-6 rounded-none sm:rounded-xl my-0 sm:my-4 flex flex-col">
        <h3 class="text-lg font-semibold text-white">新建用户</h3>
        <div class="mt-4 space-y-3 flex-1 overflow-y-auto pr-1">
          <input v-model="userForm.username" class="glass-input" placeholder="用户名" />
          <input v-model="userForm.realName" class="glass-input" placeholder="显示名称" />
          <input v-model="userForm.password" type="password" class="glass-input" placeholder="初始密码" />
          <select v-model="userForm.tenantId" :disabled="!isPlatformAdmin" class="glass-input">
            <option v-for="tenant in tenants" :key="tenant.tenantId" :value="tenant.tenantId">{{ tenant.tenantName }} ({{ tenant.tenantId }})</option>
          </select>
          <div class="rounded-xl border border-slate-700/50 bg-slate-900/30 p-2 max-h-52 overflow-y-auto">
            <div class="mb-2 text-xs text-slate-300">角色</div>
            <label v-for="item in roles" :key="`create-${item.id}`" class="flex items-center gap-2 px-2 py-1 text-xs text-slate-200">
              <input v-model="userForm.roleIds" type="checkbox" :value="item.id" class="h-4 w-4 rounded border-slate-500 bg-transparent" />
              <span>{{ item.roleName }} ({{ item.roleKey }})</span>
            </label>
          </div>
        </div>
        <div class="mt-5 flex justify-end gap-2">
          <button @click="showUserModal = false" class="glass-btn text-sm">取消</button>
          <button @click="submitCreateUser" class="glass-btn-primary text-sm">创建</button>
        </div>
      </div>
    </div>

    <div v-if="showTenantModal" class="fixed inset-0 z-50 flex items-center justify-center bg-slate-950/65 p-4 backdrop-blur-sm">
      <div class="glass-panel w-full sm:max-w-lg h-[100vh] sm:h-auto sm:max-h-[calc(100vh-2rem)] overflow-y-auto p-4 sm:p-6 rounded-none sm:rounded-xl my-0 sm:my-4 flex flex-col">
        <h3 class="text-lg font-semibold text-white">新建机构</h3>
        <div class="mt-4 space-y-3 flex-1 overflow-y-auto pr-1">
          <input v-model="tenantForm.tenantId" class="glass-input" placeholder="机构 ID，如 HOSPITAL-002" />
          <input v-model="tenantForm.tenantName" class="glass-input" placeholder="机构名称" />
        </div>
        <div class="mt-5 flex justify-end gap-2">
          <button @click="showTenantModal = false" class="glass-btn text-sm">取消</button>
          <button @click="submitCreateTenant" class="glass-btn-primary text-sm">创建</button>
        </div>
      </div>
    </div>

    <div v-if="showAssignModal" class="fixed inset-0 z-50 flex items-center justify-center bg-slate-950/65 p-4 backdrop-blur-sm">
      <div class="glass-panel w-full sm:max-w-xl h-[100vh] sm:h-auto sm:max-h-[calc(100vh-2rem)] overflow-y-auto p-4 sm:p-6 rounded-none sm:rounded-xl my-0 sm:my-4 flex flex-col">
        <h3 class="text-lg font-semibold text-white">分配用户角色</h3>
        <div class="mt-4 space-y-3 flex-1 overflow-y-auto pr-1">
          <select v-model="selectedUserId" @change="onSelectUser" class="glass-input">
            <option :value="null">请选择用户</option>
            <option v-for="user in users" :key="user.id" :value="user.id">{{ user.username }} / {{ user.realName }} / {{ user.tenantId }}</option>
          </select>
          <div class="max-h-52 overflow-auto rounded-xl border border-slate-700/50 bg-slate-900/30 p-2">
            <label v-for="item in roles" :key="`assign-${item.id}`" class="flex items-center gap-2 px-2 py-1 text-xs text-slate-200">
              <input v-model="selectedRoleIds" type="checkbox" :value="item.id" class="h-4 w-4 rounded border-slate-500 bg-transparent" />
              <span>{{ item.roleName }} ({{ item.roleKey }})</span>
            </label>
          </div>
          <div class="text-xs text-slate-300">当前角色：{{ selectedUser?.roles?.join(' / ') || '未选择用户' }}</div>
        </div>
        <div class="mt-5 flex justify-end gap-2">
          <button @click="showAssignModal = false" class="glass-btn text-sm">取消</button>
          <button @click="submitAssignRoles" :disabled="!selectedUserId" class="glass-btn-primary text-sm disabled:cursor-not-allowed disabled:opacity-60">保存</button>
        </div>
      </div>
    </div>
  </main>
</template>
