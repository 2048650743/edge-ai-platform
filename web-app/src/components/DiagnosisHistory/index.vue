<script setup lang="ts">
import { computed } from 'vue'
import { usePatientStore, type DiagnosisRecord } from '../../stores/patientStore'
import { getDiagnosisLabel } from '../../utils/diagnosis'
import { TrendingDown, TrendingUp, AlertTriangle, CheckCircle2, Clock } from 'lucide-vue-next'

const patientStore = usePatientStore()

const diagnosticHistory = computed(() => patientStore.diagnosisHistory)

function formatTime(timestamp: string): string {
  const date = new Date(timestamp)
  const now = new Date()
  const diffMs = now.getTime() - date.getTime()
  const diffMins = Math.floor(diffMs / 60000)
  const diffHours = Math.floor(diffMs / 3600000)
  const diffDays = Math.floor(diffMs / 86400000)

  if (diffMins < 60) return `${diffMins} 分钟前`
  if (diffHours < 24) return `${diffHours} 小时前`
  if (diffDays < 30) return `${diffDays} 天前`
  return date.toLocaleDateString('zh-CN')
}

function getRiskColor(riskLevel: string): string {
  const colorMap: Record<string, string> = {
    HIGH: 'rose',
    MEDIUM: 'amber',
    LOW: 'emerald'
  }
  return colorMap[riskLevel] || 'slate'
}

function getRiskLabel(riskLevel: string): string {
  const labelMap: Record<string, string> = {
    HIGH: '高风险',
    MEDIUM: '中风险',
    LOW: '低风险'
  }
  return labelMap[riskLevel] || '未知'
}

function getRiskIcon(riskLevel: string) {
  const iconMap: Record<string, any> = {
    HIGH: AlertTriangle,
    MEDIUM: TrendingUp,
    LOW: CheckCircle2
  }
  return iconMap[riskLevel] || Clock
}

function getRecommendation(record: DiagnosisRecord): string {
  const effectiveRisk = record.finalRiskLevel || record.riskLevel
  if (record.rejected) {
    return '信号质量不满足分析要求，建议重新采集更清晰的心电波形。'
  }
  if (effectiveRisk === 'HIGH') {
    return '检测到高风险节律异常，建议立即复核并结合临床进一步处置。'
  }
  if (effectiveRisk === 'MEDIUM') {
    return '检测到中风险异常，建议在 24 小时内完成复查与评估。'
  }
  return '当前未见高风险模式，建议持续常规监测。'
}
</script>

<template>
  <div class="space-y-3">
    <div v-if="diagnosticHistory.length > 0" class="space-y-3">
      <div
        v-for="(record, index) in diagnosticHistory"
        :key="record.requestId"
        class="glass-panel overflow-hidden transition hover:border-slate-600/60 p-4"
      >
        <div class="flex items-start justify-between mb-3">
          <div class="flex items-center gap-2">
            <component
              :is="getRiskIcon(record.finalRiskLevel || record.riskLevel)"
              :class="{
                'h-5 w-5': true,
                'text-rose-400': getRiskColor(record.finalRiskLevel || record.riskLevel) === 'rose',
                'text-amber-400': getRiskColor(record.finalRiskLevel || record.riskLevel) === 'amber',
                'text-emerald-400': getRiskColor(record.finalRiskLevel || record.riskLevel) === 'emerald',
                'text-slate-400': getRiskColor(record.finalRiskLevel || record.riskLevel) === 'slate'
              }"
            />
            <div>
              <p class="text-sm font-semibold text-white">#{{ index + 1 }} - {{ record.requestId.slice(0, 8).toUpperCase() }}</p>
              <p v-if="record.finalClass && record.finalClass !== record.predictedClass" class="text-[10px] text-amber-300">已纠正</p>
              <p class="text-xs text-slate-400 mt-0.5">{{ formatTime(record.timestamp) }} · {{ new Date(record.timestamp).toLocaleTimeString('zh-CN') }}</p>
            </div>
          </div>
          <div
            class="inline-flex items-center gap-1 rounded-full px-2.5 py-1 text-xs font-semibold"
            :class="{
              'bg-rose-500/20 text-rose-300': getRiskColor(record.finalRiskLevel || record.riskLevel) === 'rose',
              'bg-amber-500/20 text-amber-300': getRiskColor(record.finalRiskLevel || record.riskLevel) === 'amber',
              'bg-emerald-500/20 text-emerald-300': getRiskColor(record.finalRiskLevel || record.riskLevel) === 'emerald',
              'bg-slate-500/20 text-slate-300': getRiskColor(record.finalRiskLevel || record.riskLevel) === 'slate'
            }"
          >
            {{ getRiskLabel(record.finalRiskLevel || record.riskLevel) }}
          </div>
        </div>

        <div class="grid gap-2 md:grid-cols-4 mb-3 p-3 rounded-lg bg-slate-900/40 border border-slate-700/30">
          <div>
            <p class="text-xs text-slate-400">诊断分类</p>
            <p class="text-sm font-semibold text-white mt-0.5">{{ getDiagnosisLabel(record.finalLabel || record.predictedLabel, record.finalClass || record.predictedClass) }}</p>
            <p v-if="record.finalClass && record.finalClass !== record.predictedClass" class="text-[10px] text-amber-300 mt-0.5">已纠正</p>
          </div>
          <div>
            <p class="text-xs text-slate-400">预测类别</p>
            <p class="text-sm font-mono font-semibold text-cyan-300 mt-0.5">{{ record.finalClass || record.predictedClass }}</p>
          </div>
          <div>
            <p class="text-xs text-slate-400">置信度</p>
            <p class="text-sm font-semibold text-cyan-200 mt-0.5">{{ (record.confidence * 100).toFixed(1) }}%</p>
          </div>
          <div>
            <p class="text-xs text-slate-400">质量状态</p>
            <p class="text-sm font-semibold mt-0.5" :class="record.rejected ? 'text-rose-300' : 'text-emerald-300'">
              {{ record.rejected ? '待复核' : '可用' }}
            </p>
          </div>
        </div>

        <div class="p-3 rounded-lg bg-gradient-to-r from-blue-500/10 to-cyan-500/10 border border-blue-400/20 mb-3">
          <p class="text-xs text-blue-300 font-medium mb-1">临床建议</p>
          <p class="text-sm text-slate-200">{{ getRecommendation(record) }}</p>
        </div>

        <div v-if="record.doctorComment" class="p-3 rounded-lg bg-slate-800/30 border border-slate-700/40">
          <p class="text-xs text-slate-400 font-medium">医生备注</p>
          <p class="text-sm text-slate-300 mt-1">{{ record.doctorComment }}</p>
        </div>
      </div>
    </div>

    <div v-else class="glass-panel p-8 text-center">
      <Clock class="mx-auto h-12 w-12 text-slate-500 mb-3" />
      <p class="text-sm text-slate-400">暂无诊断记录</p>
      <p class="text-xs text-slate-500 mt-1">执行 AI 推理后将显示历史记录</p>
    </div>
  </div>
</template>
