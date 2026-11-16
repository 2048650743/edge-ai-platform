<script setup lang="ts">
import {
  Activity,
  AlertTriangle,
  CalendarCheck2,
  ClipboardList,
  HeartPulse,
  History,
  LogOut,
  MessagesSquare,
  TrendingUp,
  UserCog,
  UserRound,
  Users
} from 'lucide-vue-next'
import { computed, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { useAuthStore } from '../stores/authStore'
import { useEcgStore } from '../stores/ecgStore'

const authStore = useAuthStore()
const ecgStore = useEcgStore()
const router = useRouter()
const route = useRoute()
const canManageAccess = computed(() => authStore.hasPermission('AUTH_ROLE_READ'))
const showDropdown = ref(false)

async function handleLogout() {
  // 调用 authStore 的 logout 方法，它会处理后端调用和页面跳转
  await authStore.logout()
  ecgStore.resetState()
}

function gotoProfile() {
  showDropdown.value = false
  router.push('/profile')
}
</script>

<template>
  <div class="app-shell min-h-screen text-slate-100">
    <div class="aurora aurora-a"></div>
    <div class="aurora aurora-b"></div>

    <nav class="sticky top-0 z-50 border-b border-white/10 bg-slate-950/60 backdrop-blur-2xl">
      <div class="mx-auto flex h-16 w-full items-center justify-between px-4 sm:px-6 lg:px-8">
        <div class="flex items-center gap-4 min-w-0 flex-shrink overflow-hidden">
          <div class="flex min-w-0 items-center gap-2">
            <div class="flex h-8 w-8 items-center justify-center rounded-xl bg-gradient-to-br from-cyan-300/85 to-blue-500/85 shadow-lg shadow-cyan-400/30">
              <HeartPulse class="h-5 w-5 text-slate-950" />
            </div>
            <div class="min-w-0 leading-tight">
              <h1 class="truncate text-base font-semibold tracking-tight text-white">MORTIS Clinical</h1>
              <p class="truncate text-[12px] text-cyan-100/80 leading-none">临床智能监测平台</p>
            </div>
          </div>

          <div class="nav-shell hidden min-w-0 items-center gap-0.5 overflow-x-auto rounded-xl border border-white/10 bg-white/5 px-1.5 py-1 backdrop-blur-xl lg:flex">
            <router-link to="/" class="nav-tab" :class="route.path === '/' ? 'nav-tab-active' : 'nav-tab-idle'"><Activity class="h-3.5 w-3.5" /> Agent诊断</router-link>
            <router-link to="/worklist" class="nav-tab" :class="route.path === '/worklist' ? 'nav-tab-active' : 'nav-tab-idle'"><ClipboardList class="h-3.5 w-3.5" /> 任务看板</router-link>
            <router-link to="/history" class="nav-tab" :class="route.path === '/history' ? 'nav-tab-active' : 'nav-tab-idle'"><History class="h-3.5 w-3.5" /> 历史诊断</router-link>
            <router-link to="/trends" class="nav-tab" :class="route.path === '/trends' ? 'nav-tab-active' : 'nav-tab-idle'"><TrendingUp class="h-3.5 w-3.5" /> 置信度分析</router-link>
            <router-link to="/alerts" class="nav-tab" :class="route.path === '/alerts' ? 'nav-tab-active' : 'nav-tab-idle'"><AlertTriangle class="h-3.5 w-3.5" /> 风险告警</router-link>
            <router-link to="/patients" class="nav-tab" :class="route.path === '/patients' ? 'nav-tab-active' : 'nav-tab-idle'"><Users class="h-3.5 w-3.5" /> 患者档案</router-link>
            <router-link to="/advice" class="nav-tab" :class="route.path === '/advice' ? 'nav-tab-active' : 'nav-tab-idle'"><MessagesSquare class="h-3.5 w-3.5" /> 建议管理</router-link>
            <router-link to="/followup" class="nav-tab" :class="route.path === '/followup' ? 'nav-tab-active' : 'nav-tab-idle'"><CalendarCheck2 class="h-3.5 w-3.5" /> 随访计划</router-link>
            <router-link to="/self-tests" class="nav-tab" :class="route.path === '/self-tests' ? 'nav-tab-active' : 'nav-tab-idle'"><HeartPulse class="h-3.5 w-3.5" /> 患者自测</router-link>
            <router-link v-if="canManageAccess" to="/admin/access" class="nav-tab" :class="route.path === '/admin/access' ? 'nav-tab-active' : 'nav-tab-idle'"><UserCog class="h-3.5 w-3.5" /> 权限管理</router-link>
          </div>
        </div>

        <div class="relative flex flex-shrink-0 items-center gap-3">

          <div class="relative">
            <button @click="showDropdown = !showDropdown" class="profile-trigger flex items-center gap-3 focus:outline-none">
              <div class="hidden text-right sm:block whitespace-nowrap">
                <div class="text-sm font-medium text-white">{{ authStore.realName }}</div>
                <div class="text-[11px] text-cyan-100/80">{{ authStore.tenantId || '机构' }}</div>
              </div>
              <img :src="authStore.avatarUrl" alt="Avatar" class="profile-avatar h-9 w-9 rounded-full border border-white/20 bg-slate-800 object-cover" />
            </button>

            <div v-if="showDropdown" class="absolute right-0 mt-2 w-48 rounded-xl border border-white/10 bg-slate-950/90 p-1 shadow-2xl backdrop-blur-xl">
              <button @click="gotoProfile" class="dropdown-item"><UserRound class="h-4 w-4" /> 个人中心</button>
              <button @click="handleLogout" class="dropdown-item text-rose-200 hover:bg-rose-500/15"><LogOut class="h-4 w-4" /> 退出登录</button>
            </div>
          </div>
        </div>
      </div>
    </nav>

    <nav class="fixed bottom-0 left-0 z-50 w-full border-t border-white/10 bg-slate-950/90 pb-safe pt-1 backdrop-blur-2xl lg:hidden">
      <div class="mobile-nav-row flex overflow-x-auto px-2 pb-1 pt-1">
        <div class="flex min-w-max gap-6 px-4 mx-auto justify-center">
          <router-link to="/" class="mobile-tab" :class="route.path === '/' ? 'mobile-tab-active' : 'mobile-tab-idle'">
            <Activity class="mb-1 h-5 w-5" />
            <span class="text-[10px]">诊断</span>
          </router-link>
          <router-link to="/worklist" class="mobile-tab" :class="route.path === '/worklist' ? 'mobile-tab-active' : 'mobile-tab-idle'">
            <ClipboardList class="mb-1 h-5 w-5" />
            <span class="text-[10px]">审核</span>
          </router-link>
          <router-link to="/history" class="mobile-tab" :class="route.path === '/history' ? 'mobile-tab-active' : 'mobile-tab-idle'">
            <History class="mb-1 h-5 w-5" />
            <span class="text-[10px]">对比</span>
          </router-link>
          <router-link to="/trends" class="mobile-tab" :class="route.path === '/trends' ? 'mobile-tab-active' : 'mobile-tab-idle'">
            <TrendingUp class="mb-1 h-5 w-5" />
            <span class="text-[10px]">置信度</span>
          </router-link>
          <router-link to="/alerts" class="mobile-tab" :class="route.path === '/alerts' ? 'mobile-tab-active' : 'mobile-tab-idle'">
            <AlertTriangle class="mb-1 h-5 w-5" />
            <span class="text-[10px]">告警</span>
          </router-link>
          <router-link to="/patients" class="mobile-tab" :class="route.path === '/patients' ? 'mobile-tab-active' : 'mobile-tab-idle'">
            <Users class="mb-1 h-5 w-5" />
            <span class="text-[10px]">患者</span>
          </router-link>
          <router-link to="/advice" class="mobile-tab" :class="route.path === '/advice' ? 'mobile-tab-active' : 'mobile-tab-idle'">
            <MessagesSquare class="mb-1 h-5 w-5" />
            <span class="text-[10px]">建议</span>
          </router-link>
          <router-link to="/followup" class="mobile-tab" :class="route.path === '/followup' ? 'mobile-tab-active' : 'mobile-tab-idle'">
            <CalendarCheck2 class="mb-1 h-5 w-5" />
            <span class="text-[10px]">随访</span>
          </router-link>
          <router-link to="/self-tests" class="mobile-tab" :class="route.path === '/self-tests' ? 'mobile-tab-active' : 'mobile-tab-idle'">
            <HeartPulse class="mb-1 h-5 w-5" />
            <span class="text-[10px]">自测</span>
          </router-link>
          <router-link v-if="canManageAccess" to="/admin/access" class="mobile-tab" :class="route.path === '/admin/access' ? 'mobile-tab-active' : 'mobile-tab-idle'">
            <UserCog class="mb-1 h-5 w-5" />
            <span class="text-[10px]">管理</span>
          </router-link>
          <router-link to="/profile" class="mobile-tab" :class="route.path === '/profile' ? 'mobile-tab-active' : 'mobile-tab-idle'">
            <UserRound class="mb-1 h-5 w-5" />
            <span class="text-[10px]">我的</span>
          </router-link>
        </div>
      </div>
    </nav>

    <div class="relative flex min-h-[calc(100vh-64px)] flex-col overflow-hidden pb-20 lg:pb-0" @click="showDropdown = false">
      <router-view v-slot="{ Component }">
        <transition name="fade" mode="out-in">
          <component :is="Component" />
        </transition>
      </router-view>
    </div>
  </div>
</template>

<style scoped>
.nav-shell {
  box-shadow: inset 0 1px 0 rgba(255, 255, 255, 0.08), 0 10px 22px rgba(2, 8, 20, 0.2);
}

.nav-tab {
  @apply relative flex items-center gap-1.5 rounded-lg px-3 py-2 text-base font-medium transition-all duration-300;
  white-space: nowrap;
}

.nav-tab-idle {
  @apply text-slate-300 hover:bg-white/10 hover:text-white;
}

.nav-tab::after {
  content: '';
  position: absolute;
  left: 0.5rem;
  right: 0.5rem;
  bottom: 0.2rem;
  height: 2px;
  border-radius: 999px;
  background: linear-gradient(90deg, rgba(56, 189, 248, 0.92), rgba(129, 140, 248, 0.92));
  transform: scaleX(0);
  transform-origin: center;
  opacity: 0;
  transition: transform 260ms ease, opacity 260ms ease;
}

.nav-tab-active {
  @apply bg-cyan-300/20 text-cyan-50 ring-1 ring-cyan-200/30;
}

.nav-tab-active::after {
  transform: scaleX(1);
  opacity: 1;
}

.dropdown-item {
  @apply flex w-full items-center gap-2 rounded-lg px-3 py-2 text-sm text-slate-200 transition hover:bg-white/10;
}

.profile-avatar {
  transition: box-shadow 220ms ease, border-color 220ms ease, transform 220ms ease;
}

.profile-trigger:hover .profile-avatar {
  transform: translateY(-1px);
  border-color: rgba(125, 211, 252, 0.6);
  box-shadow: 0 0 0 3px rgba(56, 189, 248, 0.16), 0 0 0 6px rgba(56, 189, 248, 0.08);
}

.mobile-tab {
  @apply flex flex-col items-center justify-center text-slate-400 transition-all duration-300;
  width: 3.5rem;
}

.mobile-tab-idle {
  @apply text-slate-400 hover:text-slate-200;
}

.mobile-tab-active {
  @apply text-cyan-400 font-semibold;
  filter: drop-shadow(0 0 8px rgba(34, 211, 238, 0.4));
}

.status-pill {
  animation: breathe 2.8s ease-in-out infinite;
}

.fade-enter-active,
.fade-leave-active {
  transition: opacity 0.2s ease;
}

.fade-enter-from,
.fade-leave-to {
  opacity: 0;
}

@keyframes breathe {
  0%, 100% {
    transform: translateY(0);
    box-shadow: 0 0 0 0 rgba(52, 211, 153, 0.18);
  }
  50% {
    transform: translateY(-1px);
    box-shadow: 0 0 0 6px rgba(52, 211, 153, 0.08);
  }
}
</style>
