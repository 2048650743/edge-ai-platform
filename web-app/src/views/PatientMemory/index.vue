<script setup lang="ts">
import { ref, onMounted, watch } from 'vue'
import { useAgentStore } from '../../stores/agentStore'
import { usePatientStore } from '../../stores/patientStore'
import {
  Brain,
  Calendar,
  FileText,
  History,
  Loader2,
  Search,
  User,
} from 'lucide-vue-next'
import { message } from '../../utils/message'

const agentStore = useAgentStore()
const patientStore = usePatientStore()

const selectedPatientId = ref('')
const searchQuery = ref('')
const loadingMemory = ref(false)
const loadingSimilar = ref(false)

async function loadMemory() {
  if (!selectedPatientId.value) return
  loadingMemory.value = true
  try {
    await agentStore.loadPatientMemory(selectedPatientId.value)
  } finally {
    loadingMemory.value = false
  }
}

async function searchSimilar() {
  if (!selectedPatientId.value || !searchQuery.value) return
  loadingSimilar.value = true
  try {
    await agentStore.searchSimilarCases(selectedPatientId.value, searchQuery.value)
  } finally {
    loadingSimilar.value = false
  }
}

function getRiskColor(level: string): string {
  if (level === 'HIGH') return 'text-rose-400'
  if (level === 'MEDIUM') return 'text-amber-400'
  return 'text-emerald-400'
}

function formatDate(dateStr: string): string {
  if (!dateStr) return ''
  try {
    return new Date(dateStr).toLocaleString('zh-CN')
  } catch {
    return dateStr
  }
}

onMounted(() => {
  if (agentStore.patientId) {
    selectedPatientId.value = agentStore.patientId
    loadMemory()
  }
})
</script>

<template>
  <div class="mx-auto max-w-5xl space-y-6 p-4 sm:p-6">
    <div>
      <h2 class="flex items-center gap-2 text-xl font-semibold text-white">
        <Brain class="h-6 w-6 text-purple-400" />
        患者记忆中心
      </h2>
      <p class="mt-1 text-sm text-slate-400">Agent长期记忆 · Episodic Memory · 相似病例检索</p>
    </div>

    <!-- Patient Selection -->
    <div class="flex items-center gap-3 rounded-2xl border border-white/10 bg-white/5 p-4 backdrop-blur-xl">
      <User class="h-5 w-5 text-slate-400" />
      <input
        v-model="selectedPatientId"
        type="text"
        placeholder="输入患者ID"
        class="flex-1 rounded-xl border border-white/10 bg-slate-800/50 px-3 py-2 text-sm text-white placeholder-slate-500 focus:border-cyan-400/50 focus:outline-none"
      />
      <button
        @click="loadMemory"
        :disabled="!selectedPatientId || loadingMemory"
        class="flex items-center gap-2 rounded-xl bg-cyan-500/20 px-4 py-2 text-sm font-medium text-cyan-300 transition hover:bg-cyan-500/30 disabled:opacity-50"
      >
        <Loader2 v-if="loadingMemory" class="h-4 w-4 animate-spin" />
        <History v-else class="h-4 w-4" />
        加载记忆
      </button>
    </div>

    <!-- Similar Case Search -->
    <div class="rounded-2xl border border-white/10 bg-white/5 p-4 backdrop-blur-xl">
      <h3 class="mb-3 text-sm font-medium text-slate-300">相似病例检索 (Episodic Memory)</h3>
      <div class="flex items-center gap-3">
        <Search class="h-5 w-5 text-slate-400" />
        <input
          v-model="searchQuery"
          type="text"
          placeholder="输入查询，如：室性心动过速 ST段抬高"
          class="flex-1 rounded-xl border border-white/10 bg-slate-800/50 px-3 py-2 text-sm text-white placeholder-slate-500 focus:border-cyan-400/50 focus:outline-none"
          @keyup.enter="searchSimilar"
        />
        <button
          @click="searchSimilar"
          :disabled="!searchQuery || loadingSimilar"
          class="flex items-center gap-2 rounded-xl bg-purple-500/20 px-4 py-2 text-sm font-medium text-purple-300 transition hover:bg-purple-500/30 disabled:opacity-50"
        >
          <Loader2 v-if="loadingSimilar" class="h-4 w-4 animate-spin" />
          检索
        </button>
      </div>

      <!-- Similar Cases Results -->
      <div v-if="agentStore.similarCases.length" class="mt-4 space-y-2">
        <div
          v-for="(c, i) in agentStore.similarCases"
          :key="i"
          class="rounded-xl border border-white/10 bg-white/5 p-3"
        >
          <div class="flex items-center gap-2 text-xs">
            <span class="text-slate-400">{{ c.patientId }}</span>
            <span class="rounded-md bg-slate-700 px-1.5 py-0.5 text-slate-300">{{ c.finalClass || c.predictedClass }}</span>
            <span class="font-medium" :class="getRiskColor(c.finalRiskLevel || c.riskLevel)">{{ c.finalRiskLevel || c.riskLevel }}</span>
          </div>
          <p class="mt-1 text-sm text-slate-300">{{ c.content }}</p>
        </div>
      </div>
    </div>

    <!-- Patient History (Long-term Memory) -->
    <div class="rounded-2xl border border-white/10 bg-white/5 p-4 backdrop-blur-xl">
      <h3 class="mb-3 text-sm font-medium text-slate-300">诊断历史 (长期记忆)</h3>
      <div v-if="agentStore.patientMemory.length" class="space-y-2">
        <div
          v-for="(record, i) in agentStore.patientMemory"
          :key="i"
          class="flex items-start gap-3 rounded-xl border border-white/10 bg-white/5 p-3"
        >
          <FileText class="mt-0.5 h-4 w-4 text-slate-400" />
          <div class="flex-1 min-w-0">
            <div class="flex items-center gap-2 text-xs">
              <span class="text-slate-400">{{ formatDate(record.created_at) }}</span>
              <span v-if="record.memory_type" class="rounded-md bg-slate-700 px-1.5 py-0.5 text-slate-300">
                {{ record.memory_type }}
              </span>
            </div>
            <p class="mt-1 text-sm text-slate-300">{{ record.summary }}</p>
          </div>
        </div>
      </div>
      <div v-else class="py-8 text-center text-sm text-slate-500">
        {{ selectedPatientId ? '暂无诊断历史' : '请输入患者ID加载记忆' }}
      </div>
    </div>
  </div>
</template>
