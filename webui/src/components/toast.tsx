import { useEffect, useState, useSyncExternalStore } from "react"
import { CircleAlert, CircleCheck, Info, X } from "lucide-react"
import { AnimatePresence, motion } from "motion/react"

import { EASE_IN, SPRING_POP } from "@/lib/motion"
import { useI18n } from "@/lib/i18n"
import { getToasts, subscribeToasts, toast, type ToastItem, type ToastTone } from "@/lib/toast"
import { cn } from "@/lib/utils"

const TONE_META: Record<ToastTone, { icon: typeof CircleCheck; color: string }> = {
  success: { icon: CircleCheck, color: "text-success" },
  error: { icon: CircleAlert, color: "text-destructive" },
  info: { icon: Info, color: "text-info" },
}

function ToastCard({ item }: { item: ToastItem }) {
  const { t } = useI18n()
  const [paused, setPaused] = useState(false)
  const { icon: Icon, color } = TONE_META[item.tone]

  // 悬停时暂停自动关闭与进度条，离开后重新计时。
  useEffect(() => {
    if (paused) return
    const timer = window.setTimeout(() => toast.dismiss(item.id), item.duration)
    return () => window.clearTimeout(timer)
  }, [paused, item.duration, item.id])

  return (
    <motion.div
      layout
      role="status"
      className="pointer-events-auto relative overflow-hidden rounded-xl border border-border bg-popover text-foreground shadow-lg"
      initial={{ opacity: 0, y: 18, scale: 0.95 }}
      animate={{ opacity: 1, y: 0, scale: 1, transition: SPRING_POP }}
      exit={{ opacity: 0, x: 28, scale: 0.96, transition: { duration: 0.2, ease: EASE_IN } }}
      onMouseEnter={() => setPaused(true)}
      onMouseLeave={() => setPaused(false)}
    >
      <div className="flex items-start gap-2.5 py-3 ps-3 pe-2">
        <span className={cn("mt-0.5 flex shrink-0", color)}>
          <Icon className="size-4" aria-hidden="true" />
        </span>
        <div className="min-w-0 flex-1">
          <p className="m-0 text-sm font-medium text-foreground">{item.title}</p>
          {item.description && (
            <p className="m-0 mt-0.5 text-[13px] leading-5 text-secondary-foreground">
              {item.description}
            </p>
          )}
        </div>
        <button
          type="button"
          aria-label={t("toast.dismiss")}
          onClick={() => toast.dismiss(item.id)}
          className="inline-flex size-6 shrink-0 cursor-pointer items-center justify-center rounded-sm text-muted-foreground outline-none transition-colors hover:bg-accent hover:text-foreground focus-visible:ring-2 focus-visible:ring-ring/35 [&_svg]:size-3.5"
        >
          <X aria-hidden="true" />
        </button>
      </div>
      <span
        className="pointer-events-none absolute inset-x-0 bottom-0 h-0.5 origin-left animate-toast-progress bg-linear-to-r from-brand-emerald to-brand-teal"
        style={{
          animationDuration: `${item.duration}ms`,
          animationPlayState: paused ? "paused" : "running",
        }}
        aria-hidden="true"
      />
    </motion.div>
  )
}

/** 右下角 Toast 视口：读 src/lib/toast.ts 的全局队列，最多同时显示 4 条。 */
export function Toaster() {
  const toasts = useSyncExternalStore(subscribeToasts, getToasts, getToasts)

  return (
    <div
      aria-live="polite"
      aria-atomic="false"
      className="pointer-events-none fixed right-[max(1rem,env(safe-area-inset-right))] bottom-[max(1rem,env(safe-area-inset-bottom))] z-[100] flex w-[min(360px,calc(100vw-2rem))] flex-col gap-2"
    >
      <AnimatePresence initial={false}>
        {toasts.map((item) => (
          <ToastCard key={item.id} item={item} />
        ))}
      </AnimatePresence>
    </div>
  )
}
