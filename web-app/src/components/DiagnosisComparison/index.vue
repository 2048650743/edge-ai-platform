<script setup lang="ts">
import { computed } from 'vue'
import { TrendingDown, TrendingUp, Minus } from 'lucide-vue-next'

interface DiagnosisResult {
  requestId?: string
  patientId?: string
  predictedLabel?: string
  predictedClass?: string
  finalLabel?: string
  finalClass?: string
  finalRiskLevel?: string
  confidence?: number
  riskLevel?: 'HIGH' | 'MEDIUM' | 'LOW'
  latencyMs?: number
  timestamp?: string
  createdAt?: string
  updatedAt?: string
}

interface Props {
  current: DiagnosisResult | null
  previous: DiagnosisResult | null
  loading?: boolean
}

const props = withDefaults(defineProps<Props>(), {
  loading: false
})

const riskLevelOrder: Record<string, number> = { HIGH: 3, MEDIUM: 2, LOW: 1 }

function asNumber(value: unknown, fallback = 0) {
  const n = Number(value)
  return Number.isFinite(n) ? n : fallback
}

function resolveTime(record: DiagnosisResult | null) {
  if (!record) return null
  const raw = record.timestamp || record.createdAt || record.updatedAt
  if (!raw) return null
  const t = new Date(raw).getTime()
  return Number.isFinite(t) ? t : null
}

function formatDate(value?: string) {
  if (!value) return '--'
  const d = new Date(value)
  if (Number.isNaN(d.getTime())) return '--'
  return d.toLocaleString('zh-CN', {
    month: '2-digit',
    day: '2-digit',
    hour: '2-digit',
    minute: '2-digit'
  })
}

function safeDateText(record: DiagnosisResult | null) {
  if (!record) return '--'
  return formatDate(record.timestamp || record.createdAt || record.updatedAt)
}

function riskClass(level?: string) {
  if (level === 'HIGH') return 'bg-rose-500/20 text-rose-100 border-rose-300/40'
  if (level === 'MEDIUM') return 'bg-amber-500/20 text-amber-100 border-amber-300/40'
  return 'bg-emerald-500/20 text-emerald-100 border-emerald-300/40'
}

const comparison = computed(() => {
  if (!props.current || !props.previous) return null

  const currentRisk = (props.current.finalRiskLevel || props.current.riskLevel) || 'LOW'
  const previousRisk = (props.previous.finalRiskLevel || props.previous.riskLevel) || 'LOW'
  const riskChange = (riskLevelOrder[currentRisk] || 1) - (riskLevelOrder[previousRisk] || 1)

  const currentConfidence = asNumber(props.current.confidence)
  const previousConfidence = asNumber(props.previous.confidence)
  const confidenceChange = currentConfidence - previousConfidence

  const currentLatency = asNumber(props.current.latencyMs)
  const previousLatency = asNumber(props.previous.latencyMs)
  const latencyChange = currentLatency - previousLatency

  const currentTime = resolveTime(props.current)
  const previousTime = resolveTime(props.previous)
  let periodText = '上一次'
  if (currentTime !== null && previousTime !== null) {
    const diffDays = Math.floor(Math.abs(currentTime - previousTime) / (1000 * 60 * 60 * 24))
    periodText = diffDays === 0 ? '同日较早' : `${diffDays} 天前`
  }

  return {
    periodText,
    riskChange,
    riskChangeText: riskChange > 0 ? '升高' : riskChange < 0 ? '降低' : '保持',
    riskChangeClass: riskChange > 0 ? 'text-rose-300' : riskChange < 0 ? 'text-emerald-300' : 'text-slate-300',
    riskChangeIcon: riskChange > 0 ? TrendingUp : riskChange < 0 ? TrendingDown : Minus,
    confidenceChange,
    confidenceChangeAbsText: `${Math.abs(confidenceChange * 100).toFixed(1)}%`,
    confidenceChangeClass:
      confidenceChange > 0.0005 ? 'text-emerald-300' : confidenceChange < -0.0005 ? 'text-rose-300' : 'text-slate-300',
    latencyChange,
    sameLabel: ((props.current.finalLabel || props.current.predictedLabel) || '') === ((props.previous.finalLabel || props.previous.predictedLabel) || '')
  }
})
</script>

<template>
  <div v-if="loading" class="glass-panel p-6 flex items-center justify-center">
    <div class="h-6 w-6 animate-spin rounded-full border-2 border-cyan-300 border-t-transparent"></div>
  </div>

  <div v-else-if="!current || !previous" class="glass-panel p-6 text-center text-sm text-slate-300">
    当前仅有一次诊断，暂无可对比的历史诊断记录。完成下一次诊断后，这里将自动展示趋势变化。
  </div>

  <div v-else-if="comparison" class="glass-panel p-6">
    <div class="mb-4 grid gap-4 md:grid-cols-3">
      <div class="rounded-xl border border-slate-700/40 bg-slate-900/30 p-4">
        <div class="mb-2 text-xs text-slate-400">诊断结果</div>
        <div class="space-y-2">
          <div class="flex items-start justify-between gap-2">
            <div>
              <div class="text-xs text-slate-300">当前</div>
              <div class="mt-1 text-sm font-semibold text-white">{{ (current.finalLabel || current.predictedLabel) || '--' }}</div>
              <div class="mt-0.5 text-xs text-slate-400">{{ (current.finalClass || current.predictedClass) || '--' }}</div>
              <div v-if="current.finalClass && current.finalClass !== current.predictedClass" class="mt-0.5 text-[10px] text-amber-300">已纠正</div>
            </div>
            <div v-if="comparison.sameLabel" class="text-xs font-medium text-emerald-300">一致</div>
            <div v-else class="text-xs font-medium text-amber-300">变化</div>
          </div>
          <div class="border-t border-slate-700/40 pt-2">
            <div class="text-xs text-slate-300">{{ comparison.periodText }}</div>
            <div class="mt-1 text-sm font-semibold text-slate-300">{{ (previous.finalLabel || previous.predictedLabel) || '--' }}</div>
            <div class="mt-0.5 text-xs text-slate-400">{{ (previous.finalClass || previous.predictedClass) || '--' }}</div>
          </div>
        </div>
      </div>

      <div class="rounded-xl border border-slate-700/40 bg-slate-900/30 p-4">
        <div class="mb-2 text-xs text-slate-400">风险等级变化</div>
        <div class="space-y-3">
          <div class="flex items-center justify-between">
            <div>
              <div class="text-xs text-slate-300">当前</div>
              <div class="mt-1 inline-block rounded-full border px-3 py-1 text-xs font-medium" :class="riskClass(current.finalRiskLevel || current.riskLevel)">
                {{ (current.finalRiskLevel || current.riskLevel) || 'LOW' }}
              </div>
            </div>
            <component :is="comparison.riskChangeIcon" class="h-5 w-5" :class="comparison.riskChangeClass" />
          </div>
          <div class="border-t border-slate-700/40 pt-2">
            <div class="text-xs text-slate-300">{{ comparison.periodText }}</div>
              <div class="mt-1 inline-block rounded-full border px-3 py-1 text-xs font-medium" :class="riskClass(previous.finalRiskLevel || previous.riskLevel)">
                {{ (previous.finalRiskLevel || previous.riskLevel) || 'LOW' }}
            </div>
          </div>
          <div class="text-xs font-medium" :class="comparison.riskChangeClass">
            {{ comparison.riskChangeText }}
          </div>
        </div>
      </div>

      <div class="rounded-xl border border-slate-700/40 bg-slate-900/30 p-4">
        <div class="mb-2 text-xs text-slate-400">置信度变化</div>
        <div class="space-y-3">
          <div class="flex items-baseline justify-between gap-2">
            <div>
              <div class="text-xs text-slate-300">当前</div>
              <div class="mt-1 text-2xl font-semibold text-cyan-200">{{ (asNumber(current.confidence) * 100).toFixed(1) }}%</div>
            </div>
            <div class="text-sm font-medium" :class="comparison.confidenceChangeClass">
              <span v-if="comparison.confidenceChange > 0.0005">+{{ comparison.confidenceChangeAbsText }}</span>
              <span v-else-if="comparison.confidenceChange < -0.0005">-{{ comparison.confidenceChangeAbsText }}</span>
              <span v-else>不变</span>
            </div>
          </div>
          <div class="border-t border-slate-700/40 pt-2">
            <div class="text-xs text-slate-300">{{ comparison.periodText }}</div>
            <div class="text-2xl font-semibold text-slate-300">{{ (asNumber(previous.confidence) * 100).toFixed(1) }}%</div>
          </div>
        </div>
      </div>
    </div>

    <div class="mt-4 overflow-x-auto rounded-lg border border-slate-700/40">
      <table class="w-full text-sm">
        <thead>
          <tr class="border-b border-slate-700/40 bg-slate-900/50">
            <th class="px-4 py-3 text-left text-xs font-medium uppercase tracking-wider text-slate-300">指标</th>
            <th class="px-4 py-3 text-left font-medium text-slate-300">当前</th>
            <th class="px-4 py-3 text-left font-medium text-slate-300">{{ comparison.periodText }}</th>
            <th class="px-4 py-3 text-left font-medium text-slate-300">变化</th>
          </tr>
        </thead>
        <tbody>
          <tr class="border-b border-slate-700/40 hover:bg-slate-900/20">
            <td class="px-4 py-3 text-slate-300">诊断标签</td>
            <td class="px-4 py-3 text-white">{{ (current.finalLabel || current.predictedLabel) || '--' }}</td>
            <td class="px-4 py-3 text-slate-400">{{ (previous.finalLabel || previous.predictedLabel) || '--' }}</td>
            <td class="px-4 py-3" :class="comparison.sameLabel ? 'text-emerald-300' : 'text-amber-300'">
              {{ comparison.sameLabel ? '一致' : '变化' }}
            </td>
          </tr>
          <tr class="border-b border-slate-700/40 hover:bg-slate-900/20">
            <td class="px-4 py-3 text-slate-300">风险等级</td>
            <td class="px-4 py-3">
              <span class="inline-block rounded-full border px-3 py-1 text-xs font-medium" :class="riskClass(current.finalRiskLevel || current.riskLevel)">
                {{ (current.finalRiskLevel || current.riskLevel) || 'LOW' }}
              </span>
            </td>
            <td class="px-4 py-3">
              <span class="inline-block rounded-full border px-3 py-1 text-xs font-medium" :class="riskClass(previous.finalRiskLevel || previous.riskLevel)">
                {{ (previous.finalRiskLevel || previous.riskLevel) || 'LOW' }}
              </span>
            </td>
            <td class="px-4 py-3" :class="comparison.riskChangeClass">{{ comparison.riskChangeText }}</td>
          </tr>
          <tr class="border-b border-slate-700/40 hover:bg-slate-900/20">
            <td class="px-4 py-3 text-slate-300">置信度</td>
            <td class="px-4 py-3 font-medium text-cyan-200">{{ (asNumber(current.confidence) * 100).toFixed(1) }}%</td>
            <td class="px-4 py-3 font-medium text-slate-400">{{ (asNumber(previous.confidence) * 100).toFixed(1) }}%</td>
            <td class="px-4 py-3" :class="comparison.confidenceChangeClass">
              <span v-if="comparison.confidenceChange > 0.0005">+{{ comparison.confidenceChangeAbsText }}</span>
              <span v-else-if="comparison.confidenceChange < -0.0005">-{{ comparison.confidenceChangeAbsText }}</span>
              <span v-else>0%</span>
            </td>
          </tr>
          <tr class="hover:bg-slate-900/20">
            <td class="px-4 py-3 text-slate-300">推理延迟</td>
            <td class="px-4 py-3 font-medium text-slate-300">{{ asNumber(current.latencyMs) }} ms</td>
            <td class="px-4 py-3 font-medium text-slate-400">{{ asNumber(previous.latencyMs) }} ms</td>
            <td class="px-4 py-3 font-medium text-slate-400">
              {{ comparison.latencyChange > 0 ? '+' : '' }}{{ comparison.latencyChange }} ms
            </td>
          </tr>
        </tbody>
      </table>
    </div>

    <div class="mt-4 flex flex-col sm:flex-row gap-2 sm:gap-4 text-xs text-slate-400">
      <div class="flex items-center gap-1">
        <span>当前诊断时间：</span>
        <span class="font-medium text-slate-300">{{ safeDateText(current) }}</span>
      </div>
      <div class="flex items-center gap-1">
        <span>上次诊断时间：</span>
        <span class="font-medium text-slate-300">{{ safeDateText(previous) }}</span>
      </div>
    </div>
  </div>
</template>
