<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { usePatientStore } from '../../stores/patientStore'
import {
  cancelFollowup,
  completeFollowup,
  createFollowup,
  getPatientFollowups,
  updateFollowup,
  type FollowupPayload
} from '../../api/advice'
import { getEcgHistory } from '../../api/ecg'

const route = useRoute()
const patientStore = usePatientStore()
const errorMsg = ref('')
const successMsg = ref('')
const loading = ref(false)
const submitLoading = ref(false)
const updateLoading = ref(false)

const showConfirmModal = ref(false)
const confirmAction = ref<'complete' | 'cancel' | null>(null)
const confirmItemId = ref('')

const patientIdQuery = ref('')
const followups = ref<any[]>([])
const statusFilter = ref<'ALL' | 'SCHEDULED' | 'COMPLETED' | 'CANCELLED'>('ALL')

const patientDropdownOpen = ref(false)
const queryPatientDropdownOpen = ref(false)
const allPatientList = ref<any[]>([])

const patientOptions = computed(() => {
  const values = new Set<string>()
  for (const item of allPatientList.value) {
    if (item?.patientId) values.add(item.patientId)
  }
  return Array.from(values)
})

function handleDropdownClickOutside(event: MouseEvent) {
  const target = event.target as HTMLElement
  if (!target.closest('.patient-select-wrapper')) {
    patientDropdownOpen.value = false
  }
  if (!target.closest('.query-patient-select-wrapper')) {
    queryPatientDropdownOpen.value = false
  }
}

function selectPatientFromDropdown(pid: string) {
  followupForm.value.patientId = pid
  patientDropdownOpen.value = false
}

function selectQueryPatientFromDropdown(pid: string) {
  patientIdQuery.value = pid
  queryPatientDropdownOpen.value = false
}

const followupForm = ref<FollowupPayload>({
  patientId: '',
  title: '',
  description: '',
  scheduledAt: ''
})

const editingFollowup = ref<any | null>(null)
const editForm = ref<FollowupPayload>({
  patientId: '',
  title: '',
  description: '',
  scheduledAt: ''
})

const formError = computed(() => {
  if (!followupForm.value.patientId.trim()) return '患者编号不能为空'
  if (!followupForm.value.title.trim()) return '标题不能为空'
  if (!followupForm.value.scheduledAt) return '计划时间不能为空'
  return ''
})

const editFormError = computed(() => {
  if (!editForm.value.title.trim()) return '标题不能为空'
  if (!editForm.value.scheduledAt) return '计划时间不能为空'
  return ''
})

const filteredFollowups = computed(() => {
  const source = Array.isArray(followups.value) ? [...followups.value] : []
  if (statusFilter.value === 'ALL') return source
  return source.filter((item) => item?.status === statusFilter.value)
})

function isOverdue(scheduledAt: string, status: string): boolean {
  if (status === 'COMPLETED' || status === 'CANCELLED') return false
  const scheduled = new Date(scheduledAt).getTime()
  if (Number.isNaN(scheduled)) return false
  return Date.now() > scheduled
}

function getOverdueText(scheduledAt: string): string {
  const scheduled = new Date(scheduledAt).getTime()
  if (Number.isNaN(scheduled)) return '无效时间'
  const diffHours = Math.floor((Date.now() - scheduled) / (1000 * 60 * 60))
  if (diffHours < 1) return '超时不足1小时'
  if (diffHours < 24) return `超时 ${diffHours} 小时`
  const diffDays = Math.floor(diffHours / 24)
  return `超时 ${diffDays} 天`
}

function statusBadgeClass(status: string) {
  if (status === 'SCHEDULED') return 'bg-amber-500/20 text-amber-200 border-amber-300/40'
  if (status === 'COMPLETED') return 'bg-emerald-500/20 text-emerald-200 border-emerald-300/40'
  return 'bg-slate-500/20 text-slate-300 border-slate-300/40'
}

async function loadFollowups() {
  if (!patientIdQuery.value.trim()) return
  loading.value = true
  errorMsg.value = ''
  try {
    const data = await getPatientFollowups(patientIdQuery.value.trim())
    followups.value = Array.isArray(data) ? data : []
  } catch (error: any) {
    errorMsg.value = error.message || '加载随访失败'
  } finally {
    loading.value = false
  }
}

async function handleCreateFollowup() {
  if (formError.value) {
    errorMsg.value = formError.value
    return
  }

  submitLoading.value = true
  errorMsg.value = ''
  successMsg.value = ''
  try {
    const createdPatientId = followupForm.value.patientId.trim()
    await createFollowup({
      ...followupForm.value,
      patientId: createdPatientId,
      title: followupForm.value.title.trim(),
      description: followupForm.value.description?.trim() || undefined
    })
    successMsg.value = '随访创建成功'
    if (patientIdQuery.value.trim() === createdPatientId) {
      await loadFollowups()
    }
    followupForm.value = { patientId: '', title: '', description: '', scheduledAt: '' }
  } catch (error: any) {
    errorMsg.value = error.message || '创建随访失败'
  } finally {
    submitLoading.value = false
  }
}

function startEdit(item: any) {
  editingFollowup.value = item
  editForm.value = {
    patientId: item.patientId,
    title: item.title || '',
    description: item.description || '',
    scheduledAt: item.scheduledAt ? new Date(item.scheduledAt).toISOString().slice(0, 16) : ''
  }
}

function cancelEdit() {
  editingFollowup.value = null
  editForm.value = { patientId: '', title: '', description: '', scheduledAt: '' }
}

async function handleUpdateFollowup() {
  if (editFormError.value) {
    errorMsg.value = editFormError.value
    return
  }
  if (!editingFollowup.value) return

  updateLoading.value = true
  errorMsg.value = ''
  successMsg.value = ''
  try {
    await updateFollowup(editingFollowup.value.id, {
      patientId: editForm.value.patientId.trim(),
      title: editForm.value.title.trim(),
      description: editForm.value.description?.trim() || undefined,
      scheduledAt: editForm.value.scheduledAt
    })
    successMsg.value = '随访更新成功'
    cancelEdit()
    await loadFollowups()
  } catch (error: any) {
    errorMsg.value = error.message || '更新随访失败'
  } finally {
    updateLoading.value = false
  }
}

function confirmComplete(id: string) {
  confirmAction.value = 'complete'
  confirmItemId.value = id
  showConfirmModal.value = true
}

function confirmCancel(id: string) {
  confirmAction.value = 'cancel'
  confirmItemId.value = id
  showConfirmModal.value = true
}

function closeConfirmModal() {
  showConfirmModal.value = false
  confirmAction.value = null
  confirmItemId.value = ''
}

async function executeConfirmedAction() {
  if (!confirmAction.value || !confirmItemId.value) return

  errorMsg.value = ''
  try {
    if (confirmAction.value === 'complete') {
      await completeFollowup(confirmItemId.value)
      successMsg.value = '随访已完成'
    } else {
      await cancelFollowup(confirmItemId.value)
      successMsg.value = '随访已取消'
    }
    await loadFollowups()
  } catch (error: any) {
    errorMsg.value = error.message || '操作失败'
  } finally {
    closeConfirmModal()
  }
}

const statusLabels: Record<string, string> = {
  ALL: '全部',
  SCHEDULED: '待执行',
  COMPLETED: '已完成',
  CANCELLED: '已取消'
}

function getPatientIdFromQuery(val: string | string[] | undefined): string {
  if (!val) return ''
  if (Array.isArray(val)) return val[0]?.trim() || ''
  return val.trim()
}

watch(() => route.query.patientId, (newVal) => {
  const routePatientId = getPatientIdFromQuery(newVal as string | string[] | undefined)
  if (routePatientId) {
    patientIdQuery.value = routePatientId
    followupForm.value.patientId = routePatientId
    loadFollowups()
  }
}, { immediate: true })

onMounted(async () => {
  document.addEventListener('click', handleDropdownClickOutside)
  
  // Auto-load current patient from store
  if (patientStore.currentPatient?.patientId && !patientIdQuery.value) {
    patientIdQuery.value = patientStore.currentPatient.patientId
    followupForm.value.patientId = patientStore.currentPatient.patientId
    await loadFollowups()
  }
  
  try {
    const history: any = await getEcgHistory()
    allPatientList.value = Array.isArray(history) ? history : []
  } catch (e) {
    console.error('Failed to load patient list:', e)
  }
})

onUnmounted(() => {
  document.removeEventListener('click', handleDropdownClickOutside)
})
</script>

<template>
  <main class="mx-auto max-w-7xl px-4 py-6 sm:px-6 lg:px-8 w-full flex-1 space-y-6">
    <section class="glass-panel p-6 space-y-3">
      <h2 class="text-xl font-semibold text-white">随访计划</h2>
      <p class="text-sm text-slate-300">创建、编辑、完成和取消随访计划。</p>
    </section>

    <div v-if="errorMsg" class="rounded-xl border border-rose-400/30 bg-rose-500/10 px-4 py-3 text-sm text-rose-100">{{ errorMsg }}</div>
    <div v-if="successMsg" class="rounded-xl border border-emerald-400/30 bg-emerald-500/10 px-4 py-3 text-sm text-emerald-100">{{ successMsg }}</div>

    <div v-if="showConfirmModal" class="fixed inset-0 z-50 flex items-center justify-center bg-black/50 backdrop-blur-sm">
      <div class="glass-panel p-6 max-w-sm w-full mx-4">
        <h3 class="text-lg font-semibold text-white mb-4">确认操作</h3>
        <p class="text-sm text-slate-300 mb-6">
          {{ confirmAction === 'complete' ? '将此随访标记为已完成？' : '确定要取消此随访吗？' }}
        </p>
        <div class="flex gap-3 justify-end">
          <button @click="closeConfirmModal" class="glass-btn text-sm">
            取消
          </button>
          <button
            @click="executeConfirmedAction"
            :class="confirmAction === 'complete' ? 'glass-btn-primary' : 'rounded-lg border border-rose-300/40 bg-rose-500/10 px-4 py-2 text-sm text-rose-100 hover:bg-rose-400/15'"
          >
            确认
          </button>
        </div>
      </div>
    </div>

    <div class="grid gap-6 lg:grid-cols-2">
      <section class="glass-panel p-6">
        <h3 class="text-lg font-semibold text-white mb-4 flex items-center gap-2">
          <span class="inline-flex items-center justify-center w-8 h-8 rounded-full bg-emerald-500/20 text-emerald-100">
            <svg class="w-4 h-4" fill="none" stroke="currentColor" viewBox="0 0 24 24">
              <path stroke-linecap="round" stroke-linejoin="round" stroke-width="2" d="M8 7V3m8 4V3m-9 8h10M5 21h14a2 2 0 002-2V7a2 2 0 00-2-2H5a2 2 0 00-2 2v12a2 2 0 002 2z"/>
            </svg>
          </span>
          创建随访
        </h3>
        <div class="space-y-4">
          <div>
            <label class="text-xs text-slate-300 mb-1.5 block">患者编号</label>
            <div class="patient-select-wrapper relative">
              <div class="relative">
                <input v-model="followupForm.patientId" class="glass-input pr-8" placeholder="请输入患者编号" @focus="patientDropdownOpen = true" @click.stop="patientDropdownOpen = !patientDropdownOpen" />
                <div class="absolute right-3 top-1/2 -translate-y-1/2 pointer-events-none">
                  <svg class="w-4 h-4 text-slate-400" :class="{ 'rotate-180': patientDropdownOpen }" fill="none" stroke="currentColor" viewBox="0 0 24 24">
                    <path stroke-linecap="round" stroke-linejoin="round" stroke-width="2" d="M19 9l-7 7-7-7"></path>
                  </svg>
                </div>
              </div>
              <div v-if="patientDropdownOpen && patientOptions.length > 0" class="absolute z-50 mt-1 w-full max-h-60 overflow-y-auto rounded-lg border border-slate-700/40 bg-slate-900/95 backdrop-blur-sm shadow-xl">
                <div v-for="item in patientOptions" :key="item" 
                  class="px-3 py-2 text-sm text-slate-300 hover:bg-cyan-400/15 hover:text-white cursor-pointer transition-colors"
                  :class="{ 'bg-cyan-400/20 text-white': item === followupForm.patientId }"
                  @click="selectPatientFromDropdown(item)">
                  {{ item }}
                </div>
              </div>
            </div>
          </div>
          <div>
            <label class="text-xs text-slate-300 mb-1.5 block">标题</label>
            <input v-model="followupForm.title" class="glass-input" placeholder="请输入标题" />
          </div>
          <div>
            <label class="text-xs text-slate-300 mb-1.5 block">说明（可选）</label>
            <textarea v-model="followupForm.description" rows="3" class="glass-input" placeholder="请填写说明..."></textarea>
          </div>
          <div>
            <label class="text-xs text-slate-300 mb-1.5 block">计划时间</label>
            <input v-model="followupForm.scheduledAt" type="datetime-local" class="glass-input" />
          </div>
          <div class="flex justify-end pt-2">
            <button
              @click="handleCreateFollowup"
              :disabled="submitLoading"
              class="glass-btn-primary text-sm disabled:cursor-not-allowed disabled:opacity-50 px-8"
            >
              {{ submitLoading ? '创建中...' : '创建计划' }}
            </button>
          </div>
        </div>
      </section>

      <section class="glass-panel p-6">
        <h3 class="text-lg font-semibold text-white mb-4 flex items-center gap-2">
          <span class="inline-flex items-center justify-center w-8 h-8 rounded-full bg-cyan-500/20 text-cyan-100">
            <svg class="w-4 h-4" fill="none" stroke="currentColor" viewBox="0 0 24 24">
              <path stroke-linecap="round" stroke-linejoin="round" stroke-width="2" d="M9 5H7a2 2 0 00-2 2v12a2 2 0 002 2h10a2 2 0 002-2V7a2 2 0 00-2-2h-2M9 5a2 2 0 002 2h2a2 2 0 002-2M9 5a2 2 0 012-2h2a2 2 0 012 2"/>
            </svg>
          </span>
          查询随访
        </h3>
        <div class="space-y-4">
          <div class="flex flex-wrap gap-2">
            <div class="query-patient-select-wrapper relative flex-1 sm:w-[180px]">
              <div class="relative">
                <input v-model="patientIdQuery" class="glass-input w-full pr-8" placeholder="患者编号" @focus="queryPatientDropdownOpen = true" @click.stop="queryPatientDropdownOpen = !queryPatientDropdownOpen" />
                <div class="absolute right-3 top-1/2 -translate-y-1/2 pointer-events-none">
                  <svg class="w-4 h-4 text-slate-400" :class="{ 'rotate-180': queryPatientDropdownOpen }" fill="none" stroke="currentColor" viewBox="0 0 24 24">
                    <path stroke-linecap="round" stroke-linejoin="round" stroke-width="2" d="M19 9l-7 7-7-7"></path>
                  </svg>
                </div>
              </div>
              <div v-if="queryPatientDropdownOpen && patientOptions.length > 0" class="absolute z-50 mt-1 w-full max-h-60 overflow-y-auto rounded-lg border border-slate-700/40 bg-slate-900/95 backdrop-blur-sm shadow-xl">
                <div v-for="item in patientOptions" :key="item" 
                  class="px-3 py-2 text-sm text-slate-300 hover:bg-cyan-400/15 hover:text-white cursor-pointer transition-colors"
                  :class="{ 'bg-cyan-400/20 text-white': item === patientIdQuery }"
                  @click="selectQueryPatientFromDropdown(item)">
                  {{ item }}
                </div>
              </div>
            </div>
            <button @click="loadFollowups" :disabled="loading" class="glass-btn-primary text-sm disabled:cursor-not-allowed disabled:opacity-50">
              {{ loading ? '加载中...' : '查询' }}
            </button>
          </div>
          <div class="flex flex-wrap gap-2">
            <select v-model="statusFilter" class="glass-input w-full sm:w-[180px]">
              <option v-for="(label, value) in statusLabels" :key="value" :value="value">{{ label }}</option>
            </select>
          </div>

          <div v-if="loading" class="text-sm text-slate-300 py-6 text-center">加载中...</div>
          <div v-else class="space-y-3 max-h-[480px] overflow-y-auto">
            <div
              v-for="item in filteredFollowups"
              :key="item.id"
              :class="[
                'rounded-xl border p-4 text-sm',
                isOverdue(item.scheduledAt, item.status)
                  ? 'border-rose-500/50 bg-rose-500/10'
                  : 'border-slate-700/40 bg-slate-900/30'
              ]"
            >
              <div class="flex items-start justify-between mb-2">
                <div class="font-medium text-white">{{ item.title }}</div>
                <div
                  :class="[
                    'text-xs px-2 py-0.5 rounded border',
                    statusBadgeClass(item.status)
                  ]"
                >
                  {{ statusLabels[item.status] || item.status }}
                </div>
              </div>
              <div class="text-xs text-slate-400 mb-1">患者编号：{{ item.patientId }}</div>
              <div class="text-xs" :class="isOverdue(item.scheduledAt, item.status) ? 'text-rose-300 font-medium' : 'text-slate-400'">
                计划时间：{{ item.scheduledAt }}
                <span v-if="isOverdue(item.scheduledAt, item.status)" class="ml-2">({{ getOverdueText(item.scheduledAt) }})</span>
              </div>
              <div v-if="item.description" class="text-xs text-slate-400 mt-2">{{ item.description }}</div>
              <div class="mt-3 flex gap-2">
                <button
                  v-if="item.status === 'SCHEDULED'"
                  @click="confirmComplete(item.id)"
                  class="rounded-lg border border-emerald-300/40 px-3 py-1.5 text-xs text-emerald-100 hover:bg-emerald-400/15"
                >
                  完成
                </button>
                <button
                  v-if="item.status === 'SCHEDULED'"
                  @click="confirmCancel(item.id)"
                  class="rounded-lg border border-rose-300/40 px-3 py-1.5 text-xs text-rose-100 hover:bg-rose-400/15"
                >
                  取消
                </button>
                <button
                  v-if="item.status === 'SCHEDULED'"
                  @click="startEdit(item)"
                  class="rounded-lg border border-cyan-300/40 px-3 py-1.5 text-xs text-cyan-100 hover:bg-cyan-400/15"
                >
                  编辑
                </button>
              </div>
            </div>
            <div v-if="!filteredFollowups.length" class="text-slate-400 text-center py-8">暂无随访数据</div>
          </div>
        </div>
      </section>
    </div>

    <div v-if="editingFollowup" class="fixed inset-0 z-50 flex items-center justify-center bg-black/50 backdrop-blur-sm">
      <div class="glass-panel p-6 max-w-md w-full mx-4">
        <h3 class="text-lg font-semibold text-white mb-4">编辑随访</h3>
        <div class="space-y-3">
          <div>
            <label class="text-xs text-slate-300 mb-1.5 block">患者编号</label>
            <input v-model="editForm.patientId" class="glass-input" placeholder="患者编号" readonly />
          </div>
          <div>
            <label class="text-xs text-slate-300 mb-1.5 block">标题</label>
            <input v-model="editForm.title" class="glass-input" placeholder="请输入标题" />
          </div>
          <div>
            <label class="text-xs text-slate-300 mb-1.5 block">说明（可选）</label>
            <textarea v-model="editForm.description" rows="3" class="glass-input" placeholder="请填写说明..."></textarea>
          </div>
          <div>
            <label class="text-xs text-slate-300 mb-1.5 block">计划时间</label>
            <input v-model="editForm.scheduledAt" type="datetime-local" class="glass-input" />
          </div>
        </div>
        <div class="flex gap-3 justify-end mt-6">
          <button @click="cancelEdit" class="glass-btn text-sm">
            取消
          </button>
          <button
            @click="handleUpdateFollowup"
            :disabled="updateLoading"
            class="glass-btn-primary text-sm disabled:cursor-not-allowed disabled:opacity-50"
          >
            {{ updateLoading ? '保存中...' : '保存' }}
          </button>
        </div>
      </div>
    </div>
  </main>
</template>
