<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { KeyRound, Save, Upload, UserRound } from 'lucide-vue-next'
import { getMe, updatePassword, updateProfile, uploadMyAvatar } from '../../api/auth'
import { useAuthStore } from '../../stores/authStore'

const authStore = useAuthStore()
const loading = ref(false)
const saving = ref(false)
const changingPwd = ref(false)
const uploadingAvatar = ref(false)
const errorMsg = ref('')
const successMsg = ref('')
const showPwdModal = ref(false)

const profileForm = ref({
  realName: '',
  avatarUrl: ''
})

const passwordForm = ref({
  oldPassword: '',
  newPassword: ''
})

const avatarFile = ref<File | null>(null)

const previewAvatar = computed(() => profileForm.value.avatarUrl || authStore.avatarUrl || '/default-avatar.svg')

function resetMessage() {
  errorMsg.value = ''
  successMsg.value = ''
}

async function loadProfile() {
  loading.value = true
  resetMessage()
  try {
    const res: any = await getMe()
    profileForm.value.realName = res.realName || ''
    profileForm.value.avatarUrl = res.avatarUrl || ''
    authStore.setProfileData(res)
  } catch (error: any) {
    errorMsg.value = error.message || '加载个人信息失败'
  } finally {
    loading.value = false
  }
}

async function submitProfile() {
  saving.value = true
  resetMessage()
  try {
    const res: any = await updateProfile({
      realName: profileForm.value.realName,
      avatarUrl: profileForm.value.avatarUrl
    })
    authStore.setProfileData(res)
    successMsg.value = '个人资料更新成功'
  } catch (error: any) {
    errorMsg.value = error.message || '更新个人资料失败'
  } finally {
    saving.value = false
  }
}

function onChooseAvatar(event: Event) {
  const input = event.target as HTMLInputElement
  if (!input.files || input.files.length === 0) return
  avatarFile.value = input.files[0]
}

async function submitAvatarUpload() {
  if (!avatarFile.value) {
    errorMsg.value = '请先选择头像文件'
    return
  }
  uploadingAvatar.value = true
  resetMessage()
  try {
    const res: any = await uploadMyAvatar(avatarFile.value)
    profileForm.value.avatarUrl = res.avatarUrl || ''
    authStore.setProfileData(res)
    successMsg.value = '头像上传成功'
    avatarFile.value = null
  } catch (error: any) {
    errorMsg.value = error.message || '头像上传失败'
  } finally {
    uploadingAvatar.value = false
  }
}

async function submitPassword() {
  changingPwd.value = true
  resetMessage()
  try {
    await updatePassword(passwordForm.value)
    passwordForm.value.oldPassword = ''
    passwordForm.value.newPassword = ''
    successMsg.value = '密码修改成功'
    showPwdModal.value = false
  } catch (error: any) {
    errorMsg.value = error.message || '修改密码失败'
  } finally {
    changingPwd.value = false
  }
}

onMounted(loadProfile)
</script>

<template>
  <main class="mx-auto max-w-5xl px-2 py-4 sm:px-6 lg:px-8 sm:py-8">
    <section class="glass-panel rise-in p-4 sm:p-6">
      <div class="flex flex-wrap items-center justify-between gap-4">
        <div>
          <p class="text-xs uppercase tracking-[0.16em] text-cyan-100/80">账户身份</p>
          <h2 class="mt-1 text-2xl font-semibold text-white">个人中心</h2>
          <p class="mt-2 text-sm text-slate-300">头像改为本地上传，后端落盘保存；基础资料与安全设置分区管理。</p>
        </div>
        <div class="flex flex-wrap gap-2 pt-2 sm:pt-0">
          <button class="glass-btn text-sm" @click="showPwdModal = true"><span class="inline-flex items-center gap-2"><KeyRound class="h-4 w-4" /> 修改密码</span></button>
          <button class="glass-btn text-sm" @click="loadProfile">重新加载</button>
        </div>
      </div>
    </section>

    <div v-if="errorMsg" class="mt-5 rounded-xl border border-rose-400/30 bg-rose-500/10 px-4 py-3 text-sm text-rose-100">{{ errorMsg }}</div>
    <div v-if="successMsg" class="mt-5 rounded-xl border border-emerald-400/30 bg-emerald-500/10 px-4 py-3 text-sm text-emerald-100">{{ successMsg }}</div>

    <section v-if="loading" class="mt-6 glass-panel flex items-center justify-center py-20">
      <div class="h-8 w-8 animate-spin rounded-full border-2 border-cyan-300 border-t-transparent"></div>
    </section>

    <section v-else class="mt-4 sm:mt-6 grid gap-6 lg:grid-cols-[1fr_320px]">
      <div class="glass-panel rise-in p-4 sm:p-6 space-y-5">
        <h3 class="text-lg font-semibold text-white inline-flex items-center gap-2"><UserRound class="h-5 w-5 text-cyan-200" /> 基础资料</h3>
        <input v-model="profileForm.realName" class="glass-input text-sm" placeholder="显示名称" />
        <button class="glass-btn-primary text-sm disabled:opacity-60" :disabled="saving" @click="submitProfile">
          <span class="inline-flex items-center gap-2"><Save class="h-4 w-4" /> {{ saving ? '保存中...' : '保存资料' }}</span>
        </button>

        <div class="rounded-xl border border-slate-700/40 bg-slate-900/30 p-4">
          <div class="text-sm font-medium text-white">头像上传</div>
          <p class="mt-1 text-xs text-slate-300">支持 JPG/PNG/WEBP/GIF，最大 5MB。上传后由后端保存到本地目录。</p>
          <div class="mt-3 flex flex-wrap items-center gap-2">
            <input type="file" accept="image/*" class="glass-input text-sm w-full sm:w-auto" @change="onChooseAvatar" />
            <button class="glass-btn text-sm disabled:opacity-60 w-full sm:w-auto mt-2 sm:mt-0" :disabled="uploadingAvatar" @click="submitAvatarUpload">
              <span class="inline-flex items-center justify-center gap-2"><Upload class="h-4 w-4" /> {{ uploadingAvatar ? '上传中...' : '上传头像' }}</span>
            </button>
          </div>
        </div>
      </div>

      <div class="glass-panel rise-in p-4 sm:p-6">
        <h3 class="text-sm font-semibold text-white">账户概览</h3>
        <div class="mt-4 space-y-2 text-sm text-slate-200">
          <p>用户名：<span class="text-white">{{ authStore.username }}</span></p>
          <p>所属机构：<span class="text-white">{{ authStore.tenantId }}</span></p>
          <p>角色：<span class="text-white">{{ authStore.roles.join(' / ') || '-' }}</span></p>
        </div>
        <img :src="previewAvatar" class="mt-4 h-20 w-20 rounded-full border border-white/20 bg-slate-800 object-cover" />
      </div>
    </section>

    <div v-if="showPwdModal" class="fixed inset-0 z-50 flex items-center justify-center bg-slate-950/70 p-4 backdrop-blur-sm">
      <div class="glass-panel w-full max-w-md p-6">
        <h3 class="text-lg font-semibold text-white inline-flex items-center gap-2"><KeyRound class="h-5 w-5 text-cyan-200" /> 修改密码</h3>
        <div class="mt-4 space-y-3">
          <input v-model="passwordForm.oldPassword" type="password" class="glass-input text-sm" placeholder="当前密码" />
          <input v-model="passwordForm.newPassword" type="password" class="glass-input text-sm" placeholder="新密码（至少 6 位）" />
        </div>
        <div class="mt-5 flex justify-end gap-2">
          <button class="glass-btn text-sm" @click="showPwdModal = false">取消</button>
          <button class="glass-btn-primary text-sm disabled:opacity-60" :disabled="changingPwd" @click="submitPassword">{{ changingPwd ? '更新中...' : '确认修改' }}</button>
        </div>
      </div>
    </div>
  </main>
</template>
