<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { usePatientStore } from '../../stores/patientStore'
import {
  acknowledgeAdvice,
  cancelAdvice,
  createAdvice,
  getAdviceFeedback,
  getPatientAdvices,
  submitFeedback,
  updateAdvice,
  type AdviceItem,
  type AdvicePayload,
  type AdvicePriority,
  type AdviceType,
  type FeedbackStatus
} from '../../api/advice'
import { getEcgHistory } from '../../api/ecg'

const route = useRoute()
const patientStore = usePatientStore()
const loading = ref(false)
const errorMsg = ref('')
const successMsg = ref('')
const submitAdviceLoading = ref(false)
const submitFeedbackLoading = ref(false)

const patientIdQuery = ref('')
const adviceList = ref<AdviceItem[]>([])
const selectedAdviceId = ref('')
const feedbackList = ref<any[]>([])

const patientDropdownOpen = ref(false)
const caseDropdownOpen = ref(false)
const adviceIdDropdownOpen = ref(false)
const queryPatientDropdownOpen = ref(false)
const allPatientList = ref<any[]>([])
const allCaseList = ref<any[]>([])
const allAdviceIdList = ref<string[]>([])

const patientOptions = computed(() => {
  const values = new Set<string>()
  for (const item of allPatientList.value) {
    if (item?.patientId) values.add(item.patientId)
  }
  return Array.from(values)
})

const caseOptions = computed(() => {
  const values = new Set<string>()
  for (const item of allCaseList.value) {
    if (item?.caseId) values.add(item.caseId)
  }
  return Array.from(values)
})

const adviceIdOptions = computed(() => {
  return allAdviceIdList.value
})

function handleDropdownClickOutside(event: MouseEvent) {
  const target = event.target as HTMLElement
  if (!target.closest('.patient-select-wrapper')) {
    patientDropdownOpen.value = false
  }
  if (!target.closest('.case-select-wrapper')) {
    caseDropdownOpen.value = false
  }
  if (!target.closest('.advice-id-select-wrapper')) {
    adviceIdDropdownOpen.value = false
  }
  if (!target.closest('.query-patient-select-wrapper')) {
    queryPatientDropdownOpen.value = false
  }
}

function selectPatientFromDropdown(pid: string) {
  adviceForm.value.patientId = pid
  patientDropdownOpen.value = false
}

function selectCaseFromDropdown(cid: string) {
  adviceForm.value.caseId = cid
  caseDropdownOpen.value = false
}

function selectAdviceIdFromDropdown(aid: string) {
  feedbackForm.value.adviceId = aid
  adviceIdDropdownOpen.value = false
}

function selectQueryPatientFromDropdown(pid: string) {
  patientIdQuery.value = pid
  queryPatientDropdownOpen.value = false
}

const adviceForm = ref<AdvicePayload>({
  patientId: '',
  caseId: '',
  type: 'RETEST',
  content: '',
  priority: 'MEDIUM',
  validUntil: ''
})

const feedbackForm = ref<{ adviceId: string; status: FeedbackStatus; reason: string }>({
  adviceId: '',
  status: 'READ',
  reason: ''
})

const feedbackStatusFilter = ref<'ALL' | FeedbackStatus>('ALL')
const feedbackSortOrder = ref<'DESC' | 'ASC'>('DESC')

const editingAdvice = ref<AdviceItem | null>(null)
const editForm = ref<{ type: AdviceType; content: string; priority: AdvicePriority }>({
  type: 'RETEST',
  content: '',
  priority: 'MEDIUM'
})
const updateLoading = ref(false)

const adviceFormError = computed(() => {
  if (!adviceForm.value.patientId.trim()) return '患者编号不能为空'
  if (adviceForm.value.patientId.trim().length > 80) return '患者编号长度不能超过80'
  if (!adviceForm.value.content.trim()) return '建议内容不能为空'
  if (adviceForm.value.validUntil?.trim()) {
    const value = adviceForm.value.validUntil.trim()
    if (Number.isNaN(Date.parse(value))) return '有效期时间格式不正确'
  }
  return ''
})

const feedbackFormError = computed(() => {
  if (!feedbackForm.value.adviceId.trim()) return '建议编号不能为空'
  if (feedbackForm.value.adviceId.trim().length > 80) return '建议编号长度不能超过80'
  if (feedbackForm.value.reason.trim().length > 500) return '反馈原因不能超过500字符'
  return ''
})

const filteredFeedbackList = computed(() => {
  const source = Array.isArray(feedbackList.value) ? [...feedbackList.value] : []
  const filtered = feedbackStatusFilter.value === 'ALL'
    ? source
    : source.filter((item) => item?.status === feedbackStatusFilter.value)
  filtered.sort((left, right) => {
    const l = Date.parse(left?.createdAt || '')
    const r = Date.parse(right?.createdAt || '')
    if (Number.isNaN(l) || Number.isNaN(r)) return 0
    return feedbackSortOrder.value === 'ASC' ? l - r : r - l
  })
  return filtered
})

const adviceTypeLabels: Record<string, string> = {
  RETEST: '复查',
  CONSULTATION: '会诊',
  MEDICATION: '用药',
  LIFESTYLE: '生活方式'
}

const priorityLabels: Record<string, string> = {
  LOW: '低',
  MEDIUM: '中',
  HIGH: '高'
}

const adviceStatusLabels: Record<string, string> = {
  PENDING: '待处理',
  ACKNOWLEDGED: '已确认',
  COMPLETED: '已完成',
  EXPIRED: '已过期'
}

const feedbackStatusLabels: Record<string, string> = {
  READ: '已读',
  EXECUTED: '已执行',
  NOT_EXECUTED: '未执行'
}

function adviceStatusClass(status: string) {
  if (status === 'PENDING') return 'text-amber-200'
  if (status === 'ACKNOWLEDGED') return 'text-cyan-200'
  if (status === 'COMPLETED') return 'text-emerald-200'
  if (status === 'EXPIRED') return 'text-rose-200'
  return 'text-slate-200'
}

function adviceStatusBadgeClass(status: string) {
  if (status === 'PENDING') return 'bg-amber-500/20 border-amber-300/40'
  if (status === 'ACKNOWLEDGED') return 'bg-cyan-500/20 border-cyan-300/40'
  if (status === 'COMPLETED') return 'bg-emerald-500/20 border-emerald-300/40'
  if (status === 'EXPIRED') return 'bg-rose-500/20 border-rose-300/40'
  return 'bg-slate-500/20 border-slate-300/40'
}

function priorityBadgeClass(priority: string) {
  if (priority === 'HIGH') return 'bg-rose-500/20 text-rose-200 border-rose-300/40'
  if (priority === 'MEDIUM') return 'bg-amber-500/20 text-amber-200 border-amber-300/40'
  return 'bg-emerald-500/20 text-emerald-200 border-emerald-300/40'
}

async function loadPatientAdvices() {
  if (!patientIdQuery.value.trim()) return
  loading.value = true
  errorMsg.value = ''
  try {
    const data = await getPatientAdvices(patientIdQuery.value.trim())
    adviceList.value = Array.isArray(data) ? data : []
  } catch (error: any) {
    errorMsg.value = error.message || '加载建议失败'
  } finally {
    loading.value = false
  }
}

async function handleCreateAdvice() {
  if (adviceFormError.value) {
    errorMsg.value = adviceFormError.value
    return
  }
  submitAdviceLoading.value = true
  errorMsg.value = ''
  successMsg.value = ''
  try {
    await createAdvice({
      ...adviceForm.value,
      caseId: adviceForm.value.caseId?.trim() || undefined,
      validUntil: adviceForm.value.validUntil?.trim() || undefined
    })
    successMsg.value = '建议已下发'
    if (patientIdQuery.value === adviceForm.value.patientId) {
      await loadPatientAdvices()
    }
    adviceForm.value.content = ''
    adviceForm.value.caseId = ''
  } catch (error: any) {
    errorMsg.value = error.message || '建议下发失败'
  } finally {
    submitAdviceLoading.value = false
  }
}

async function handleAcknowledge(id: string) {
  errorMsg.value = ''
  try {
    await acknowledgeAdvice(id)
    await loadPatientAdvices()
  } catch (error: any) {
    errorMsg.value = error.message || '确认失败'
  }
}

async function handleCancelAdvice(id: string) {
  errorMsg.value = ''
  successMsg.value = ''
  try {
    await cancelAdvice(id)
    successMsg.value = '建议已取消'
    await loadPatientAdvices()
  } catch (error: any) {
    errorMsg.value = error.message || '取消失败'
  }
}

async function handleLoadFeedback(adviceId: string) {
  selectedAdviceId.value = adviceId
  errorMsg.value = ''
  try {
    const data = await getAdviceFeedback(adviceId)
    feedbackList.value = Array.isArray(data) ? data : []
  } catch (error: any) {
    errorMsg.value = error.message || '反馈加载失败'
  }
}

function startEditAdvice(item: AdviceItem) {
  editingAdvice.value = item
  editForm.value = {
    type: item.type,
    content: item.content || '',
    priority: item.priority
  }
}

function cancelEditAdvice() {
  editingAdvice.value = null
  editForm.value = { type: 'RETEST', content: '', priority: 'MEDIUM' }
}

async function handleUpdateAdvice() {
  if (!editingAdvice.value) return
  if (!editForm.value.content.trim()) {
    errorMsg.value = '建议内容不能为空'
    return
  }
  updateLoading.value = true
  errorMsg.value = ''
  successMsg.value = ''
  try {
    await updateAdvice(editingAdvice.value.id, {
      type: editForm.value.type,
      content: editForm.value.content.trim(),
      priority: editForm.value.priority
    })
    successMsg.value = '建议已更新'
    cancelEditAdvice()
    await loadPatientAdvices()
  } catch (error: any) {
    errorMsg.value = error.message || '更新失败'
  } finally {
    updateLoading.value = false
  }
}

async function handleSubmitFeedback() {
  if (feedbackFormError.value) {
    errorMsg.value = feedbackFormError.value
    return
  }
  submitFeedbackLoading.value = true
  errorMsg.value = ''
  successMsg.value = ''
  try {
    await submitFeedback({
      adviceId: feedbackForm.value.adviceId.trim(),
      status: feedbackForm.value.status,
      reason: feedbackForm.value.reason.trim() || undefined
    })
    successMsg.value = '反馈提交成功'
    if (selectedAdviceId.value === feedbackForm.value.adviceId.trim()) {
      await handleLoadFeedback(selectedAdviceId.value)
    }
    await loadPatientAdvices()
  } catch (error: any) {
    errorMsg.value = error.message || '反馈提交失败'
  } finally {
    submitFeedbackLoading.value = false
  }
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
    adviceForm.value.patientId = routePatientId
    loadPatientAdvices()
  }
}, { immediate: true })

onMounted(async () => {
  document.addEventListener('click', handleDropdownClickOutside)
  
  // Auto-load current patient from store
  if (patientStore.currentPatient?.patientId && !patientIdQuery.value) {
    patientIdQuery.value = patientStore.currentPatient.patientId
    adviceForm.value.patientId = patientStore.currentPatient.patientId
    await loadPatientAdvices()
  }
  
  try {
    const history: any = await getEcgHistory()
    allPatientList.value = Array.isArray(history) ? history : []
    allCaseList.value = Array.isArray(history) ? history : []
    const adviceIds = new Set<string>()
    for (const item of adviceList.value) {
      if (item?.id) adviceIds.add(item.id)
    }
    allAdviceIdList.value = Array.from(adviceIds)
  } catch (e) {
    console.error('Failed to load options:', e)
  }
})

onUnmounted(() => {
  document.removeEventListener('click', handleDropdownClickOutside)
})

const adviceTypes: AdviceType[] = ['RETEST', 'CONSULTATION', 'MEDICATION', 'LIFESTYLE']
const priorities: AdvicePriority[] = ['LOW', 'MEDIUM', 'HIGH']
const feedbackStatuses: FeedbackStatus[] = ['READ', 'EXECUTED', 'NOT_EXECUTED']
</script>

<template>
  <main class="mx-auto max-w-7xl px-4 py-6 sm:px-6 lg:px-8 w-full flex-1 space-y-6">
    <section class="glass-panel p-6 space-y-3">
      <h2 class="text-xl font-semibold text-white">建议下发与反馈</h2>
      <p class="text-sm text-slate-300">医生下发建议、患者反馈回流与执行状态查看。</p>
    </section>

    <div v-if="errorMsg" class="rounded-xl border border-rose-400/30 bg-rose-500/10 px-4 py-3 text-sm text-rose-100">{{ errorMsg }}</div>
    <div v-if="successMsg" class="rounded-xl border border-emerald-400/30 bg-emerald-500/10 px-4 py-3 text-sm text-emerald-100">{{ successMsg }}</div>

    <div class="grid gap-6 lg:grid-cols-2">
      <section class="glass-panel p-6">
        <h3 class="text-lg font-semibold text-white mb-4 flex items-center gap-2">
          <span class="inline-flex items-center justify-center w-8 h-8 rounded-full bg-emerald-500/20 text-emerald-100">
            <svg class="w-4 h-4" fill="none" stroke="currentColor" viewBox="0 0 24 24">
              <path stroke-linecap="round" stroke-linejoin="round" stroke-width="2" d="M12 6v6m0 0v6m0-6h6m-6 0H6"/>
            </svg>
          </span>
          下发建议
        </h3>
        <div class="space-y-4">
          <div class="grid gap-4 md:grid-cols-2">
            <div>
              <label class="text-xs text-slate-300 mb-1.5 block">患者编号</label>
              <div class="patient-select-wrapper relative">
                <div class="relative">
                  <input v-model="adviceForm.patientId" class="glass-input pr-8" placeholder="请输入患者编号" @focus="patientDropdownOpen = true" @click.stop="patientDropdownOpen = !patientDropdownOpen" />
                  <div class="absolute right-3 top-1/2 -translate-y-1/2 pointer-events-none">
                    <svg class="w-4 h-4 text-slate-400" :class="{ 'rotate-180': patientDropdownOpen }" fill="none" stroke="currentColor" viewBox="0 0 24 24">
                      <path stroke-linecap="round" stroke-linejoin="round" stroke-width="2" d="M19 9l-7 7-7-7"></path>
                    </svg>
                  </div>
                </div>
                <div v-if="patientDropdownOpen && patientOptions.length > 0" class="absolute z-50 mt-1 w-full max-h-60 overflow-y-auto rounded-lg border border-slate-700/40 bg-slate-900/95 backdrop-blur-sm shadow-xl">
                  <div v-for="item in patientOptions" :key="item" 
                    class="px-3 py-2 text-sm text-slate-300 hover:bg-cyan-400/15 hover:text-white cursor-pointer transition-colors"
                    :class="{ 'bg-cyan-400/20 text-white': item === adviceForm.patientId }"
                    @click="selectPatientFromDropdown(item)">
                    {{ item }}
                  </div>
                </div>
              </div>
            </div>
            <div>
              <label class="text-xs text-slate-300 mb-1.5 block">病例编号(可选)</label>
              <div class="case-select-wrapper relative">
                <div class="relative">
                  <input v-model="adviceForm.caseId" class="glass-input pr-8" placeholder="请输入病例编号" @focus="caseDropdownOpen = true" @click.stop="caseDropdownOpen = !caseDropdownOpen" />
                  <div class="absolute right-3 top-1/2 -translate-y-1/2 pointer-events-none">
                    <svg class="w-4 h-4 text-slate-400" :class="{ 'rotate-180': caseDropdownOpen }" fill="none" stroke="currentColor" viewBox="0 0 24 24">
                      <path stroke-linecap="round" stroke-linejoin="round" stroke-width="2" d="M19 9l-7 7-7-7"></path>
                    </svg>
                  </div>
                </div>
                <div v-if="caseDropdownOpen && caseOptions.length > 0" class="absolute z-50 mt-1 w-full max-h-60 overflow-y-auto rounded-lg border border-slate-700/40 bg-slate-900/95 backdrop-blur-sm shadow-xl">
                  <div v-for="item in caseOptions" :key="item" 
                    class="px-3 py-2 text-sm text-slate-300 hover:bg-cyan-400/15 hover:text-white cursor-pointer transition-colors"
                    :class="{ 'bg-cyan-400/20 text-white': item === adviceForm.caseId }"
                    @click="selectCaseFromDropdown(item)">
                    {{ item }}
                  </div>
                </div>
              </div>
            </div>
          </div>
          <div class="grid gap-4 md:grid-cols-2">
            <div>
              <label class="text-xs text-slate-300 mb-1.5 block">建议类型</label>
              <select v-model="adviceForm.type" class="glass-input">
                <option v-for="item in adviceTypes" :key="item" :value="item">{{ adviceTypeLabels[item] }}</option>
              </select>
            </div>
            <div>
              <label class="text-xs text-slate-300 mb-1.5 block">优先级</label>
              <select v-model="adviceForm.priority" class="glass-input">
                <option v-for="item in priorities" :key="item" :value="item">{{ priorityLabels[item] }}</option>
              </select>
            </div>
          </div>
          <div>
            <label class="text-xs text-slate-300 mb-1.5 block">有效期(可选)</label>
            <input v-model="adviceForm.validUntil" type="datetime-local" class="glass-input" />
          </div>
          <div>
            <label class="text-xs text-slate-300 mb-1.5 block">建议内容</label>
            <textarea v-model="adviceForm.content" rows="4" class="glass-input" placeholder="请填写建议内容..."></textarea>
          </div>
          <div class="flex justify-end pt-2">
            <button
              @click="handleCreateAdvice"
              :disabled="submitAdviceLoading"
              class="glass-btn-primary text-sm disabled:cursor-not-allowed disabled:opacity-50 px-8"
            >
              {{ submitAdviceLoading ? '提交中...' : '提交建议' }}
            </button>
          </div>
        </div>
      </section>

      <section class="glass-panel p-6">
        <div class="flex flex-wrap items-center justify-between gap-4 mb-4">
          <h3 class="text-lg font-semibold text-white flex items-center gap-2">
            <span class="inline-flex items-center justify-center w-8 h-8 rounded-full bg-cyan-500/20 text-cyan-100">
              <svg class="w-4 h-4" fill="none" stroke="currentColor" viewBox="0 0 24 24">
                <path stroke-linecap="round" stroke-linejoin="round" stroke-width="2" d="M9 5H7a2 2 0 00-2 2v12a2 2 0 002 2h10a2 2 0 002-2V7a2 2 0 00-2-2h-2M9 5a2 2 0 002 2h2a2 2 0 002-2M9 5a2 2 0 012-2h2a2 2 0 012 2"/>
              </svg>
            </span>
            查询建议
          </h3>
          <div class="flex flex-wrap items-center gap-2 w-full sm:w-auto">
            <div class="query-patient-select-wrapper relative flex-1 sm:w-[240px]">
              <div class="relative">
                <input v-model="patientIdQuery" class="glass-input w-full pr-8" placeholder="输入患者编号查询建议" @focus="queryPatientDropdownOpen = true" @click.stop="queryPatientDropdownOpen = !queryPatientDropdownOpen" />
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
            <button @click="loadPatientAdvices" class="glass-btn-primary text-sm">查询</button>
          </div>
        </div>

        <div v-if="loading" class="text-sm text-slate-300 py-10 text-center">加载中...</div>
        <div v-else class="space-y-3 max-h-[500px] overflow-y-auto">
          <div
            v-for="item in adviceList"
            :key="item.id"
            class="rounded-xl border border-slate-700/40 bg-slate-900/30 p-4"
          >
            <div class="flex items-start justify-between mb-3">
              <div class="flex items-center gap-2">
                <span class="text-xs font-mono text-slate-400">{{ item.id }}</span>
              </div>
              <span :class="['text-xs px-2 py-0.5 rounded border', adviceStatusBadgeClass(item.status)]">
                {{ adviceStatusLabels[item.status] || item.status }}
              </span>
            </div>
            <div class="flex items-center gap-2 mb-2">
              <span class="text-sm font-medium text-white">{{ adviceTypeLabels[item.type] || item.type }}</span>
              <span :class="['text-xs px-2 py-0.5 rounded border', priorityBadgeClass(item.priority)]">
                优先级: {{ priorityLabels[item.priority] || item.priority }}
              </span>
            </div>
            <p class="text-sm text-slate-300 mb-3">{{ item.content }}</p>
            <div class="flex items-center justify-between">
              <div class="text-xs text-slate-400">
                创建时间: {{ item.createdAt }}
              </div>
              <div class="flex gap-2">
                <button 
                  v-if="item.status === 'PENDING' || item.status === 'ACKNOWLEDGED'"
                  @click="startEditAdvice(item)" 
                  class="rounded-lg border border-cyan-300/40 px-3 py-1.5 text-xs text-cyan-100 hover:bg-cyan-400/15"
                >
                  编辑
                </button>
                <button 
                  v-if="item.status === 'PENDING'"
                  @click="handleAcknowledge(item.id)" 
                  class="rounded-lg border border-emerald-300/40 px-3 py-1.5 text-xs text-emerald-100 hover:bg-emerald-400/15"
                >
                  确认
                </button>
                <button 
                  v-if="item.status === 'PENDING' || item.status === 'ACKNOWLEDGED'"
                  @click="handleCancelAdvice(item.id)" 
                  class="rounded-lg border border-rose-300/40 px-3 py-1.5 text-xs text-rose-100 hover:bg-rose-400/15"
                >
                  取消
                </button>
              </div>
            </div>
          </div>
          <div v-if="!adviceList.length" class="text-slate-400 text-center py-10">暂无数据</div>
        </div>
      </section>
    </div>

    <div v-if="selectedAdviceId" class="grid gap-6 lg:grid-cols-2">
      <section class="glass-panel p-6">
        <h3 class="text-lg font-semibold text-white mb-4 flex items-center gap-2">
          <span class="inline-flex items-center justify-center w-8 h-8 rounded-full bg-amber-500/20 text-amber-100">
            <svg class="w-4 h-4" fill="none" stroke="currentColor" viewBox="0 0 24 24">
              <path stroke-linecap="round" stroke-linejoin="round" stroke-width="2" d="M8 10h.01M12 10h.01M16 10h.01M9 16H5a2 2 0 01-2-2V6a2 2 0 012-2h14a2 2 0 012 2v8a2 2 0 01-2 2h-5l-5 5v-5z"/>
            </svg>
          </span>
          反馈详情 (建议编号: {{ selectedAdviceId }})
        </h3>
        <div class="mb-4 flex flex-wrap items-center gap-2">
          <select v-model="feedbackStatusFilter" class="glass-input w-full sm:w-[160px]">
            <option value="ALL">全部状态</option>
            <option v-for="item in feedbackStatuses" :key="item" :value="item">{{ feedbackStatusLabels[item] }}</option>
          </select>
          <select v-model="feedbackSortOrder" class="glass-input w-full sm:w-[160px]">
            <option value="DESC">时间倒序</option>
            <option value="ASC">时间正序</option>
          </select>
        </div>
        <div class="space-y-3 max-h-[400px] overflow-y-auto">
          <div
            v-for="item in filteredFeedbackList"
            :key="item.id"
            class="rounded-xl border border-slate-700/40 bg-slate-900/30 p-4"
          >
            <div class="flex items-center justify-between mb-2">
              <span :class="[
                'text-sm font-medium',
                item.status === 'EXECUTED' ? 'text-emerald-200' : item.status === 'NOT_EXECUTED' ? 'text-rose-200' : 'text-cyan-200'
              ]">
                {{ feedbackStatusLabels[item.status] || item.status }}
              </span>
              <span class="text-xs text-slate-400">{{ item.createdAt }}</span>
            </div>
            <div class="text-sm text-slate-300">
              原因: {{ item.reason || '-' }}
            </div>
          </div>
          <div v-if="!filteredFeedbackList.length" class="text-slate-400 text-center py-8">暂无反馈</div>
        </div>
      </section>

      <section class="glass-panel p-6">
        <h3 class="text-lg font-semibold text-white mb-4 flex items-center gap-2">
          <span class="inline-flex items-center justify-center w-8 h-8 rounded-full bg-purple-500/20 text-purple-100">
            <svg class="w-4 h-4" fill="none" stroke="currentColor" viewBox="0 0 24 24">
              <path stroke-linecap="round" stroke-linejoin="round" stroke-width="2" d="M11 5H6a2 2 0 00-2 2v11a2 2 0 002 2h11a2 2 0 002-2v-5m-1.414-9.414a2 2 0 112.828 2.828L11.828 15H9v-2.828l8.586-8.586z"/>
            </svg>
          </span>
          提交患者反馈
        </h3>
        <div class="space-y-4">
          <div>
            <label class="text-xs text-slate-300 mb-1.5 block">建议编号</label>
            <div class="advice-id-select-wrapper relative">
              <div class="relative">
                <input v-model="feedbackForm.adviceId" class="glass-input pr-8" placeholder="请输入建议编号" @focus="adviceIdDropdownOpen = true" @click.stop="adviceIdDropdownOpen = !adviceIdDropdownOpen" />
                <div class="absolute right-3 top-1/2 -translate-y-1/2 pointer-events-none">
                  <svg class="w-4 h-4 text-slate-400" :class="{ 'rotate-180': adviceIdDropdownOpen }" fill="none" stroke="currentColor" viewBox="0 0 24 24">
                    <path stroke-linecap="round" stroke-linejoin="round" stroke-width="2" d="M19 9l-7 7-7-7"></path>
                  </svg>
                </div>
              </div>
              <div v-if="adviceIdDropdownOpen && adviceIdOptions.length > 0" class="absolute z-50 mt-1 w-full max-h-60 overflow-y-auto rounded-lg border border-slate-700/40 bg-slate-900/95 backdrop-blur-sm shadow-xl">
                <div v-for="item in adviceIdOptions" :key="item" 
                  class="px-3 py-2 text-sm text-slate-300 hover:bg-cyan-400/15 hover:text-white cursor-pointer transition-colors"
                  :class="{ 'bg-cyan-400/20 text-white': item === feedbackForm.adviceId }"
                  @click="selectAdviceIdFromDropdown(item)">
                  {{ item }}
                </div>
              </div>
            </div>
          </div>
          <div>
            <label class="text-xs text-slate-300 mb-1.5 block">反馈状态</label>
            <select v-model="feedbackForm.status" class="glass-input">
              <option v-for="item in feedbackStatuses" :key="item" :value="item">{{ feedbackStatusLabels[item] }}</option>
            </select>
          </div>
          <div>
            <label class="text-xs text-slate-300 mb-1.5 block">原因/备注(可选)</label>
            <textarea v-model="feedbackForm.reason" rows="4" class="glass-input" placeholder="请填写原因或备注..."></textarea>
          </div>
          <div class="flex justify-end pt-2">
            <button
              @click="handleSubmitFeedback"
              :disabled="submitFeedbackLoading"
              class="glass-btn-primary text-sm disabled:cursor-not-allowed disabled:opacity-50 px-8"
            >
              {{ submitFeedbackLoading ? '提交中...' : '提交反馈' }}
            </button>
          </div>
        </div>
      </section>
    </div>

    <div v-if="editingAdvice" class="fixed inset-0 z-50 flex items-center justify-center bg-black/50 backdrop-blur-sm">
      <div class="glass-panel p-6 max-w-md w-full mx-4">
        <h3 class="text-lg font-semibold text-white mb-4">编辑建议</h3>
        <div class="space-y-3">
          <div>
            <label class="text-xs text-slate-300 mb-1.5 block">建议编号</label>
            <input :value="editingAdvice.id" class="glass-input" readonly />
          </div>
          <div>
            <label class="text-xs text-slate-300 mb-1.5 block">患者编号</label>
            <input :value="editingAdvice.patientId" class="glass-input" readonly />
          </div>
          <div>
            <label class="text-xs text-slate-300 mb-1.5 block">建议类型</label>
            <select v-model="editForm.type" class="glass-input">
              <option v-for="item in adviceTypes" :key="item" :value="item">{{ adviceTypeLabels[item] }}</option>
            </select>
          </div>
          <div>
            <label class="text-xs text-slate-300 mb-1.5 block">优先级</label>
            <select v-model="editForm.priority" class="glass-input">
              <option v-for="item in priorities" :key="item" :value="item">{{ priorityLabels[item] }}</option>
            </select>
          </div>
          <div>
            <label class="text-xs text-slate-300 mb-1.5 block">建议内容</label>
            <textarea v-model="editForm.content" rows="4" class="glass-input" placeholder="请填写建议内容..."></textarea>
          </div>
        </div>
        <div class="flex gap-3 justify-end mt-6">
          <button @click="cancelEditAdvice" class="glass-btn text-sm">取消</button>
          <button
            @click="handleUpdateAdvice"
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
