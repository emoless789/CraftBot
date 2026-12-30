export type ToastTone = "success" | "error" | "info"

export interface ToastItem {
  id: number
  title: string
  description?: string
  tone: ToastTone
  duration: number
}

interface ToastOptions {
  description?: string
  /** 自动关闭时间（毫秒），默认 4000。 */
  duration?: number
}

const DEFAULT_DURATION = 4000
const MAX_VISIBLE = 4

let snapshot: ToastItem[] = []
let nextId = 1
const listeners = new Set<() => void>()

function emit() {
  for (const listener of listeners) listener()
}

function push(tone: ToastTone, title: string, options?: ToastOptions): number {
  const item: ToastItem = {
    id: nextId++,
    title,
    description: options?.description,
    tone,
    duration: options?.duration ?? DEFAULT_DURATION,
  }
  snapshot = [...snapshot, item].slice(-MAX_VISIBLE)
  emit()
  return item.id
}

function dismiss(id: number) {
  const next = snapshot.filter((item) => item.id !== id)
  if (next.length === snapshot.length) return
  snapshot = next
  emit()
}

/** 轻量 Toast 提示：与 DESIGN.md 的 Toast 规范（motion 进出场 + 渐变进度条）保持一致。 */
export const toast = {
  success: (title: string, options?: ToastOptions) => push("success", title, options),
  error: (title: string, options?: ToastOptions) => push("error", title, options),
  info: (title: string, options?: ToastOptions) => push("info", title, options),
  dismiss,
}

export function subscribeToasts(listener: () => void) {
  listeners.add(listener)
  return () => {
    listeners.delete(listener)
  }
}

export function getToasts(): ToastItem[] {
  return snapshot
}
