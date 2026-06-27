<script setup lang="ts">
import { ref } from 'vue'
import { useRouter } from 'vue-router'
import { useAuthStore } from '../../stores/authStore'
import { Activity, HeartPulse, Layers, Loader2, Lock, ShieldCheck, User, Zap } from 'lucide-vue-next'
import { login } from '../../api/auth'

const router = useRouter()
const authStore = useAuthStore()
const username = ref('')
const password = ref('')
const loading = ref(false)
const errorMsg = ref('')

async function handleLogin() {
  loading.value = true
  errorMsg.value = ''
  try {
    const res: any = await login({ username: username.value, password: password.value })
    authStore.setAuthData(res)
    router.push('/')
  } catch (err: any) {
    errorMsg.value = err.message || '账号或密码错误'
  } finally {
    loading.value = false
  }
}
</script>

<template>
  <div class="h-screen overflow-hidden bg-slate-950 text-slate-100">
    <div class="grid h-full lg:grid-cols-2">
      <section class="relative hidden overflow-hidden border-r border-white/10 lg:flex">
        <div class="absolute inset-0 bg-[radial-gradient(circle_at_12%_20%,rgba(56,189,248,0.28),transparent_40%),radial-gradient(circle_at_86%_82%,rgba(99,102,241,0.26),transparent_38%),linear-gradient(125deg,#020617_0%,#071833_52%,#0b1430_100%)]"></div>
        <div class="absolute left-10 top-12 h-40 w-40 rounded-full bg-cyan-300/10 blur-3xl"></div>
        <div class="absolute right-20 bottom-14 h-48 w-48 rounded-full bg-indigo-400/10 blur-3xl"></div>

        <div class="relative z-10 mx-auto flex h-full w-full max-w-3xl flex-col justify-center gap-10 p-10">
          <div>
            <div class="inline-flex items-center gap-3 rounded-2xl border border-cyan-200/25 bg-cyan-200/10 px-4 py-2">
              <HeartPulse class="h-5 w-5 text-cyan-200" />
              <span class="text-sm font-medium text-cyan-100">MORTIS Clinical</span>
            </div>
            <h1 class="mt-6 text-5xl font-semibold leading-tight text-white">心电智能监测与临床决策支持平台</h1>
            <p class="mt-4 text-sm text-slate-300">面向真实临床场景，覆盖实时推理、告警筛查、病例管理与可视化分析，提升监测效率与可追溯性。</p>
          </div>

          <div class="grid gap-3 sm:grid-cols-2">
            <article class="rounded-2xl border border-cyan-200/20 bg-slate-900/35 p-4 backdrop-blur-xl">
              <div class="inline-flex items-center gap-2 text-cyan-100"><Zap class="h-4 w-4" /> 实时推理</div>
              <p class="mt-2 text-xs text-slate-300">秒级输出风险等级与诊断结论，支持异常病例快速识别。</p>
            </article>
            <article class="rounded-2xl border border-cyan-200/20 bg-slate-900/35 p-4 backdrop-blur-xl">
              <div class="inline-flex items-center gap-2 text-cyan-100"><Layers class="h-4 w-4" /> 病例闭环</div>
              <p class="mt-2 text-xs text-slate-300">从病例追踪到医生复核，形成完整可追溯链路。</p>
            </article>
            <article class="rounded-2xl border border-cyan-200/20 bg-slate-900/35 p-4 backdrop-blur-xl">
              <div class="inline-flex items-center gap-2 text-cyan-100"><Activity class="h-4 w-4" /> 趋势分析</div>
              <p class="mt-2 text-xs text-slate-300">支持患者趋势、群体分布与风险结构联动查看。</p>
            </article>
            <article class="rounded-2xl border border-cyan-200/20 bg-slate-900/35 p-4 backdrop-blur-xl">
              <div class="inline-flex items-center gap-2 text-cyan-100"><ShieldCheck class="h-4 w-4" /> 权限控制</div>
              <p class="mt-2 text-xs text-slate-300">按机构与角色分层管理，保障数据与流程安全。</p>
            </article>
          </div>
        </div>
      </section>

      <section class="relative flex h-full items-center justify-center overflow-hidden p-4 sm:p-8">
        <div class="absolute inset-0 bg-[radial-gradient(circle_at_78%_14%,rgba(56,189,248,0.14),transparent_42%),radial-gradient(circle_at_16%_86%,rgba(59,130,246,0.14),transparent_42%),linear-gradient(180deg,#020617_0%,#061126_100%)]"></div>
        <div class="relative z-10 w-full max-w-md">
          <div class="glass-panel rise-in p-8">
            <h2 class="text-2xl font-semibold text-white">登录系统</h2>
            <p class="mt-2 text-sm text-slate-300">进入平台后可继续分析与管理任务。</p>

            <form class="mt-6 space-y-4" @submit.prevent="handleLogin">
              <div v-if="errorMsg" class="rounded-xl border border-rose-400/30 bg-rose-500/10 px-4 py-3 text-sm text-rose-100">{{ errorMsg }}</div>

              <div>
                <label class="mb-1 block text-xs text-slate-300">用户名</label>
                <div class="relative">
                  <User class="absolute left-2.5 top-1/2 h-4 w-4 -translate-y-1/2 text-slate-400" />
                  <input v-model="username" required class="glass-input has-icon w-full text-sm" placeholder="请输入用户名" />
                </div>
              </div>

              <div>
                <label class="mb-1 block text-xs text-slate-300">密码</label>
                <div class="relative">
                  <Lock class="absolute left-2.5 top-1/2 h-4 w-4 -translate-y-1/2 text-slate-400" />
                  <input v-model="password" type="password" required class="glass-input has-icon w-full text-sm" placeholder="请输入密码" />
                </div>
              </div>

              <button type="submit" :disabled="loading" class="glass-btn-primary w-full text-sm disabled:opacity-60">
                <span class="inline-flex items-center gap-2">
                  <Loader2 v-if="loading" class="h-4 w-4 animate-spin" />
                  {{ loading ? '登录中...' : '登录' }}
                </span>
              </button>
            </form>

            <p class="mt-6 text-xs text-slate-300">还没有账号？<router-link to="/register" class="text-cyan-100 hover:text-white">立即注册</router-link></p>
          </div>
        </div>
      </section>
    </div>
  </div>
</template>
