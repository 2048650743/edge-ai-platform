<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { acknowledgeAdvice, batchProcessAdvice, cancelAdvice, completeFollowup, cancelFollowup, getPatientAdvices, getPatientFollowups, getWorklist } from '../../api/advice'
import { message } from '../../utils/message'
import { getDiagnosisLabel, getFollowupLabel } from '../../utils/diagnosis'
import { ChevronDown, ChevronUp, Loader2, CheckCircle2, XCircle, AlertTriangle, Clock, Shield } from 'lucide-vue-next'

const loading = ref(false)
const errorMsg = ref('')

const filters = ref({
  status: '',
  riskLevel: ''
})

const worklist = ref<any[]>([])
const expandedPatientId = ref('')
const detailLoading = ref('')
const patientAdvices = ref<Record<string, any[]>>({})
const patientFollowups = ref<Record<string, any[]>>({})

const riskLabels: Record<string, string> = {
  HIGH: '高风险',
  MEDIUM: '中风险',
  LOW: '低风险',
  UNKNOWN: '未评估'
}

const adviceStatusLabels: Record<string, string> = {
  PENDING: '待处理',
  ACKNOWLEDGED: '已确认',
  COMPLETED: '已完成',
  EXPIRED: '已过期'
}

const followupStatusLabels: Record<string, string> = {
  SCHEDULED: '待执行',
  COMPLETED: '已完成',
  CANCELLED: '已取消'
}

async function loadWorklist() {
  loading.value = true
  errorMsg.value = ''
  try {
    const data = await getWorklist({
      status: filters.value.status || undefined,
      riskLevel: filters.value.riskLevel || undefined,
      page: 0,
      size: 50
    })
    worklist.value = Array.isArray(data) ? data : []
  } catch (error: any) {
    errorMsg.value = error.message || '任务看板加载失败'
  } finally {
    loading.value = false
  }
}

async function toggleExpand(item: any) {
  const pid = item.patientId
  if (expandedPatientId.value === pid) {
    expandedPatientId.value = ''
    return
  }
  expandedPatientId.value = pid
  await loadPatientDetails(pid)
}

async function loadPatientDetails(patientId: string) {
  detailLoading.value = patientId
  try {
    const [advices, followups] = await Promise.all([
      getPatientAdvices(patientId, { page: 0, size: 100 }).catch(() => []),
      getPatientFollowups(patientId, { page: 0, size: 100 }).catch(() => []),
    ])
    patientAdvices.value[patientId] = Array.isArray(advices) ? advices : []
    patientFollowups.value[patientId] = Array.isArray(followups) ? followups : []
  } catch (e) {
    console.warn('Failed to load patient details:', e)
  } finally {
    detailLoading.value = ''
  }
}

async function handleAcknowledgeAdvice(adviceId: string, patientId: string) {
  try {
    await acknowledgeAdvice(adviceId)
    message.success('建议已确认')
    await loadPatientDetails(patientId)
    await loadWorklist()
  } catch (err: any) {
    message.error(err.message || '确认失败')
  }
}

async function handleCancelAdvice(adviceId: string, patientId: string) {
  try {
    await cancelAdvice(adviceId)
    message.success('建议已取消')
    await loadPatientDetails(patientId)
    await loadWorklist()
  } catch (err: any) {
    message.error(err.message || '取消失败')
  }
}

async function handleCompleteFollowup(followupId: string, patientId: string) {
  try {
    await completeFollowup(followupId)
    message.success('随访已完成')
    await loadPatientDetails(patientId)
    await loadWorklist()
  } catch (err: any) {
    message.error(err.message || '完成失败')
  }
}

async function handleCancelFollowup(followupId: string, patientId: string) {
  try {
    await cancelFollowup(followupId)
    message.success('随访已取消')
    await loadPatientDetails(patientId)
    await loadWorklist()
  } catch (err: any) {
    message.error(err.message || '取消失败')
  }
}

function getRiskClass(riskLevel: string) {
  if (riskLevel === 'HIGH') return 'text-rose-300 font-medium'
  if (riskLevel === 'MEDIUM') return 'text-amber-300'
  if (riskLevel === 'UNKNOWN') return 'text-slate-400'
  return 'text-emerald-300'
}

function getAdviceStatusClass(status: string) {
  if (status === 'COMPLETED') return 'text-emerald-300'
  if (status === 'ACKNOWLEDGED') return 'text-cyan-300'
  if (status === 'EXPIRED') return 'text-rose-300'
  return 'text-amber-300'
}

function getFollowupStatusClass(status: string) {
  if (status === 'COMPLETED') return 'text-emerald-300'
  if (status === 'CANCELLED') return 'text-rose-300'
  return 'text-purple-300'
}

function getPriorityClass(priority: string) {
  if (priority === 'HIGH') return 'text-rose-300'
  if (priority === 'MEDIUM') return 'text-amber-300'
  return 'text-emerald-300'
}

function formatTime(time: string) {
  if (!time) return '-'
  try {
    return new Date(time).toLocaleString('zh-CN', { month: '2-digit', day: '2-digit', hour: '2-digit', minute: '2-digit' })
  } catch { return time }
}

onMounted(() => {
  loadWorklist()
})
</script>

<template>
  <main class="mx-auto max-w-7xl px-2 py-4 sm:px-6 lg:px-8 sm:py-8 w-full flex-1 space-y-6">
    <section class="glass-panel p-4 sm:p-6 space-y-2">
      <h2 class="text-xl font-semibold text-white">医生任务看板</h2>
      <p class="text-sm text-slate-300">点击患者行查看详情，就地处理建议与随访。</p>
    </section>

    <div v-if="errorMsg" class="rounded-xl border border-rose-400/30 bg-rose-500/10 px-4 py-3 text-sm text-rose-100">{{ errorMsg }}</div>

    <!-- 筛选栏 -->
    <section class="glass-panel p-4 sm:p-6 space-y-4">
      <div class="flex flex-wrap items-center gap-3">
        <select v-model="filters.status" class="glass-input w-full sm:w-[180px]">
          <option value="">全部状态</option>
          <option value="PENDING">待处理</option>
          <option value="COMPLETED">已完成</option>
        </select>
        <select v-model="filters.riskLevel" class="glass-input w-full sm:w-[180px]">
          <option value="">全部风险</option>
          <option value="HIGH">高风险</option>
          <option value="MEDIUM">中风险</option>
          <option value="LOW">低风险</option>
        </select>
        <button @click="loadWorklist" class="glass-btn-primary text-sm">筛选</button>
        <span class="text-xs text-slate-400">共 {{ worklist.length }} 位患者</span>
      </div>

      <!-- 患者列表 -->
      <div v-if="loading" class="text-sm text-slate-300 py-8 text-center">加载中...</div>
      <div v-else-if="!worklist.length" class="text-sm text-slate-400 py-8 text-center">暂无待办任务</div>
      <div v-else class="space-y-2">
        <div v-for="item in worklist" :key="item.patientId" class="rounded-xl border border-slate-700/40 bg-slate-900/30 overflow-hidden">
          <!-- 患者行 -->
          <div
            class="flex items-center gap-4 px-4 py-3 cursor-pointer hover:bg-white/5 transition-colors"
            @click="toggleExpand(item)"
          >
            <div class="flex-shrink-0">
              <component :is="expandedPatientId === item.patientId ? ChevronUp : ChevronDown" class="h-4 w-4 text-slate-400" />
            </div>
            <div class="flex-1 min-w-0 grid grid-cols-2 sm:grid-cols-5 gap-2 items-center">
              <div class="font-medium text-white">{{ item.patientName || '未知患者' }}（{{ item.patientId }}）</div>
              <div :class="getRiskClass(item.riskLevel)">{{ riskLabels[item.riskLevel] || item.riskLevel }}</div>
              <div>
                <span v-if="item.pendingAdviceCount > 0" class="inline-flex items-center gap-1 rounded-md bg-amber-400/15 px-2 py-0.5 text-xs text-amber-300">
                  <AlertTriangle class="h-3 w-3" /> {{ item.pendingAdviceCount }} 建议
                </span>
                <span v-else class="text-xs text-slate-500">无待办建议</span>
              </div>
              <div>
                <span v-if="item.pendingFollowupCount > 0" class="inline-flex items-center gap-1 rounded-md bg-purple-400/15 px-2 py-0.5 text-xs text-purple-300">
                  <Clock class="h-3 w-3" /> {{ item.pendingFollowupCount }} 随访
                </span>
                <span v-else class="text-xs text-slate-500">无待办随访</span>
              </div>
              <div class="text-xs text-slate-500 hidden sm:block">{{ item.latestCaseId || '-' }}</div>
            </div>
          </div>

          <!-- 展开详情 -->
          <div v-if="expandedPatientId === item.patientId" class="border-t border-slate-700/40 px-4 py-4 space-y-4 bg-slate-900/20">
            <div v-if="detailLoading === item.patientId" class="text-sm text-slate-400 py-4 text-center">加载详情中...</div>
            <template v-else>
              <!-- 医嘱建议 -->
              <div>
                <h4 class="text-sm font-medium text-slate-300 mb-2 flex items-center gap-2">
                  <AlertTriangle class="h-4 w-4 text-amber-400" /> 医嘱建议
                </h4>
                <div v-if="!patientAdvices[item.patientId]?.length" class="text-xs text-slate-500 pl-6">暂无建议</div>
                <div v-else class="space-y-2 pl-6">
                  <div v-for="advice in patientAdvices[item.patientId]" :key="advice.id"
                    class="flex items-start gap-3 rounded-lg border border-white/5 bg-white/5 p-3">
                    <div class="flex-1 min-w-0">
                      <div class="flex items-center gap-2 flex-wrap">
                        <span class="text-xs px-2 py-0.5 rounded-md"
                          :class="{
                            'bg-amber-500/20 text-amber-200': advice.type === 'MEDICATION',
                            'bg-cyan-500/20 text-cyan-200': advice.type === 'RETEST',
                            'bg-purple-500/20 text-purple-200': advice.type === 'CONSULTATION',
                            'bg-emerald-500/20 text-emerald-200': advice.type === 'LIFESTYLE'
                          }">{{ advice.type }}</span>
                        <span class="text-xs" :class="getPriorityClass(advice.priority)">优先级: {{ advice.priority }}</span>
                        <span class="text-xs" :class="getAdviceStatusClass(advice.status)">{{ adviceStatusLabels[advice.status] || advice.status }}</span>
                        <span class="text-[10px] text-slate-500">{{ formatTime(advice.createdAt) }}</span>
                      </div>
                      <p class="mt-1.5 text-sm text-slate-300 whitespace-pre-wrap">{{ advice.content }}</p>
                    </div>
                    <div v-if="advice.status === 'PENDING' || advice.status === 'ACKNOWLEDGED'" class="flex-shrink-0 flex gap-1.5">
                      <button
                        v-if="advice.status === 'PENDING'"
                        @click.stop="handleAcknowledgeAdvice(advice.id, item.patientId)"
                        class="rounded-lg border border-emerald-300/40 px-3 py-1.5 text-xs text-emerald-100 hover:bg-emerald-400/15 transition-colors"
                      >确认</button>
                      <button
                        @click.stop="handleCancelAdvice(advice.id, item.patientId)"
                        class="rounded-lg border border-rose-300/40 px-3 py-1.5 text-xs text-rose-100 hover:bg-rose-400/15 transition-colors"
                      >取消</button>
                    </div>
                  </div>
                </div>
              </div>

              <!-- 随访计划 -->
              <div>
                <h4 class="text-sm font-medium text-slate-300 mb-2 flex items-center gap-2">
                  <Clock class="h-4 w-4 text-purple-400" /> 随访计划
                </h4>
                <div v-if="!patientFollowups[item.patientId]?.length" class="text-xs text-slate-500 pl-6">暂无随访</div>
                <div v-else class="space-y-2 pl-6">
                  <div v-for="followup in patientFollowups[item.patientId]" :key="followup.id"
                    class="flex items-start gap-3 rounded-lg border border-white/5 bg-white/5 p-3">
                    <div class="flex-1 min-w-0">
                      <div class="flex items-center gap-2 flex-wrap">
                        <span class="text-xs px-2 py-0.5 rounded-md bg-purple-500/20 text-purple-200">{{ followup.title }}</span>
                        <span class="text-xs" :class="getFollowupStatusClass(followup.status)">{{ followupStatusLabels[followup.status] || followup.status }}</span>
                        <span v-if="followup.scheduledAt" class="text-[10px] text-slate-500">计划: {{ formatTime(followup.scheduledAt) }}</span>
                      </div>
                      <p v-if="followup.description" class="mt-1.5 text-sm text-slate-300 whitespace-pre-wrap">{{ followup.description }}</p>
                    </div>
                    <div v-if="followup.status === 'SCHEDULED'" class="flex-shrink-0 flex gap-1.5">
                      <button
                        @click.stop="handleCompleteFollowup(followup.id, item.patientId)"
                        class="rounded-lg border border-emerald-300/40 px-3 py-1.5 text-xs text-emerald-100 hover:bg-emerald-400/15 transition-colors"
                      >完成</button>
                      <button
                        @click.stop="handleCancelFollowup(followup.id, item.patientId)"
                        class="rounded-lg border border-rose-300/40 px-3 py-1.5 text-xs text-rose-100 hover:bg-rose-400/15 transition-colors"
                      >取消</button>
                    </div>
                  </div>
                </div>
              </div>
            </template>
          </div>
        </div>
      </div>
    </section>
  </main>
</template>
