<script setup lang="ts">
import { ref, watch } from 'vue'
import { usePatientStore, type PatientInfo } from '../../stores/patientStore'
import { X, Save, User, Heart, AlertCircle, FileText } from 'lucide-vue-next'

const patientStore = usePatientStore()

const props = defineProps<{
  patient: PatientInfo | null
  visible: boolean
}>()

const emit = defineEmits<{
  (e: 'update:visible', value: boolean): void
  (e: 'saved'): void
}>()

const formData = ref<PatientInfo>({
  patientId: '',
  name: '',
  age: 0,
  gender: 'O',
  department: '心内科',
  admitDate: '',
  medicalHistory: [],
  currentCondition: '',
  allergies: []
})

const newHistory = ref('')
const newAllergy = ref('')

watch(
  () => props.patient,
  (newPatient) => {
    if (newPatient) {
      formData.value = { ...newPatient }
    }
  },
  { immediate: true }
)

watch(
  () => props.visible,
  (newVisible) => {
    if (!newVisible) {
      newHistory.value = ''
      newAllergy.value = ''
    }
  }
)

const handleClose = () => {
  emit('update:visible', false)
}

const handleSave = async () => {
  if (!formData.value.patientId || !formData.value.name) {
    alert('请填写必填项')
    return
  }

  const result = await patientStore.updatePatientInfo(formData.value)
  if (result) {
    emit('saved')
    alert('保存成功')
  } else {
    alert('保存失败：' + patientStore.error)
  }
}

const addHistory = () => {
  if (newHistory.value.trim()) {
    formData.value.medicalHistory.push(newHistory.value.trim())
    newHistory.value = ''
  }
}

const removeHistory = (index: number) => {
  formData.value.medicalHistory.splice(index, 1)
}

const addAllergy = () => {
  if (newAllergy.value.trim()) {
    formData.value.allergies.push(newAllergy.value.trim())
    newAllergy.value = ''
  }
}

const removeAllergy = (index: number) => {
  formData.value.allergies.splice(index, 1)
}
</script>

<template>
  <div v-if="visible" class="fixed inset-0 z-50 flex items-center justify-center bg-slate-950/75 p-4 backdrop-blur-sm">
    <div class="glass-panel w-full sm:max-w-4xl h-[100vh] sm:h-auto sm:max-h-[90vh] overflow-y-auto p-4 sm:p-6 rounded-none sm:rounded-xl my-0 sm:my-4 flex flex-col">
      <div class="mb-4 sm:mb-6 flex items-center justify-between shrink-0">
        <h3 class="inline-flex items-center gap-2 text-lg font-semibold text-white">
          <FileText class="h-5 w-5 text-cyan-200" />
          患者档案详情
        </h3>
        <button class="text-slate-400 transition hover:text-white" @click="handleClose">
          <X class="h-5 w-5" />
        </button>
      </div>

      <div class="flex-1 overflow-y-auto pr-1 space-y-4 sm:space-y-6">
        <div class="rounded-xl border border-slate-700/40 bg-slate-900/30 p-4">
          <div class="mb-3 flex items-center gap-2">
            <User class="h-4 w-4 text-cyan-400" />
            <h4 class="text-sm font-semibold text-white">基础信息</h4>
          </div>
        <div class="grid gap-3 md:grid-cols-3">
          <div>
            <label class="mb-1 block text-xs text-slate-400">患者编号 <span class="text-rose-400">*</span></label>
            <input v-model="formData.patientId" class="glass-input text-sm" placeholder="如 P20260001" :disabled="true" />
          </div>
          <div>
            <label class="mb-1 block text-xs text-slate-400">姓名 <span class="text-rose-400">*</span></label>
            <input v-model="formData.name" class="glass-input text-sm" placeholder="请输入姓名" />
          </div>
          <div>
            <label class="mb-1 block text-xs text-slate-400">年龄</label>
            <input v-model.number="formData.age" type="number" class="glass-input text-sm" placeholder="0" />
          </div>
          <div>
            <label class="mb-1 block text-xs text-slate-400">性别</label>
            <select v-model="formData.gender" class="glass-input text-sm">
              <option value="M">男</option>
              <option value="F">女</option>
              <option value="O">其他</option>
            </select>
          </div>
          <div>
            <label class="mb-1 block text-xs text-slate-400">所属科室</label>
            <input v-model="formData.department" class="glass-input text-sm" disabled />
          </div>
          <div>
            <label class="mb-1 block text-xs text-slate-400">入院日期</label>
            <input v-model="formData.admitDate" type="date" class="glass-input text-sm" />
          </div>
        </div>
      </div>

        <div class="rounded-xl border border-slate-700/40 bg-slate-900/30 p-4">
          <div class="mb-3 flex items-center gap-2">
            <Heart class="h-4 w-4 text-amber-400" />
            <h4 class="text-sm font-semibold text-white">既往史</h4>
          </div>
        <div class="mb-3 flex gap-2">
          <input
            v-model="newHistory"
            class="glass-input flex-1 text-sm"
            placeholder="添加既往史记录，按回车或点击添加"
            @keyup.enter="addHistory"
          />
          <button class="glass-btn text-sm" @click="addHistory">添加</button>
        </div>
        <div class="space-y-2">
          <div
            v-for="(history, index) in formData.medicalHistory"
            :key="index"
            class="flex items-center justify-between rounded-lg border border-amber-500/20 bg-amber-500/10 px-3 py-2"
          >
            <span class="text-xs text-slate-300">{{ history }}</span>
            <button class="text-xs text-amber-400 hover:text-amber-300" @click="removeHistory(index)">删除</button>
          </div>
          <div v-if="formData.medicalHistory.length === 0" class="text-xs text-slate-500">暂无既往史记录</div>
        </div>
      </div>

        <div class="rounded-xl border border-slate-700/40 bg-slate-900/30 p-4">
          <div class="mb-3 flex items-center gap-2">
            <AlertCircle class="h-4 w-4 text-rose-400" />
            <h4 class="text-sm font-semibold text-white">过敏史</h4>
          </div>
        <div class="mb-3 flex gap-2">
          <input
            v-model="newAllergy"
            class="glass-input flex-1 text-sm"
            placeholder="添加过敏史记录，按回车或点击添加"
            @keyup.enter="addAllergy"
          />
          <button class="glass-btn text-sm" @click="addAllergy">添加</button>
        </div>
        <div class="space-y-2">
          <div
            v-for="(allergy, index) in formData.allergies"
            :key="index"
            class="flex items-center justify-between rounded-lg border border-rose-500/20 bg-rose-500/10 px-3 py-2"
          >
            <span class="text-xs text-slate-300">{{ allergy }}</span>
            <button class="text-xs text-rose-400 hover:text-rose-300" @click="removeAllergy(index)">删除</button>
          </div>
          <div v-if="formData.allergies.length === 0" class="text-xs text-slate-500">暂无过敏史记录</div>
        </div>
      </div>

        <div class="rounded-xl border border-slate-700/40 bg-slate-900/30 p-4">
          <div class="mb-3 flex items-center gap-2">
            <FileText class="h-4 w-4 text-cyan-400" />
            <h4 class="text-sm font-semibold text-white">当前病情</h4>
          </div>
          <textarea
            v-model="formData.currentCondition"
            class="glass-input min-h-[120px] text-sm w-full"
            placeholder="详细描述患者当前病情、症状等..."
            rows="5"
          ></textarea>
        </div>
      </div>

      <div class="flex justify-end gap-3 mt-4 pt-4 border-t border-slate-700/40 shrink-0">
        <button class="glass-btn text-sm" @click="handleClose">取消</button>
        <button class="glass-btn-primary text-sm" @click="handleSave">
          <span class="inline-flex items-center gap-2">
            <Save class="h-4 w-4" />
            保存修改
          </span>
        </button>
      </div>
    </div>
  </div>
</template>
