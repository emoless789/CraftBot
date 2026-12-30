import { useEffect, type ComponentProps, type ReactNode } from "react"
import {
  AnimatePresence,
  MotionConfig,
  motion,
  useReducedMotion,
  useSpring,
  useTransform,
} from "motion/react"

import {
  EASE_IN,
  EASE_OUT,
  SPRING_POP,
  SPRING_SOFT,
  listItem,
  pageVariants,
  staggerContainer,
} from "@/lib/motion"
import { cn } from "@/lib/utils"

export { EASE_IN, EASE_OUT, SPRING_POP, SPRING_SOFT, listItem, pageVariants, staggerContainer }

/** 全局 Motion 配置：尊重系统“减少动态效果”，并给所有动画一个统一的默认弹簧。 */
export function AppMotionConfig({ children }: { children: ReactNode }) {
  return (
    <MotionConfig reducedMotion="user" transition={SPRING_SOFT}>
      {children}
    </MotionConfig>
  )
}

export const staggerItem = listItem

/** 卡片/区块入场：子元素用 hidden → show 变体做错落动画。 */
export function Stagger({
  children,
  className,
  delay = 0,
}: {
  children: ReactNode
  className?: string
  delay?: number
}) {
  return (
    <motion.div
      className={className}
      variants={staggerContainer(0.06, delay)}
      initial="hidden"
      animate="show"
    >
      {children}
    </motion.div>
  )
}

export function StaggerItem({
  children,
  className,
  ...rest
}: {
  children: ReactNode
  className?: string
} & Omit<ComponentProps<typeof motion.div>, "children" | "className">) {
  return (
    <motion.div className={className} variants={staggerItem} {...rest}>
      {children}
    </motion.div>
  )
}

/** 页面切换：旧页快速淡出、新页轻微上移淡入（共享 lib/motion 的 pageVariants）。 */
export function PageTransition({
  pageKey,
  children,
  className,
}: {
  pageKey: string
  children: ReactNode
  className?: string
}) {
  return (
    <AnimatePresence mode="wait" initial={false}>
      <motion.div
        key={pageKey}
        className={className}
        variants={pageVariants}
        initial="initial"
        animate="animate"
        exit="exit"
      >
        {children}
      </motion.div>
    </AnimatePresence>
  )
}

/** 高度自适应的折叠/展开容器（用于条件显示的设置项、横幅、警示）。 */
export function Collapse({
  open,
  children,
  className,
}: {
  open: boolean
  children: ReactNode
  className?: string
}) {
  return (
    <AnimatePresence initial={false}>
      {open && (
        <motion.div
          key="collapse"
          initial={{ height: 0, opacity: 0, y: -6 }}
          animate={{ height: "auto", opacity: 1, y: 0 }}
          exit={{ height: 0, opacity: 0, y: -6 }}
          transition={{
            height: SPRING_SOFT,
            opacity: { duration: 0.18, ease: EASE_OUT },
            y: { duration: 0.18, ease: EASE_OUT },
          }}
          // 只做水平负边距：垂直方向保留 p-1 的缓冲，避免折叠内容贴着相邻字段
          className={cn("-mx-1 overflow-hidden p-1", className)}
        >
          {children}
        </motion.div>
      )}
    </AnimatePresence>
  )
}

function defaultFormat(value: number): string {
  return String(Math.round(value))
}

/**
 * 数字滚动：数值变化时用弹簧追过去（矿石计数、生命/饱食度、候选数量）。
 * 系统开启“减少动态效果”时直接显示最终值。
 */
export function AnimatedNumber({
  value,
  format = defaultFormat,
  className,
}: {
  value: number
  format?: (value: number) => string
  className?: string
}) {
  const reduce = useReducedMotion()
  const spring = useSpring(value, { stiffness: 170, damping: 26, mass: 0.7 })
  const text = useTransform(spring, (latest) => format(latest))

  useEffect(() => {
    if (reduce) spring.jump(value)
    else spring.set(value)
  }, [value, reduce, spring])

  if (reduce) return <span className={className}>{format(value)}</span>
  return (
    <motion.span className={className} aria-label={format(value)}>
      {text}
    </motion.span>
  )
}

/** 旋转加载指示器（与 DESIGN.md 的弧形 Spinner 一致，纯 CSS 关键帧，不叠加 motion 动画）。 */
export function Spinner({ className }: { className?: string }) {
  return (
    <svg
      viewBox="0 0 16 16"
      fill="none"
      aria-hidden="true"
      className={cn("size-4 shrink-0 text-muted-foreground", className)}
    >
      <path
        strokeWidth="1.5"
        className="stroke-current opacity-25"
        d="M14.1667 8C14.1667 11.4057 11.4058 14.1666 8 14.1666C4.5943 14.1666 1.8333 11.4057 1.8333 8C1.8333 4.5942 4.5943 1.8333 8 1.8333C11.4058 1.8333 14.1667 4.5942 14.1667 8Z"
      />
      <g className="origin-center animate-spinner-linear">
        <g className="origin-center animate-spinner-ease">
          <circle
            cx="8"
            cy="8"
            r="6.16667"
            pathLength={100}
            strokeDasharray="32 999"
            strokeLinecap="round"
            strokeWidth="1.5"
            className="origin-center animate-spinner-arc stroke-current"
          />
        </g>
      </g>
    </svg>
  )
}

/** 加载/等待时的呼吸圆环：一圈 emerald-400 从中心扩散并淡出。 */
export function PulseRing({ className, delay = 0 }: { className?: string; delay?: number }) {
  const reduce = useReducedMotion()
  if (reduce) return null
  return (
    <motion.span
      aria-hidden
      className={cn("pointer-events-none absolute inset-0 rounded-[inherit] border border-ring/60", className)}
      initial={{ scale: 1, opacity: 0.7 }}
      animate={{ scale: 1.5, opacity: 0 }}
      transition={{ duration: 1.8, ease: "easeOut", repeat: Infinity, delay }}
    />
  )
}

/** 小圆点脉冲（当前目标、Live 状态）。 */
export function PulseDot({ className }: { className?: string }) {
  const reduce = useReducedMotion()
  return (
    <span className={cn("relative flex size-2", className)} aria-hidden>
      {!reduce && (
        <motion.span
          className="absolute inset-0 rounded-full bg-current"
          initial={{ scale: 1, opacity: 0.6 }}
          animate={{ scale: 2.6, opacity: 0 }}
          transition={{ duration: 1.5, ease: "easeOut", repeat: Infinity }}
        />
      )}
      <span className="relative size-2 rounded-full bg-current" />
    </span>
  )
}
