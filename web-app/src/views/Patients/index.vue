<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref, watch } from 'vue'
import { Activity, ChevronDown, ChevronUp, Eye, RefreshCw, Search, Users, History, UserSearch, UserPlus, Copy, Check } from 'lucide-vue-next'
import { getEcgHistory } from '../../api/ecg'
import { register as registerPatient, getPublicTenants } from '../../api/auth'
import PaginationFooter from '../../components/PaginationFooter/index.vue'
import { getDiagnosisLabel } from '../../utils/diagnosis'

type HistoryItem = {
  requestId: string
  patientId: string
  predictedLabel: string
  predictedClass: string
  finalLabel?: string
  finalClass?: string
  finalRiskLevel?: string
  confidence: number
  riskLevel: 'HIGH' | 'MEDIUM' | 'LOW'
  createdAt: string
  status: string
}

type PatientCard = {
  patientId: string
  totalCases: number
  latestAt: string
  latestRisk: 'HIGH' | 'MEDIUM' | 'LOW'
  avgConfidence: number
  cases: HistoryItem[]
}

const loading = ref(true)
const errorMsg = ref('')
const keyword = ref('')
const exactPatientId = ref('')
const patientDropdownOpen = ref(false)
const riskFilter = ref<'ALL' | 'HIGH' | 'MEDIUM' | 'LOW'>('ALL')
const historyList = ref<HistoryItem[]>([])
const selectedCase = ref<HistoryItem | null>(null)
const selectedPatient = ref<PatientCard | null>(null)
const currentPage = ref(1)
const pageSize = ref(9)
const expandedPatients = ref<Set<string>>(new Set())

// 创建患者相关
const showCreateModal = ref(false)
const createForm = ref({ realName: '', phone: '', password: '123456' })
const createLoading = ref(false)
const createResult = ref<{ username: string; password: string; patientId: string } | null>(null)
const tenants = ref<any[]>([])
const copied = ref(false)

const patientOptions = computed(() => {
  const values = new Set<string>()
  for (const item of historyList.value) {
    if (item?.patientId) values.add(item.patientId)
  }
  return Array.from(values)
})

function handleClickOutside(event: MouseEvent) {
  const target = event.target as HTMLElement
  if (!target.closest('.patient-select-wrapper')) {
    patientDropdownOpen.value = false
  }
}

onMounted(() => {
  document.addEventListener('click', handleClickOutside)
})

onUnmounted(() => {
  document.removeEventListener('click', handleClickOutside)
})

function selectPatient(patientId: string) {
  exactPatientId.value = patientId
  patientDropdownOpen.value = false
}

const patientCards = computed<PatientCard[]>(() => {
  const grouped = new Map<string, HistoryItem[]>()
  historyList.value.forEach((item) => {
    if (!grouped.has(item.patientId)) grouped.set(item.patientId, [])
    grouped.get(item.patientId)!.push(item)
  })

  const cards: PatientCard[] = []
  grouped.forEach((cases, patientId) => {
    const sorted = [...cases].sort((a, b) => new Date(b.createdAt).getTime() - new Date(a.createdAt).getTime())
    const avgConfidence = sorted.reduce((sum, item) => sum + (item.confidence || 0), 0) / Math.max(sorted.length, 1)
    cards.push({
      patientId,
      totalCases: sorted.length,
      latestAt: sorted[0]?.createdAt || '',
      latestRisk: (sorted[0]?.finalRiskLevel || sorted[0]?.riskLevel) as 'HIGH' | 'MEDIUM' | 'LOW' || 'LOW',
      avgConfidence,
      cases: sorted
    })
  })

  return cards.sort((a, b) => new Date(b.latestAt).getTime() - new Date(a.latestAt).getTime())
})

const filteredCards = computed(() => {
  return patientCards.value.filter((card) => {
    const keywordHit = !keyword.value || card.patientId.toLowerCase().includes(keyword.value.toLowerCase())
    const riskHit = riskFilter.value === 'ALL' || card.latestRisk === riskFilter.value
    return keywordHit && riskHit
  })
})

const totalPages = computed(() => Math.max(1, Math.ceil(filteredCards.value.length / pageSize.value)))
const pagedCards = computed(() => {
  const start = (currentPage.value - 1) * pageSize.value
  return filteredCards.value.slice(start, start + pageSize.value)
})

function formatDate(value: string) {
  if (!value) return '-'
  return new Date(value).toLocaleString('zh-CN', {
    year: 'numeric',
    month: '2-digit',
    day: '2-digit',
    hour: '2-digit',
    minute: '2-digit'
  })
}

function riskClass(level: string) {
  if (level === 'HIGH') return 'bg-rose-500/20 text-rose-100 border-rose-300/40'
  if (level === 'MEDIUM') return 'bg-amber-500/20 text-amber-100 border-amber-300/40'
  return 'bg-emerald-500/20 text-emerald-100 border-emerald-300/40'
}

function togglePatientExpand(patientId: string) {
  if (expandedPatients.value.has(patientId)) {
    expandedPatients.value.delete(patientId)
  } else {
    expandedPatients.value.add(patientId)
  }
}

function isPatientExpanded(patientId: string) {
  return expandedPatients.value.has(patientId)
}

function openCreateModal() {
  createForm.value = { realName: '', phone: '', password: '123456' }
  createResult.value = null
  copied.value = false
  showCreateModal.value = true
  loadTenants()
}

async function loadTenants() {
  try {
    const res: any = await getPublicTenants()
    tenants.value = Array.isArray(res) ? res : []
  } catch {}
}

function generateUsername(realName: string) {
  const pinyin = realName.split('').map((c: string) => {
    const map: Record<string, string> = { '李': 'li', '张': 'zhang', '王': 'wang', '刘': 'liu', '陈': 'chen', '杨': 'yang', '赵': 'zhao', '黄': 'huang', '周': 'zhou', '吴': 'wu', '徐': 'xu', '孙': 'sun', '胡': 'hu', '朱': 'zhu', '高': 'gao', '林': 'lin', '何': 'he', '郭': 'guo', '马': 'ma', '罗': 'luo', '梁': 'liang', '宋': 'song', '郑': 'zheng', '谢': 'xie', '韩': 'han', '唐': 'tang', '冯': 'feng', '于': 'yu', '董': 'dong', '萧': 'xiao', '程': 'cheng', '曹': 'cao', '袁': 'yuan', '邓': 'deng', '许': 'xu', '傅': 'fu', '沈': 'shen', '曾': 'zeng', '彭': 'peng', '吕': 'lv', '苏': 'su', '卢': 'lu', '蒋': 'jiang', '蔡': 'cai', '贾': 'jia', '丁': 'ding', '魏': 'wei', '薛': 'xue', '叶': 'ye', '阎': 'yan', '余': 'yu', '潘': 'pan', '杜': 'du', '戴': 'dai', '夏': 'xia', '钟': 'zhong', '汪': 'wang', '田': 'tian', '任': 'ren', '姜': 'jiang', '范': 'fan', '方': 'fang', '石': 'shi', '姚': 'yao', '谭': 'tan', '廖': 'liao', '邹': 'zou', '熊': 'xiong', '金': 'jin', '陆': 'lu', '郝': 'hao', '孔': 'kong', '白': 'bai', '崔': 'cui', '康': 'kang', '毛': 'mao', '邱': 'qiu', '秦': 'qin', '江': 'jiang', '史': 'shi', '顾': 'gu', '侯': 'hou', '邵': 'shao', '孟': 'meng', '龙': 'long', '万': 'wan', '段': 'duan', '雷': 'lei', '钱': 'qian', '汤': 'tang', '尹': 'yin', '黎': 'li', '易': 'yi', '常': 'chang', '武': 'wu', '乔': 'qiao', '贺': 'he', '赖': 'lai', '龚': 'gong', '文': 'wen', '庞': 'pang', '兰': 'lan', '殷': 'yin', '施': 'shi', '陶': 'tao', '洪': 'hong', '翟': 'zhai', '安': 'an', '颜': 'yan', '倪': 'ni', '严': 'yan', '牛': 'niu', '温': 'wen', '芦': 'lu', '季': 'ji', '俞': 'yu', '章': 'zhang', '鲁': 'lu', '葛': 'ge', '伍': 'wu', '韦': 'wei', '申': 'shen', '尤': 'you', '毕': 'bi', '聂': 'nie', '丛': 'cong', '焦': 'jiao', '向': 'xiang', '柳': 'liu', '邢': 'xing', '路': 'lu', '岳': 'yue', '齐': 'qi', '沿': 'yan', '梅': 'mei', '莫': 'mo', '庄': 'zhuang', '辛': 'xin', '管': 'guan', '祝': 'zhu', '左': 'zuo', '涂': 'tu', '谷': 'gu', '祁': 'qi', '时': 'shi', '舒': 'shu', '耿': 'geng', '牟': 'mou', '卜': 'bu', '路': 'lu', '詹': 'zhan', '关': 'guan', '苗': 'miao', '凌': 'ling', '费': 'fei', '纪': 'ji', '靳': 'jin', '盛': 'sheng', '童': 'tong', '欧': 'ou', '甄': 'zhen', '项': 'xiang', '曲': 'qu', '成': 'cheng', '游': 'you', '阳': 'yang', '裴': 'pei', '席': 'xi', '卫': 'wei', '查': 'zha', '屈': 'qu', '鲍': 'bao', '位': 'wei', '覃': 'tan', '霍': 'huo', '翁': 'weng', '隋': 'sui', '植': 'zhi', '甘': 'gan', '景': 'jing', '薄': 'bo', '单': 'shan', '包': 'bao', '司': 'si', '柏': 'bai', '宁': 'ning', '柯': 'ke', '阮': 'ruan', '桂': 'gui', '闵': 'min', '欧阳': 'ouyang', '解': 'xie', '强': 'qiang', '柴': 'chai', '华': 'hua', '车': 'che', '冉': 'ran', '房': 'fang', '边': 'bian', '辜': 'gu', '吉': 'ji', '饶': 'rao', '刁': 'diao', '瞿': 'qu', '戚': 'qi', '丘': 'qiu', '桑': 'sang', '贲': 'ben', '屠': 'tu', '蒙': 'meng', '池': 'chi', '乔': 'qiao', '胥': 'xu', '能': 'neng', '苍': 'cang', '双': 'shuang', '闻': 'wen', '莘': 'shen', '党': 'dang', '翟': 'zhai', '谭': 'tan', '贡': 'gong', '劳': 'lao', '逄': 'pang', '姬': 'ji', '申': 'shen', '扶': 'fu', '堵': 'du', '冉': 'ran', '宰': 'zai', '郦': 'li', '雍': 'yong', '却': 'que', '璩': 'qu', '桑': 'sang', '桂': 'gui', '濮': 'pu', '牛': 'niu', '寿': 'shou', '通': 'tong', '边': 'bian', '扈': 'hu', '燕': 'yan', '冀': 'ji', '郏': 'jia', '浦': 'pu', '尚': 'shang', '农': 'nong', '温': 'wen', '别': 'bie', '庄': 'zhuang', '晏': 'yan', '柴': 'chai', '瞿': 'qu', '阎': 'yan', '充': 'chong', '慕': 'mu', '连': 'lian', '茹': 'ru', '习': 'xi', '宦': 'huan', '艾': 'ai', '鱼': 'yu', '容': 'rong', '向': 'xiang', '古': 'gu', '易': 'yi', '慎': 'shen', '戈': 'ge', '廖': 'liao', '庾': 'yu', '终': 'zhong', '暨': 'ji', '居': 'ju', '衡': 'heng', '步': 'bu', '都': 'du', '耿': 'geng', '满': 'man', '弘': 'hong', '匡': 'kuang', '国': 'guo', '文': 'wen', '寇': 'kou', '广': 'guang', '禄': 'lu', '阙': 'que', '东': 'dong', '欧': 'ou', '殳': 'shu', '沃': 'wo', '利': 'li', '蔚': 'wei', '越': 'yue', '夔': 'kui', '隆': 'long', '师': 'shi', '巩': 'gong', '厍': 'she', '聂': 'nie', '晁': 'chao', '勾': 'gou', '敖': 'ao', '融': 'rong', '冷': 'leng', '訾': 'zi', '辛': 'xin', '阚': 'kan', '那': 'na', '简': 'jian', '饶': 'rao', '空': 'kong', '曾': 'zeng', '母': 'mu', '沙': 'sha', '乜': 'nie', '养': 'yang', '鞠': 'ju', '须': 'xu', '丰': 'feng', '巢': 'chao', '关': 'guan', '蒯': 'kuai', '相': 'xiang', '查': 'zha', '后': 'hou', '荆': 'jing', '红': 'hong', '游': 'you', '竺': 'zhu', '权': 'quan', '逯': 'lu', '盖': 'gai', '益': 'yi', '桓': 'huan', '公': 'gong', '仉': 'zhang', '督': 'du', '晋': 'jin', '楚': 'chu', '闫': 'yan', '法': 'fa', '汝': 'ru', '鄢': 'yan', '涂': 'tu', '钦': 'qin', '归': 'gui', '海': 'hai', '春': 'chun', '帅': 'shuai', '闭': 'bi', '么': 'mo', '全': 'quan', '郗': 'xi', '仲': 'zhong', '孙': 'sun', '贝': 'bei', '明': 'ming', '山': 'shan' }
    return map[c] || c
  }).join('')
  return 'p_' + pinyin
}

async function handleCreatePatient() {
  if (!createForm.value.realName.trim()) return
  createLoading.value = true
  try {
    const username = generateUsername(createForm.value.realName.trim())
    const tenantId = tenants.value.length > 0 ? tenants.value[0].tenantId : 'GLOBAL'
    const payload: any = {
      username,
      realName: createForm.value.realName.trim(),
      password: createForm.value.password || '123456',
      tenantId,
      role: 'PATIENT'
    }
    if (createForm.value.phone) {
      payload.phone = createForm.value.phone.trim()
    }
    const res: any = await registerPatient(payload)
    createResult.value = {
      username,
      password: createForm.value.password || '123456',
      patientId: res.patientId || username
    }
  } catch (err: any) {
    alert(err.message || '创建失败')
  } finally {
    createLoading.value = false
  }
}

function copyCredentials() {
  if (!createResult.value) return
  const text = `账号: ${createResult.value.username}\n密码: ${createResult.value.password}\n患者ID: ${createResult.value.patientId}`
  navigator.clipboard.writeText(text)
  copied.value = true
  setTimeout(() => copied.value = false, 2000)
}

function openPatientHistory(card: PatientCard) {
  selectedPatient.value = card
}

async function searchByPatientId() {
  if (!exactPatientId.value.trim()) {
    loadHistory()
    return
  }
  
  loading.value = true
  errorMsg.value = ''
  try {
    const res: any = await getEcgHistory({ 
      limit: 500,
      patientId: exactPatientId.value.trim()
    })
    historyList.value = Array.isArray(res) ? res : []
    currentPage.value = 1
    
    if (historyList.value.length === 0) {
      errorMsg.value = `未找到患者ID为 "${exactPatientId.value}" 的记录`
    }
  } catch (error: any) {
    errorMsg.value = error.message || '患者档案加载失败'
  } finally {
    loading.value = false
  }
}

async function loadHistory() {
  loading.value = true
  errorMsg.value = ''
  exactPatientId.value = ''
  try {
    const res: any = await getEcgHistory({ limit: 500 })
    historyList.value = Array.isArray(res) ? res : []
    currentPage.value = 1
  } catch (error: any) {
    errorMsg.value = error.message || '患者档案加载失败'
  } finally {
    loading.value = false
  }
}

onMounted(loadHistory)

watch([keyword, riskFilter, pageSize], () => {
  currentPage.value = 1
})

watch(totalPages, (pages) => {
  if (currentPage.value > pages) currentPage.value = pages
})
</script>

<template>
  <main class="mx-auto w-full max-w-7xl px-2 py-4 sm:px-6 lg:px-8 sm:py-8">
    <section class="glass-panel rise-in relative overflow-hidden p-4 sm:p-6">
      <div class="pointer-events-none absolute -left-12 top-0 h-24 w-24 rounded-full bg-cyan-300/10 blur-2xl"></div>
      <div class="flex flex-wrap items-center justify-between gap-4">
        <div>
          <p class="text-xs uppercase tracking-[0.16em] text-cyan-100/80">患者视图</p>
          <h2 class="mt-1 inline-flex items-center gap-2 text-2xl font-semibold text-white">
            <Users class="h-6 w-6 text-cyan-200" />
            患者档案
          </h2>
          <p class="mt-2 text-sm text-slate-300">以患者为中心聚合病例轨迹，辅助识别风险变化与重点复核对象。</p>
        </div>
        <button class="glass-btn text-sm" @click="loadHistory">
          <span class="inline-flex items-center gap-2">
            <RefreshCw class="h-4 w-4" />
            刷新
          </span>
        </button>
        <button class="glass-btn-primary text-sm" @click="openCreateModal">
          <span class="inline-flex items-center gap-2">
            <UserPlus class="h-4 w-4" />
            创建患者
          </span>
        </button>
      </div>
    </section>

    <section class="mt-4 sm:mt-6 glass-panel p-4">
      <div class="grid gap-3 sm:grid-cols-[1fr_1fr_180px]">
        <div class="patient-select-wrapper relative">
          <div class="relative">
            <UserSearch class="pointer-events-none absolute left-2.5 top-1/2 h-4 w-4 -translate-y-1/2 text-cyan-400 z-10" />
            <input
              v-model="exactPatientId"
              class="glass-input has-icon w-full text-sm border-cyan-500/30 focus:border-cyan-400 pr-8"
              placeholder="输入患者ID精确查询"
              @keyup.enter="searchByPatientId"
              @focus="patientDropdownOpen = true"
              @click.stop="patientDropdownOpen = !patientDropdownOpen"
            />
            <div class="absolute right-3 top-1/2 -translate-y-1/2 pointer-events-none">
              <svg class="w-4 h-4 text-slate-400" :class="{ 'rotate-180': patientDropdownOpen }" fill="none" stroke="currentColor" viewBox="0 0 24 24">
                <path stroke-linecap="round" stroke-linejoin="round" stroke-width="2" d="M19 9l-7 7-7-7"></path>
              </svg>
            </div>
          </div>
          <div v-if="patientDropdownOpen && patientOptions.length > 0" class="absolute z-50 mt-1 w-full max-h-60 overflow-y-auto rounded-lg border border-slate-700/40 bg-slate-900/95 backdrop-blur-sm shadow-xl">
            <div v-for="item in patientOptions" :key="item"
              class="px-3 py-2 text-sm text-slate-300 hover:bg-cyan-400/15 hover:text-white cursor-pointer transition-colors"
              :class="{ 'bg-cyan-400/20 text-white': item === exactPatientId }"
              @click="selectPatient(item)">
              {{ item }}
            </div>
          </div>
        </div>
        <div class="relative">
          <Search class="pointer-events-none absolute left-2.5 top-1/2 h-4 w-4 -translate-y-1/2 text-slate-400" />
          <input v-model="keyword" class="glass-input has-icon w-full text-sm" placeholder="按患者编号模糊搜索" />
        </div>
        <select v-model="riskFilter" class="glass-input w-full text-sm">
          <option value="ALL">全部风险</option>
          <option value="HIGH">高风险</option>
          <option value="MEDIUM">中风险</option>
          <option value="LOW">低风险</option>
        </select>
      </div>
      <div class="mt-3 flex justify-end">
        <button 
          class="glass-btn text-sm px-4 py-1.5" 
          @click="searchByPatientId"
          :disabled="loading"
        >
          <span class="inline-flex items-center gap-2">
            <UserSearch class="h-4 w-4" />
            精确查询
          </span>
        </button>
      </div>
    </section>

    <div v-if="loading" class="mt-6 glass-panel flex items-center justify-center py-20">
      <div class="h-8 w-8 animate-spin rounded-full border-2 border-cyan-300 border-t-transparent"></div>
    </div>
    <div v-else-if="errorMsg" class="mt-6 rounded-xl border border-rose-400/30 bg-rose-500/10 px-4 py-3 text-sm text-rose-100">{{ errorMsg }}</div>
    <div v-else-if="filteredCards.length === 0" class="mt-6 glass-panel p-10 text-center text-sm text-slate-300">当前筛选条件下暂无患者数据。</div>

    <div v-else class="mt-6 grid gap-4 md:grid-cols-2 xl:grid-cols-3">
      <article v-for="card in pagedCards" :key="card.patientId" class="glass-panel p-4">
        <div class="flex items-center justify-between">
          <div>
            <div class="text-xs text-slate-300">患者编号</div>
            <div class="text-lg font-semibold text-white">{{ card.patientId }}</div>
          </div>
          <span class="rounded-full border px-2 py-1 text-[11px]" :class="riskClass(card.latestRisk)">{{ card.latestRisk }}</span>
        </div>

        <div class="mt-3 grid grid-cols-2 gap-2 text-xs">
          <div class="rounded-lg border border-slate-700/40 bg-slate-900/30 p-2">
            <div class="text-slate-300">病例数</div>
            <div class="mt-1 text-white">{{ card.totalCases }}</div>
          </div>
          <div class="rounded-lg border border-slate-700/40 bg-slate-900/30 p-2">
            <div class="text-slate-300">平均置信度</div>
            <div class="mt-1 text-cyan-100">{{ (card.avgConfidence * 100).toFixed(1) }}%</div>
          </div>
        </div>

        <div class="mt-3 text-xs text-slate-300">最近诊断时间：{{ formatDate(card.latestAt) }}</div>

        <div class="mt-4 space-y-2">
          <div v-for="item in (isPatientExpanded(card.patientId) ? card.cases : card.cases.slice(0, 3))" :key="item.requestId" class="rounded-lg border border-slate-700/30 bg-slate-900/20 px-3 py-2">
            <div class="flex items-center justify-between gap-2">
              <div class="flex items-center gap-2">
                <span class="rounded-full border px-1.5 py-0.5 text-[10px]" :class="riskClass(item.finalRiskLevel || item.riskLevel)">{{ item.finalRiskLevel || item.riskLevel }}</span>
                <div class="text-xs text-slate-200">{{ getDiagnosisLabel(item.finalLabel || item.predictedLabel, item.finalClass || item.predictedClass) }}</div>
              </div>
              <button class="inline-flex items-center gap-1 text-xs text-cyan-100 hover:text-white" @click="selectedCase = item">
                <Eye class="h-3.5 w-3.5" />
                查看
              </button>
            </div>
            <div class="mt-1 text-[11px] text-slate-400">{{ formatDate(item.createdAt) }} · {{ ((item.confidence || 0) * 100).toFixed(1) }}%</div>
          </div>
        </div>

        <div v-if="card.cases.length > 3" class="mt-3 flex items-center justify-between">
          <button 
            class="flex items-center gap-1 text-xs text-cyan-100 hover:text-white transition" 
            @click="togglePatientExpand(card.patientId)"
          >
            <component :is="isPatientExpanded(card.patientId) ? ChevronUp : ChevronDown" class="h-4 w-4" />
            {{ isPatientExpanded(card.patientId) ? '收起' : `展开全部 (${card.cases.length} 条)` }}
          </button>
          <button 
            class="inline-flex items-center gap-1 text-xs text-slate-300 hover:text-white transition" 
            @click="openPatientHistory(card)"
          >
            <History class="h-3.5 w-3.5" />
            详细历史
          </button>
        </div>
      </article>
    </div>

    <PaginationFooter
      :total-items="filteredCards.length"
      v-model:currentPage="currentPage"
      v-model:pageSize="pageSize"
      :page-size-options="[6, 9, 12, 18]"
      item-label="位"
    />

    <div v-if="selectedCase" class="fixed inset-0 z-50 flex items-center justify-center bg-slate-950/75 p-4 backdrop-blur-sm">
      <div class="glass-panel w-full max-w-xl p-6">
        <div class="flex items-center justify-between">
          <h3 class="inline-flex items-center gap-2 text-lg font-semibold text-white">
            <Activity class="h-5 w-5 text-cyan-200" />
            病例详情
          </h3>
          <button class="text-xs text-slate-300 hover:text-white" @click="selectedCase = null">关闭</button>
        </div>
        <div class="mt-4 space-y-2 text-sm">
          <p class="text-slate-200">患者：<span class="text-white">{{ selectedCase.patientId }}</span></p>
          <p class="text-slate-200">诊断结论：<span class="text-white">{{ getDiagnosisLabel(selectedCase.finalLabel || selectedCase.predictedLabel, selectedCase.finalClass || selectedCase.predictedClass) }} ({{ selectedCase.finalClass || selectedCase.predictedClass }})</span></p>
          <p v-if="selectedCase.finalClass && selectedCase.finalClass !== selectedCase.predictedClass" class="text-slate-200 text-xs">
            原始AI预测：<span class="text-amber-300">{{ getDiagnosisLabel(selectedCase.predictedLabel, selectedCase.predictedClass) }}</span>
          </p>
          <p class="text-slate-200">
            风险等级：
            <span :class="(selectedCase.finalRiskLevel || selectedCase.riskLevel) === 'HIGH' ? 'text-rose-200' : (selectedCase.finalRiskLevel || selectedCase.riskLevel) === 'MEDIUM' ? 'text-amber-200' : 'text-emerald-200'">
              {{ selectedCase.finalRiskLevel || selectedCase.riskLevel }}
            </span>
          </p>
          <p class="text-slate-200">置信度：<span class="text-cyan-100">{{ ((selectedCase.confidence || 0) * 100).toFixed(1) }}%</span></p>
          <p class="text-[11px] text-slate-300">病例编号：{{ selectedCase.requestId }}</p>
          <p class="text-[11px] text-slate-300">诊断时间：{{ formatDate(selectedCase.createdAt) }}</p>
        </div>
      </div>
    </div>

    <div v-if="selectedPatient" class="fixed inset-0 z-50 overflow-y-auto bg-slate-950/75 p-4 backdrop-blur-sm">
      <div class="mx-auto my-4 glass-panel w-full max-w-4xl max-h-[calc(100vh-2rem)] overflow-y-auto p-6">
        <div class="flex items-center justify-between">
          <h3 class="inline-flex items-center gap-2 text-lg font-semibold text-white">
            <History class="h-5 w-5 text-cyan-200" />
            患者诊断历史 - {{ selectedPatient.patientId }}
          </h3>
          <button class="text-xs text-slate-300 hover:text-white" @click="selectedPatient = null">关闭</button>
        </div>
        
        <div class="mt-4 grid grid-cols-3 gap-4 text-sm">
          <div class="rounded-lg border border-slate-700/40 bg-slate-900/30 p-3">
            <div class="text-slate-300">总病例数</div>
            <div class="mt-1 text-2xl font-semibold text-white">{{ selectedPatient.totalCases }}</div>
          </div>
          <div class="rounded-lg border border-slate-700/40 bg-slate-900/30 p-3">
            <div class="text-slate-300">平均置信度</div>
            <div class="mt-1 text-2xl font-semibold text-cyan-100">{{ (selectedPatient.avgConfidence * 100).toFixed(1) }}%</div>
          </div>
          <div class="rounded-lg border border-slate-700/40 bg-slate-900/30 p-3">
            <div class="text-slate-300">最新风险</div>
            <div class="mt-1">
              <span class="rounded-full border px-2 py-1 text-xs" :class="riskClass(selectedPatient.latestRisk)">{{ selectedPatient.latestRisk }}</span>
            </div>
          </div>
        </div>

        <div class="mt-6">
          <h4 class="text-sm font-semibold text-white mb-3">诊断记录列表</h4>
          <div class="space-y-2 max-h-[400px] overflow-y-auto">
            <div v-for="(item, idx) in selectedPatient.cases" :key="item.requestId" class="rounded-lg border border-slate-700/40 bg-slate-900/20 p-3">
              <div class="flex items-center justify-between">
                <div class="flex items-center gap-3">
                  <span class="text-xs text-slate-400 w-6">#{{ idx + 1 }}</span>
                  <span class="rounded-full border px-2 py-0.5 text-[11px]" :class="riskClass(item.finalRiskLevel || item.riskLevel)">{{ item.finalRiskLevel || item.riskLevel }}</span>
                  <span class="text-sm text-white">{{ getDiagnosisLabel(item.finalLabel || item.predictedLabel, item.finalClass || item.predictedClass) }}</span>
                  <span class="text-xs text-slate-400">({{ item.finalClass || item.predictedClass }})</span>
                </div>
                <button class="inline-flex items-center gap-1 text-xs text-cyan-100 hover:text-white" @click="selectedCase = item; selectedPatient = null">
                  <Eye class="h-3.5 w-3.5" />
                  查看详情
                </button>
              </div>
              <div class="mt-2 flex items-center gap-4 text-xs text-slate-400">
                <span>{{ formatDate(item.createdAt) }}</span>
                <span>置信度: {{ ((item.confidence || 0) * 100).toFixed(1) }}%</span>
                <span>编号: {{ item.requestId.slice(0, 12) }}...</span>
              </div>
            </div>
          </div>
        </div>
      </div>
    </div>

    <!-- 创建患者弹窗 -->
    <div v-if="showCreateModal" class="fixed inset-0 z-50 flex items-center justify-center bg-slate-950/75 p-4 backdrop-blur-sm">
      <div class="glass-panel w-full max-w-md p-6">
        <div class="flex items-center justify-between">
          <h3 class="inline-flex items-center gap-2 text-lg font-semibold text-white">
            <UserPlus class="h-5 w-5 text-cyan-200" />
            创建患者账号
          </h3>
          <button class="text-xs text-slate-300 hover:text-white" @click="showCreateModal = false">关闭</button>
        </div>

        <div v-if="!createResult" class="mt-6 space-y-4">
          <div>
            <label class="mb-1 block text-xs text-slate-300">患者姓名 *</label>
            <input v-model="createForm.realName" class="glass-input w-full text-sm" placeholder="如：张三" />
          </div>
          <div>
            <label class="mb-1 block text-xs text-slate-300">手机号（选填）</label>
            <input v-model="createForm.phone" class="glass-input w-full text-sm" placeholder="13800138000" />
          </div>
          <div>
            <label class="mb-1 block text-xs text-slate-300">登录密码</label>
            <input v-model="createForm.password" class="glass-input w-full text-sm" placeholder="默认 123456" />
            <p class="mt-1 text-[11px] text-slate-400">患者将使用此密码在移动端登录</p>
          </div>
          <button
            class="glass-btn-primary w-full text-sm"
            :disabled="createLoading || !createForm.realName.trim()"
            @click="handleCreatePatient"
          >
            {{ createLoading ? '创建中...' : '确认创建' }}
          </button>
        </div>

        <div v-else class="mt-6">
          <div class="rounded-lg border border-emerald-400/30 bg-emerald-500/10 p-4">
            <p class="text-sm font-semibold text-emerald-200">患者账号创建成功！</p>
            <p class="mt-2 text-xs text-slate-300">请将以下信息告知患者，用于移动端登录：</p>
            <div class="mt-3 space-y-2 rounded-lg bg-slate-900/50 p-3 font-mono text-sm">
              <div class="flex items-center justify-between">
                <span class="text-slate-400">账号</span>
                <span class="text-white select-all">{{ createResult.username }}</span>
              </div>
              <div class="flex items-center justify-between">
                <span class="text-slate-400">密码</span>
                <span class="text-white select-all">{{ createResult.password }}</span>
              </div>
              <div class="flex items-center justify-between">
                <span class="text-slate-400">患者ID</span>
                <span class="text-cyan-200 select-all">{{ createResult.patientId }}</span>
              </div>
            </div>
            <button class="glass-btn mt-3 w-full text-sm" @click="copyCredentials">
              <span class="inline-flex items-center gap-2">
                <Check v-if="copied" class="h-4 w-4 text-emerald-400" />
                <Copy v-else class="h-4 w-4" />
                {{ copied ? '已复制' : '复制账号密码' }}
              </span>
            </button>
          </div>
          <button class="glass-btn mt-4 w-full text-sm" @click="showCreateModal = false; loadHistory()">完成</button>
        </div>
      </div>
    </div>
  </main>
</template>
