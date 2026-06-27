<script setup lang="ts">
import { ref, computed } from 'vue'
import { CheckCircle2, AlertCircle, XCircle, Send, Loader2 } from 'lucide-vue-next'

interface DoctorReviewData {
  reviewer: string
  decision: 'AGREE' | 'PARTIAL' | 'DISAGREE'
  opinion: string
  recommendation: string
  referralDepartment: string
  urgencyLevel: 'NORMAL' | 'URGENT' | 'CRITICAL'
}

interface Props {
  reviewerName?: string
  loading?: boolean
}

const props = withDefaults(defineProps<Props>(), {
  reviewerName: '医生',
  loading: false
})

const emit = defineEmits<{
  submit: [data: DoctorReviewData]
}>()

const form = ref<DoctorReviewData>({
  reviewer: props.reviewerName,
  decision: 'AGREE',
  opinion: '',
  recommendation: '',
  referralDepartment: '',
  urgencyLevel: 'NORMAL'
})

const submitting = ref(false)

const decisionOptions = [
  { value: 'AGREE', label: '同意', desc: '同意 AI 诊断结果，作为临床参考结论。', icon: CheckCircle2, color: 'text-emerald-300' },
  { value: 'PARTIAL', label: '部分同意', desc: '部分同意，需要补充医学说明或观察意见。', icon: AlertCircle, color: 'text-amber-300' },
  { value: 'DISAGREE', label: '不同意', desc: '不同意当前 AI 结论，建议重新评估。', icon: XCircle, color: 'text-rose-300' }
] as const

const recommendationTemplates = [
  '建议进行 24 小时动态心电图监测',
  '建议补充心脏彩超检查',
  '建议结合血液生化指标综合评估',
  '建议尽快安排专科复诊',
  '建议持续随访观察'
]

const referralDepartments = [
  { value: 'CARDIOLOGY', label: '心内科' },
  { value: 'CARDIAC_SURGERY', label: '心外科' },
  { value: 'ICU', label: '重症监护' },
  { value: 'EMERGENCY', label: '急诊科' },
  { value: 'IMAGING', label: '影像科' },
  { value: 'NONE', label: '无需转诊' }
]

const urgencyLevels = [
  { value: 'NORMAL', label: '一般', color: 'text-slate-300' },
  { value: 'URGENT', label: '紧急', color: 'text-amber-300' },
  { value: 'CRITICAL', label: '危急', color: 'text-rose-300' }
] as const

const canSubmit = computed(() => {
  return form.value.opinion.trim().length > 0 && !submitting.value
})

function addTemplateRecommendation(template: string) {
  if (form.value.recommendation) {
    form.value.recommendation += '\n'
  }
  form.value.recommendation += `- ${template}`
}

function handleSubmit() {
  if (!canSubmit.value) return

  submitting.value = true
  try {
    emit('submit', {
      reviewer: form.value.reviewer,
      decision: form.value.decision,
      opinion: form.value.opinion,
      recommendation: form.value.recommendation,
      referralDepartment: form.value.referralDepartment,
      urgencyLevel: form.value.urgencyLevel
    })
  } finally {
    submitting.value = false
  }
}

function resetForm() {
  form.value = {
    reviewer: props.reviewerName,
    decision: 'AGREE',
    opinion: '',
    recommendation: '',
    referralDepartment: '',
    urgencyLevel: 'NORMAL'
  }
}
</script>

<template>
    <div class="glass-panel p-4 sm:p-6 space-y-4 sm:space-y-5">
      <div>
      <h3 class="text-lg font-semibold text-white">医生复核</h3>
      <p class="mt-1 text-sm text-slate-300">记录医学复核意见，形成可追溯的诊断闭环。</p>
    </div>

    <div class="rounded-lg border border-slate-700/40 bg-slate-900/20 p-4">
      <label class="block text-xs font-medium text-slate-300 mb-2">复核医生</label>
      <input v-model="form.reviewer" class="glass-input text-sm" placeholder="输入医生姓名或工号" />
    </div>

    <div class="space-y-2">
      <label class="block text-xs font-medium text-slate-300">复核决策</label>
      <div class="grid gap-3 sm:grid-cols-3">
        <button
          v-for="option in decisionOptions"
          :key="option.value"
          @click="form.decision = option.value"
          :class="[
            'rounded-lg border-2 p-3 text-left transition',
            form.decision === option.value
              ? 'border-cyan-400 bg-cyan-500/15'
              : 'border-slate-700/40 bg-slate-900/20 hover:border-slate-600/60'
          ]"
        >
          <div class="flex items-start gap-2">
            <component :is="option.icon" :class="[option.color, 'h-5 w-5 flex-shrink-0 mt-0.5']" />
            <div>
              <div class="font-medium text-white">{{ option.label }}</div>
              <div class="mt-1 text-xs text-slate-400">{{ option.desc }}</div>
            </div>
          </div>
        </button>
      </div>
    </div>

    <div class="space-y-2">
      <label class="block text-xs font-medium text-slate-300">医学复核意见 <span class="text-rose-400">*</span></label>
      <textarea
        v-model="form.opinion"
        class="glass-input min-h-24 text-sm"
        placeholder="请填写复核结论、判断依据与临床关注点。"
      />
      <div class="text-xs text-slate-400">{{ form.opinion.length }}/500 字符</div>
    </div>

    <div class="grid gap-4 sm:grid-cols-2">
      <div class="space-y-2">
        <label class="block text-xs font-medium text-slate-300">常用建议模板</label>
        <div class="max-h-48 space-y-2 overflow-y-auto rounded-lg border border-slate-700/40 bg-slate-900/20 p-3">
          <button
            v-for="(template, idx) in recommendationTemplates"
            :key="idx"
            @click="addTemplateRecommendation(template)"
            class="block w-full rounded border border-slate-700/40 bg-slate-800/30 px-3 py-2 text-left text-xs text-slate-300 transition hover:border-cyan-400/50 hover:bg-cyan-500/10"
          >
            + {{ template }}
          </button>
        </div>
      </div>

      <div class="space-y-2">
        <label class="block text-xs font-medium text-slate-300">处理建议（可选）</label>
        <textarea
          v-model="form.recommendation"
          class="glass-input min-h-48 text-sm"
          placeholder="可填写补充检查、复诊安排、用药或转诊建议。"
        />
      </div>
    </div>

    <div class="grid gap-4 md:grid-cols-2">
      <div class="space-y-2">
        <label class="block text-xs font-medium text-slate-300">建议转诊科室（可选）</label>
        <select v-model="form.referralDepartment" class="glass-input text-sm">
          <option value="">-- 无 --</option>
          <option v-for="dept in referralDepartments" :key="dept.value" :value="dept.value">
            {{ dept.label }}
          </option>
        </select>
      </div>

      <div class="space-y-2">
        <label class="block text-xs font-medium text-slate-300">紧急等级</label>
        <div class="flex gap-2">
          <button
            v-for="level in urgencyLevels"
            :key="level.value"
            @click="form.urgencyLevel = level.value"
            :class="[
              'flex-1 rounded-lg border px-3 py-2 text-sm font-medium transition',
              form.urgencyLevel === level.value
                ? 'border-cyan-400 bg-cyan-500/15 text-white'
                : 'border-slate-700/40 bg-slate-900/20 text-slate-300 hover:border-slate-600/60'
            ]"
          >
            <span :class="level.color">{{ level.label }}</span>
          </button>
        </div>
      </div>
    </div>

    <div class="rounded-lg border border-cyan-300/20 bg-cyan-500/10 p-3">
      <div class="text-xs text-cyan-100">
        <strong>说明：</strong>
        复核结果将纳入病例记录，用于后续追踪和复盘。
      </div>
    </div>

    <div class="flex gap-3">
      <button
        @click="handleSubmit"
        :disabled="!canSubmit || props.loading"
        class="glass-btn-primary flex-1 text-sm disabled:opacity-60"
      >
        <span class="inline-flex items-center gap-2">
          <Loader2 v-if="submitting || props.loading" class="h-4 w-4 animate-spin" />
          <Send v-else class="h-4 w-4" />
          {{ submitting || props.loading ? '提交中...' : '保存复核记录' }}
        </span>
      </button>
      <button @click="resetForm" class="glass-btn text-sm">重置</button>
    </div>
  </div>
</template>
