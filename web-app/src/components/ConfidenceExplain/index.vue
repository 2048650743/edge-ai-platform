<script setup lang="ts">
import { computed } from 'vue'
import { AlertCircle } from 'lucide-vue-next'

interface ExplainWindow {
  start: number
  end: number
  score: number
}

interface Props {
  confidence?: number
  windows?: ExplainWindow[]
  samplingRate?: number
  riskLevel?: 'HIGH' | 'MEDIUM' | 'LOW'
  loading?: boolean
}

const props = withDefaults(defineProps<Props>(), {
  confidence: 0,
  windows: () => [],
  samplingRate: 250,
  riskLevel: 'LOW',
  loading: false
})

const windowStats = computed(() => {
  if (props.windows.length === 0) {
    return {
      maxScore: 0,
      minScore: 0,
      avgScore: 0,
      totalCount: 0,
      criticalCount: 0,
      criticalThreshold: 0
    }
  }

  const scores = props.windows.map((w) => w.score)
  const maxScore = Math.max(...scores)
  const minScore = Math.min(...scores)
  const avgScore = scores.reduce((a, b) => a + b, 0) / scores.length
  const criticalThreshold = avgScore + (maxScore - avgScore) * 0.6
  const criticalCount = scores.filter((s) => s >= criticalThreshold).length

  return {
    maxScore,
    minScore,
    avgScore,
    totalCount: props.windows.length,
    criticalCount,
    criticalThreshold
  }
})

const topWindows = computed(() => {
  return [...props.windows]
    .sort((a, b) => b.score - a.score)
    .slice(0, 5)
    .map((w, idx) => ({
      ...w,
      rank: idx + 1,
      timeSec: {
        start: (w.start / (props.samplingRate || 250)).toFixed(2),
        end: (w.end / (props.samplingRate || 250)).toFixed(2)
      }
    }))
})

const confidenceLevel = computed(() => {
  const conf = props.confidence
  if (conf >= 0.9) return { level: '很高', color: 'text-emerald-300', bgColor: 'bg-emerald-300' }
  if (conf >= 0.8) return { level: '较高', color: 'text-cyan-300', bgColor: 'bg-cyan-300' }
  if (conf >= 0.7) return { level: '中等', color: 'text-yellow-300', bgColor: 'bg-yellow-300' }
  if (conf >= 0.6) return { level: '一般', color: 'text-amber-300', bgColor: 'bg-amber-300' }
  return { level: '偏低', color: 'text-rose-300', bgColor: 'bg-rose-300' }
})

const suggestions = computed(() => {
  const conf = props.confidence
  const list: Array<{ type: 'warning' | 'info'; text: string }> = []

  if (props.riskLevel === 'HIGH' && conf < 0.85) {
    list.push({
      type: 'warning',
      text: '结果判定为高风险，但置信度不足 85%。建议结合临床信息进行复核，必要时补采信号。'
    })
  }

  if (windowStats.value.criticalCount === 0) {
    list.push({
      type: 'info',
      text: '未发现显著关键异常窗口，异常特征在时间维度上较为分散。'
    })
  } else if (windowStats.value.criticalCount <= 2) {
    list.push({
      type: 'info',
      text: `识别到 ${windowStats.value.criticalCount} 个关键异常窗口，建议优先关注对应时段。`
    })
  }

  if (conf < 0.7) {
    list.push({
      type: 'warning',
      text: '整体置信度低于 70%，建议检查信号质量并结合临床症状综合判断。'
    })
  }

  if (windowStats.value.maxScore - windowStats.value.minScore > 0.4) {
    list.push({
      type: 'info',
      text: '异常分布差异较大，局部时间段特征更突出，可作为复核重点。'
    })
  }

  return list
})

function getWindowColor(score: number) {
  if (score >= windowStats.value.criticalThreshold) return 'bg-rose-500'
  if (score >= windowStats.value.avgScore) return 'bg-amber-500'
  return 'bg-cyan-500'
}

function getScoreLabel(score: number) {
  if (score >= windowStats.value.criticalThreshold) return '关键'
  if (score >= windowStats.value.avgScore) return '中等'
  return '轻度'
}
</script>

<template>
  <div v-if="loading" class="glass-panel p-6 flex items-center justify-center">
    <div class="h-6 w-6 animate-spin rounded-full border-2 border-cyan-300 border-t-transparent"></div>
  </div>

  <div v-else class="glass-panel p-6 space-y-6">
    <div>
      <h3 class="text-lg font-semibold text-white">置信度分析</h3>
      <p class="mt-1 text-sm text-slate-300">展示模型置信度及异常特征在时间窗口中的分布。</p>
    </div>

    <div class="rounded-lg border border-slate-700/40 bg-slate-900/30 p-4">
      <div class="text-xs text-slate-400 mb-3">综合置信度</div>
      <div class="flex flex-col sm:flex-row sm:items-end gap-4">
        <div>
          <div class="text-4xl font-bold" :class="confidenceLevel.color">{{ (confidence * 100).toFixed(1) }}%</div>
          <div class="mt-1 text-sm font-medium text-slate-300">{{ confidenceLevel.level }}</div>
        </div>
        <div class="w-full sm:flex-1 sm:max-w-md">
          <div class="mb-2 h-2 overflow-hidden rounded-full bg-slate-800">
            <div class="h-full transition-all" :style="{ width: `${confidence * 100}%` }" :class="confidenceLevel.bgColor"></div>
          </div>
          <div class="text-xs text-slate-400">模型置信度条</div>
        </div>
      </div>
    </div>

    <div v-if="windows.length > 0" class="grid gap-4 md:grid-cols-4">
      <div class="rounded-lg border border-slate-700/40 bg-slate-900/30 p-4">
        <div class="text-xs text-slate-400">窗口总数</div>
        <div class="mt-2 text-2xl font-semibold text-cyan-200">{{ windowStats.totalCount }}</div>
        <div class="mt-1 text-xs text-slate-400">信号分段数量</div>
      </div>
      <div class="rounded-lg border border-slate-700/40 bg-slate-900/30 p-4">
        <div class="text-xs text-slate-400">关键异常窗口</div>
        <div class="mt-2 text-2xl font-semibold text-rose-300">{{ windowStats.criticalCount }}</div>
        <div class="mt-1 text-xs text-slate-400">占比 {{ ((windowStats.criticalCount / windowStats.totalCount) * 100).toFixed(1) }}%</div>
      </div>
      <div class="rounded-lg border border-slate-700/40 bg-slate-900/30 p-4">
        <div class="text-xs text-slate-400">平均异常分数</div>
        <div class="mt-2 text-2xl font-semibold text-cyan-300">{{ windowStats.avgScore.toFixed(3) }}</div>
        <div class="mt-1 text-xs text-slate-400">范围 0-1</div>
      </div>
      <div class="rounded-lg border border-slate-700/40 bg-slate-900/30 p-4">
        <div class="text-xs text-slate-400">最高异常分数</div>
        <div class="mt-2 text-2xl font-semibold text-amber-300">{{ windowStats.maxScore.toFixed(3) }}</div>
        <div class="mt-1 text-xs text-slate-400">异常最强时段</div>
      </div>
    </div>

    <div v-if="topWindows.length > 0" class="space-y-3">
      <div class="text-sm font-medium text-slate-300">关键异常窗口（Top 5）</div>
      <div class="grid gap-2 sm:grid-cols-2">
        <div v-for="window in topWindows" :key="`${window.start}-${window.end}`" class="rounded-lg border border-slate-700/40 bg-slate-900/20 p-3">
          <div class="flex items-center justify-between gap-2">
            <div class="flex-1 min-w-0">
              <div class="flex items-center gap-2 mb-1">
                <span class="inline-block h-2 w-2 rounded-full" :class="getWindowColor(window.score)"></span>
                <span class="text-sm font-medium text-white">窗口 #{{ window.rank }}</span>
                <span class="text-xs font-medium px-2 py-0.5 rounded" :class="getWindowColor(window.score) + ' text-white'">{{ getScoreLabel(window.score) }}</span>
              </div>
              <div class="text-xs text-slate-400 truncate">
                {{ window.timeSec.start }}-{{ window.timeSec.end }}s
              </div>
            </div>
            <div class="text-right shrink-0">
              <div class="text-lg font-semibold text-white">{{ window.score.toFixed(3) }}</div>
            </div>
          </div>
        </div>
      </div>
    </div>

    <div v-if="windows.length > 0" class="space-y-3">
      <div class="text-sm font-medium text-slate-300">异常分布热力（共 {{ windows.length }} 个窗口）</div>
      <div class="rounded-lg border border-slate-700/40 bg-slate-900/20 p-3 overflow-x-auto">
        <div class="flex gap-1 pb-2" style="min-width: max-content;">
          <div v-for="(window, idx) in windows" :key="idx" class="flex flex-col items-center gap-1 w-8 shrink-0" :title="`窗口${idx + 1}: 分数${window.score.toFixed(3)}`">
            <div class="w-full min-h-12 rounded-t" :class="getWindowColor(window.score)" :style="{ opacity: 0.3 + window.score * 0.7 }"></div>
            <span class="text-[9px] text-slate-400 whitespace-nowrap">{{ window.score.toFixed(2) }}</span>
          </div>
        </div>
      </div>
      <div class="flex flex-wrap gap-3 text-xs text-slate-400">
        <div class="flex items-center gap-1.5">
          <div class="h-2 w-3 rounded bg-rose-500"></div>
          <span>关键（≥{{ windowStats.criticalThreshold.toFixed(2) }}）</span>
        </div>
        <div class="flex items-center gap-1.5">
          <div class="h-2 w-3 rounded bg-amber-500"></div>
          <span>中等（≥{{ windowStats.avgScore.toFixed(2) }}）</span>
        </div>
        <div class="flex items-center gap-1.5">
          <div class="h-2 w-3 rounded bg-cyan-500"></div>
          <span>轻度</span>
        </div>
      </div>
    </div>

    <div v-if="suggestions.length > 0" class="space-y-2">
      <div class="text-sm font-medium text-slate-300">复核建议</div>
      <div class="space-y-2">
        <div v-for="(suggestion, idx) in suggestions" :key="idx" class="rounded-lg border-l-2 p-3" :class="suggestion.type === 'warning' ? 'border-l-amber-500 border border-amber-300/20 bg-amber-500/5' : 'border-l-cyan-500 border border-cyan-300/20 bg-cyan-500/5'">
          <div class="flex gap-2">
            <AlertCircle :class="suggestion.type === 'warning' ? 'text-amber-300' : 'text-cyan-300'" class="h-4 w-4 flex-shrink-0 mt-0.5" />
            <p :class="suggestion.type === 'warning' ? 'text-amber-100' : 'text-cyan-100'" class="text-xs leading-relaxed">
              {{ suggestion.text }}
            </p>
          </div>
        </div>
      </div>
    </div>

    <div class="rounded-lg border border-slate-700/40 bg-slate-900/20 p-3 text-xs text-slate-400">
      <strong>说明：</strong>
      异常分布用于呈现心电信号在不同时间窗口中的异常程度，关键窗口表示对整体诊断贡献较高的时段。
    </div>
  </div>
</template>
