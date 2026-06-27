<template>
  <Teleport to="body">
    <Transition name="message-fade">
      <div v-if="visible" class="message-container" :class="type">
        <div class="message-content">
          <span class="message-icon">{{ iconMap[type] }}</span>
          <span class="message-text">{{ message }}</span>
          <span class="message-close" @click="handleClose">✕</span>
        </div>
      </div>
    </Transition>
  </Teleport>
</template>

<script setup lang="ts">
import { ref, onMounted } from 'vue'

type MessageType = 'success' | 'error' | 'warning' | 'info'

const props = withDefaults(defineProps<{
  message: string
  type?: MessageType
  duration?: number
}>(), {
  type: 'info',
  duration: 3000
})

const emit = defineEmits<{
  close: []
}>()

const visible = ref(false)

const iconMap: Record<MessageType, string> = {
  success: '✓',
  error: '✕',
  warning: '⚠',
  info: 'ℹ'
}

onMounted(() => {
  visible.value = true
  if (props.duration > 0) {
    setTimeout(() => {
      visible.value = false
    }, props.duration)
  }
})

function handleClose() {
  visible.value = false
  emit('close')
}
</script>

<style scoped>
.message-container {
  position: fixed;
  top: 20px;
  left: 50%;
  transform: translateX(-50%);
  z-index: 9999;
  padding: 12px 20px;
  border-radius: 8px;
  box-shadow: 0 4px 12px rgba(0, 0, 0, 0.15);
  backdrop-filter: blur(10px);
  transition: all 0.3s ease;
}

.message-content {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 14px;
  color: white;
}

.message-icon {
  width: 20px;
  height: 20px;
  display: flex;
  align-items: center;
  justify-content: center;
  border-radius: 50%;
  font-size: 12px;
  font-weight: bold;
}

.message-close {
  margin-left: 16px;
  cursor: pointer;
  opacity: 0.7;
  font-size: 14px;
  line-height: 1;
  user-select: none;
  transition: opacity 0.2s;
}

.message-close:hover {
  opacity: 1;
}

.success {
  background: rgba(16, 185, 129, 0.9);
  border: 1px solid rgba(16, 185, 129, 0.5);
}

.success .message-icon {
  background: rgba(255, 255, 255, 0.2);
}

.error {
  background: rgba(239, 68, 68, 0.9);
  border: 1px solid rgba(239, 68, 68, 0.5);
}

.error .message-icon {
  background: rgba(255, 255, 255, 0.2);
}

.warning {
  background: rgba(245, 158, 11, 0.9);
  border: 1px solid rgba(245, 158, 11, 0.5);
}

.warning .message-icon {
  background: rgba(255, 255, 255, 0.2);
}

.info {
  background: rgba(59, 130, 246, 0.9);
  border: 1px solid rgba(59, 130, 246, 0.5);
}

.info .message-icon {
  background: rgba(255, 255, 255, 0.2);
}

.message-fade-enter-active,
.message-fade-leave-active {
  transition: all 0.3s ease;
}

.message-fade-enter-from,
.message-fade-leave-to {
  opacity: 0;
  transform: translateX(-50%) translateY(-20px);
}
</style>
