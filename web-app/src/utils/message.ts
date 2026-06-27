import { createApp, h } from 'vue'
import MessageComponent from '../components/Message/index.vue'

type MessageType = 'success' | 'error' | 'warning' | 'info'

interface MessageOptions {
  message: string
  type?: MessageType
  duration?: number
}

function showMessage(options: MessageOptions) {
  const container = document.createElement('div')
  document.body.appendChild(container)

  const app = createApp({
    render() {
      return h(MessageComponent, {
        message: options.message,
        type: options.type || 'info',
        duration: options.duration ?? 3000,
        onClose: () => {
          // 等退出动画播完再销毁（CSS transition 0.3s）
          setTimeout(cleanup, 500)
        }
      })
    }
  })

  app.mount(container)

  let cleanupTimer: ReturnType<typeof setTimeout> | null = null

  function cleanup() {
    if (cleanupTimer) {
      clearTimeout(cleanupTimer)
      cleanupTimer = null
    }
    app.unmount()
    document.body.removeChild(container)
  }

  // 如果 duration > 0，自动关闭后延迟清理（留时间给退出动画）
  const dur = options.duration ?? 0
  if (dur > 0) {
    cleanupTimer = setTimeout(cleanup, dur + 500)
  }
  // 否则 duration === 0，永不自动关闭，等待用户点击 X → onClose → cleanup
}

export const message = {
  success(message: string, duration?: number) {
    showMessage({ message, type: 'success', duration })
  },
  error(message: string, duration?: number) {
    showMessage({ message, type: 'error', duration })
  },
  warning(message: string, duration?: number) {
    showMessage({ message, type: 'warning', duration })
  },
  info(message: string, duration?: number) {
    showMessage({ message, type: 'info', duration })
  }
}
