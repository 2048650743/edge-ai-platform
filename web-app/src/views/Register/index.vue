<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { Building2, HeartPulse, Layers, Loader2, Lock, ShieldCheck, User, Zap } from 'lucide-vue-next'
import { getPublicTenants, register } from '../../api/auth'

type Tenant = { tenantId: string; tenantName: string; enabled: boolean }

const router = useRouter()
const loading = ref(false)
const tenantsLoading = ref(true)
const errorMsg = ref('')
const successMsg = ref('')
const tenants = ref<Tenant[]>([])

const form = ref({
  username: '',
  realName: '',
  password: '',
  confirmPassword: '',
  tenantId: ''
})

const selectedOrgName = computed(() => {
  return tenants.value.find((item) => item.tenantId === form.value.tenantId)?.tenantName || form.value.tenantId
})

async function loadTenants() {
  tenantsLoading.value = true
  errorMsg.value = ''
  try {
    const res: any = await getPublicTenants()
    tenants.value = Array.isArray(res) ? res : []
    if (!form.value.tenantId && tenants.value.length > 0) {
      form.value.tenantId = tenants.value[0].tenantId
    }
  } catch (error: any) {
    errorMsg.value = error.message || '机构列表加载失败'
  } finally {
    tenantsLoading.value = false
  }
}

async function handleRegister() {
  if (form.value.password !== form.value.confirmPassword) {
    errorMsg.value = '两次输入的密码不一致'
    return
  }

  loading.value = true
  errorMsg.value = ''
  successMsg.value = ''
  try {
    await register(form.value)
    successMsg.value = `注册成功，所属机构：${selectedOrgName.value}`
    setTimeout(() => router.push('/login'), 1000)
  } catch (error: any) {
    errorMsg.value = error.message || '注册失败'
  } finally {
    loading.value = false
  }
}

onMounted(loadTenants)
</script>

<template>
  <div class="h-screen overflow-hidden bg-slate-950 text-slate-100">
    <div class="grid h-full lg:grid-cols-2">
      <section class="relative hidden overflow-hidden border-r border-white/10 lg:flex">
        <div class="absolute inset-0 bg-[radial-gradient(circle_at_15%_18%,rgba(14,165,233,0.26),transparent_38%),radial-gradient(circle_at_82%_84%,rgba(59,130,246,0.24),transparent_34%),linear-gradient(120deg,#030712_0%,#07152f_52%,#0a1431_100%)]"></div>
        <div class="absolute left-16 top-20 h-44 w-44 rounded-full bg-cyan-400/10 blur-3xl"></div>
        <div class="absolute right-20 bottom-16 h-56 w-56 rounded-full bg-blue-400/10 blur-3xl"></div>

        <div class="relative z-10 mx-auto flex h-full w-full max-w-3xl flex-col justify-center gap-10 p-10">
          <div>
            <div class="inline-flex items-center gap-3 rounded-2xl border border-cyan-200/25 bg-cyan-200/10 px-4 py-2">
              <HeartPulse class="h-5 w-5 text-cyan-200" />
              <span class="text-sm font-medium text-cyan-100">MORTIS Clinical</span>
            </div>
            <h1 class="mt-6 text-5xl font-semibold leading-tight text-white">创建机构账号，接入智能监测工作流</h1>
            <p class="mt-4 text-sm text-slate-300">注册后即可进入实时分析、风险告警、病例追踪与权限管理模块，支持规范化临床协作。</p>
          </div>

          <div class="grid gap-3 sm:grid-cols-2">
            <article class="rounded-2xl border border-cyan-200/20 bg-slate-900/35 p-4 backdrop-blur-xl">
              <div class="inline-flex items-center gap-2 text-cyan-100"><Zap class="h-4 w-4" /> 快速接入</div>
              <p class="mt-2 text-xs text-slate-300">选择所属机构后即可开通账号并进入工作台。</p>
            </article>
            <article class="rounded-2xl border border-cyan-200/20 bg-slate-900/35 p-4 backdrop-blur-xl">
              <div class="inline-flex items-center gap-2 text-cyan-100"><Layers class="h-4 w-4" /> 全流程覆盖</div>
              <p class="mt-2 text-xs text-slate-300">从采集分析到医生复核与报告导出，形成标准化闭环流程。</p>
            </article>
            <article class="rounded-2xl border border-cyan-200/20 bg-slate-900/35 p-4 backdrop-blur-xl">
              <div class="inline-flex items-center gap-2 text-cyan-100"><ShieldCheck class="h-4 w-4" /> 安全隔离</div>
              <p class="mt-2 text-xs text-slate-300">按机构维度隔离数据，保障病例隐私与访问边界。</p>
            </article>
          </div>
        </div>
      </section>

      <section class="relative flex h-full items-center justify-center overflow-hidden p-4 sm:p-8">
        <div class="absolute inset-0 bg-[radial-gradient(circle_at_76%_12%,rgba(56,189,248,0.14),transparent_42%),radial-gradient(circle_at_14%_86%,rgba(59,130,246,0.14),transparent_42%),linear-gradient(180deg,#020617_0%,#061126_100%)]"></div>
        <div class="relative z-10 w-full max-w-md">
          <div class="glass-panel rise-in p-8">
            <h2 class="text-2xl font-semibold text-white">创建账号</h2>
            <p class="mt-2 text-sm text-slate-300">填写基础信息后即可进入平台。</p>

            <form class="mt-6 space-y-4" @submit.prevent="handleRegister">
              <div v-if="errorMsg" class="rounded-xl border border-rose-400/30 bg-rose-500/10 px-4 py-3 text-sm text-rose-100">{{ errorMsg }}</div>
              <div v-if="successMsg" class="rounded-xl border border-emerald-400/30 bg-emerald-500/10 px-4 py-3 text-sm text-emerald-100">{{ successMsg }}</div>

              <div>
                <label class="mb-1 block text-xs text-slate-300">所属机构</label>
                <div class="relative">
                  <Building2 class="absolute left-2.5 top-1/2 h-4 w-4 -translate-y-1/2 text-slate-400" />
                  <select v-model="form.tenantId" :disabled="tenantsLoading || loading" class="glass-input has-icon w-full text-sm">
                    <option v-for="tenant in tenants" :key="tenant.tenantId" :value="tenant.tenantId">{{ tenant.tenantName }} ({{ tenant.tenantId }})</option>
                  </select>
                </div>
              </div>

              <div>
                <label class="mb-1 block text-xs text-slate-300">用户名</label>
                <div class="relative">
                  <User class="absolute left-2.5 top-1/2 h-4 w-4 -translate-y-1/2 text-slate-400" />
                  <input v-model="form.username" required class="glass-input has-icon w-full text-sm" placeholder="请输入用户名" />
                </div>
              </div>

              <div>
                <label class="mb-1 block text-xs text-slate-300">姓名</label>
                <div class="relative">
                  <User class="absolute left-2.5 top-1/2 h-4 w-4 -translate-y-1/2 text-slate-400" />
                  <input v-model="form.realName" required class="glass-input has-icon w-full text-sm" placeholder="请输入真实姓名" />
                </div>
              </div>

              <div>
                <label class="mb-1 block text-xs text-slate-300">密码</label>
                <div class="relative">
                  <Lock class="absolute left-2.5 top-1/2 h-4 w-4 -translate-y-1/2 text-slate-400" />
                  <input v-model="form.password" type="password" required class="glass-input has-icon w-full text-sm" placeholder="至少 6 位字符" />
                </div>
              </div>

              <div>
                <label class="mb-1 block text-xs text-slate-300">确认密码</label>
                <div class="relative">
                  <Lock class="absolute left-2.5 top-1/2 h-4 w-4 -translate-y-1/2 text-slate-400" />
                  <input v-model="form.confirmPassword" type="password" required class="glass-input has-icon w-full text-sm" placeholder="请再次输入密码" />
                </div>
              </div>

              <button type="submit" :disabled="loading || tenantsLoading || !form.tenantId" class="glass-btn-primary w-full text-sm disabled:opacity-60">
                <span class="inline-flex items-center gap-2">
                  <Loader2 v-if="loading" class="h-4 w-4 animate-spin" />
                  {{ loading ? '创建中...' : '创建账号' }}
                </span>
              </button>
            </form>

            <p class="mt-6 text-xs text-slate-300">已有账号？<router-link to="/login" class="text-cyan-100 hover:text-white">去登录</router-link></p>
          </div>
        </div>
      </section>
    </div>
  </div>
</template>
