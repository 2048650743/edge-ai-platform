<script setup lang="ts">
import { computed } from 'vue'
import { usePatientStore, type PatientInfo } from '../../stores/patientStore'
import { Calendar, User, FileText, Users, Eye, Stethoscope } from 'lucide-vue-next'

const patientStore = usePatientStore()

const props = defineProps<{
  patient: PatientInfo | null
}>()

const emit = defineEmits<{
  (e: 'view-details'): void
}>()

const formattedAdmitDate = computed(() => {
  if (!props.patient) return '-'
  const date = new Date(props.patient.admitDate)
  return date.toLocaleDateString('zh-CN')
})

const riskIndicator = computed(() => {
  const stats = patientStore.statisticsCache
  if (!stats || stats.totalTests === 0) return { color: 'slate', label: '待评估' }

  const highRiskRatio = stats.highRiskCount / stats.totalTests
  if (highRiskRatio > 0.3) return { color: 'rose', label: '高风险' }
  if (stats.mediumRiskCount > 0) return { color: 'amber', label: '中风险' }
  return { color: 'emerald', label: '低风险' }
})
</script>

<template>
  <div v-if="patient" class="space-y-4">
    <div class="glass-panel p-4">
      <div class="grid gap-4 md:grid-cols-[1fr_auto]">
        <div class="flex flex-col gap-4">
          <div class="flex items-center gap-4">
            <div class="h-16 w-16 rounded-full border-2 border-cyan-500/40 bg-gradient-to-br from-cyan-500/20 to-slate-700/40 flex items-center justify-center flex-shrink-0">
              <User class="h-8 w-8 text-cyan-300" />
            </div>
            <div>
              <p class="text-xs text-slate-400">患者编号</p>
              <p class="font-mono text-sm font-semibold text-white">{{ patient.patientId }}</p>
            </div>
          </div>

          <div class="grid gap-3 sm:grid-cols-2 lg:grid-cols-3">
            <div class="flex items-center gap-2">
              <User class="h-4 w-4 text-slate-400 flex-shrink-0" />
              <div class="min-w-0">
                <p class="text-xs text-slate-400">姓名</p>
                <p class="text-sm font-semibold text-white truncate">{{ patient.name }}</p>
              </div>
            </div>
            <div class="flex items-center gap-2">
              <Calendar class="h-4 w-4 text-slate-400 flex-shrink-0" />
              <div class="min-w-0">
                <p class="text-xs text-slate-400">年龄 / 性别</p>
                <p class="text-sm font-semibold text-white whitespace-nowrap">{{ patientStore.getFormattedAge(patient.age) }} / {{ patientStore.getGenderLabel(patient.gender) }}</p>
              </div>
            </div>
            <div class="flex items-center gap-2">
              <Stethoscope class="h-4 w-4 text-slate-400 flex-shrink-0" />
              <div class="min-w-0">
                <p class="text-xs text-slate-400">科室</p>
                <p class="text-sm font-semibold text-white truncate">{{ patient.department }}</p>
              </div>
            </div>
            <div class="flex items-center gap-2">
              <FileText class="h-4 w-4 text-slate-400 flex-shrink-0" />
              <div class="min-w-0">
                <p class="text-xs text-slate-400">入院日期</p>
                <p class="text-sm font-semibold text-white whitespace-nowrap">{{ formattedAdmitDate }}</p>
              </div>
            </div>
          </div>
        </div>

        <div class="flex items-center justify-center rounded-lg border border-slate-700/40 bg-gradient-to-br from-slate-900/50 to-slate-800/30 p-4 flex-shrink-0">
          <div class="text-center">
            <div
              class="mx-auto mb-2 flex h-16 w-16 items-center justify-center rounded-full text-2xl font-bold"
              :class="{
                'bg-rose-500/20 text-rose-300': riskIndicator.color === 'rose',
                'bg-amber-500/20 text-amber-300': riskIndicator.color === 'amber',
                'bg-emerald-500/20 text-emerald-300': riskIndicator.color === 'emerald',
                'bg-slate-500/20 text-slate-300': riskIndicator.color === 'slate'
              }"
            >
              {{ patientStore.statisticsCache?.totalTests || 0 }}
            </div>
            <p class="text-xs text-slate-400">诊断次数</p>
            <p
              class="mt-2 text-sm font-semibold"
              :class="{
                'text-rose-300': riskIndicator.color === 'rose',
                'text-amber-300': riskIndicator.color === 'amber',
                'text-emerald-300': riskIndicator.color === 'emerald',
                'text-slate-300': riskIndicator.color === 'slate'
              }"
            >
              {{ riskIndicator.label }}
            </p>
          </div>
        </div>
      </div>

      <div class="mt-4 flex justify-end">
        <button class="glass-btn text-sm" @click="emit('view-details')">
          <span class="inline-flex items-center gap-2">
            <Eye class="h-4 w-4" />
            查看患者档案
          </span>
        </button>
      </div>
    </div>

    <div class="glass-panel p-4">
      <div class="mb-3 flex items-center gap-2">
        <Users class="h-4 w-4 text-emerald-400" />
        <h4 class="text-sm font-semibold text-white">诊断摘要</h4>
      </div>
      <p class="text-sm text-slate-300">{{ patientStore.getDiagnosisSummary() }}</p>
      <div v-if="patientStore.statisticsCache && patientStore.statisticsCache.totalTests > 0" class="mt-3 grid gap-2 grid-cols-3">
        <div class="rounded border border-emerald-500/20 bg-emerald-500/10 px-2 py-1 text-center">
          <p class="text-xs text-emerald-300">低风险</p>
          <p class="text-lg font-semibold text-emerald-200">{{ patientStore.statisticsCache.normalCount }}</p>
        </div>
        <div class="rounded border border-amber-500/20 bg-amber-500/10 px-2 py-1 text-center">
          <p class="text-xs text-amber-300">中风险</p>
          <p class="text-lg font-semibold text-amber-200">{{ patientStore.statisticsCache.mediumRiskCount }}</p>
        </div>
        <div class="rounded border border-rose-500/20 bg-rose-500/10 px-2 py-1 text-center">
          <p class="text-xs text-rose-300">高风险</p>
          <p class="text-lg font-semibold text-rose-200">{{ patientStore.statisticsCache.highRiskCount }}</p>
        </div>
      </div>
    </div>
  </div>

  <div v-else class="glass-panel p-8 text-center">
    <Users class="mx-auto h-12 w-12 text-slate-500" />
    <p class="mt-3 text-sm text-slate-400">请先选择患者</p>
  </div>
</template>
