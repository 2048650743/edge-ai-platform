<script setup lang="ts">
import { computed } from 'vue'

type Props = {
  totalItems: number
  currentPage: number
  pageSize: number
  pageSizeOptions?: number[]
  pageSizeLabel?: string
  itemLabel?: string
}

const props = defineProps<Props>()
const emit = defineEmits<{
  (event: 'update:currentPage', page: number): void
  (event: 'update:pageSize', size: number): void
}>()

const totalPages = computed(() => Math.max(1, Math.ceil(props.totalItems / props.pageSize)))
const currentRangeStart = computed(() => (props.totalItems === 0 ? 0 : (props.currentPage - 1) * props.pageSize + 1))
const currentRangeEnd = computed(() => Math.min(props.totalItems, props.currentPage * props.pageSize))

const pageTokens = computed<(number | string)[]>(() => {
  const total = totalPages.value
  const current = props.currentPage
  if (total <= 7) {
    return Array.from({ length: total }, (_, i) => i + 1)
  }
  if (current <= 4) {
    return [1, 2, 3, 4, 5, '...', total]
  }
  if (current >= total - 3) {
    return [1, '...', total - 4, total - 3, total - 2, total - 1, total]
  }
  return [1, '...', current - 1, current, current + 1, '...', total]
})

function goToPage(page: number) {
  const target = Math.max(1, Math.min(totalPages.value, Math.floor(page)))
  emit('update:currentPage', target)
}

function onPageSizeChange(event: Event) {
  const value = Number((event.target as HTMLSelectElement).value)
  emit('update:pageSize', value)
}
</script>

<template>
  <section class="mt-4 glass-panel p-4">
    <div class="flex flex-wrap items-center justify-between gap-4 text-xs text-slate-300">
      <div class="flex flex-wrap items-center gap-2">
        <span class="rounded-full border border-indigo-300/25 bg-indigo-500/10 px-3 py-1 text-indigo-100">共 {{ totalItems }} {{ itemLabel || '条' }}</span>
        <span class="rounded-full border border-slate-600/40 bg-slate-900/40 px-3 py-1 text-slate-200">第 {{ currentPage }} / {{ totalPages }} 页</span>
        <span class="rounded-full border border-cyan-300/25 bg-cyan-500/10 px-3 py-1 text-cyan-100">本页 {{ currentRangeStart }}-{{ currentRangeEnd }}</span>
      </div>

      <div class="flex items-center gap-2">
        <div class="flex items-center gap-2 rounded-xl border border-slate-700/40 bg-slate-900/35 px-3 py-2">
          <label class="text-xs text-slate-300">{{ props.pageSizeLabel || '每页' }}</label>
          <select :value="props.pageSize" @change="onPageSizeChange" class="min-w-16 rounded-lg border border-slate-600/50 bg-slate-900/70 px-2 py-1 text-xs text-slate-100 outline-none transition focus:border-cyan-300/50">
            <option v-for="size in props.pageSizeOptions || [6,9,12,18]" :key="size" :value="size">{{ size }}</option>
          </select>
        </div>

        <div class="flex items-center overflow-hidden rounded-xl border border-slate-700/40 bg-slate-900/35">
          <button
            class="px-3 py-2 text-xs text-slate-200 transition hover:bg-slate-800/70 disabled:cursor-not-allowed disabled:text-slate-500 disabled:hover:bg-transparent"
            :disabled="props.currentPage <= 1"
            @click="goToPage(props.currentPage - 1)"
          >
            上一页
          </button>
          <div class="h-6 w-px bg-slate-700/50"></div>
          <button
            class="px-3 py-2 text-xs text-slate-200 transition hover:bg-slate-800/70 disabled:cursor-not-allowed disabled:text-slate-500 disabled:hover:bg-transparent"
            :disabled="props.currentPage >= totalPages"
            @click="goToPage(props.currentPage + 1)"
          >
            下一页
          </button>
        </div>

        <div class="flex items-center gap-1 rounded-xl border border-slate-700/40 bg-slate-900/35 px-2 py-1.5">
          <template v-for="(token, idx) in pageTokens" :key="`${token}-${idx}`">
            <span v-if="token === '...'" class="px-2 text-xs text-slate-500">...</span>
            <button
              v-else
              class="min-w-8 rounded-md px-2 py-1 text-xs transition"
              :class="Number(token) === props.currentPage
                ? 'bg-cyan-400/25 text-cyan-100 border border-cyan-300/40'
                : 'text-slate-300 hover:bg-slate-800/70'"
              @click="goToPage(Number(token))"
            >
              {{ token }}
            </button>
          </template>
        </div>
      </div>
    </div>
  </section>
</template>
