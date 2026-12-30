"use client"

import * as React from "react"
import { motion, useReducedMotion } from "motion/react"
import { cn } from "@/lib/utils"

/** 进度条：指示条宽度用弹簧过渡（SSE 每 500ms 一帧也能平滑追赶）。 */
function Progress({
  className,
  indicatorClassName,
  value,
  ...props
}: React.ComponentProps<"div"> & { indicatorClassName?: string; value?: number | null }) {
  const reduce = useReducedMotion()
  const percent = Math.max(0, Math.min(100, value ?? 0))

  return (
    <div
      data-slot="progress"
      role="progressbar"
      aria-valuemin={0}
      aria-valuemax={100}
      aria-valuenow={Math.round(percent)}
      className={cn("relative h-2 w-full overflow-hidden rounded-full bg-muted", className)}
      {...props}
    >
      <motion.div
        data-slot="progress-indicator"
        className={cn("h-full rounded-full bg-primary", indicatorClassName)}
        initial={false}
        animate={{ width: `${percent}%` }}
        transition={reduce ? { duration: 0 } : { type: "spring", stiffness: 150, damping: 24, mass: 0.7 }}
      />
    </div>
  )
}

export { Progress }
