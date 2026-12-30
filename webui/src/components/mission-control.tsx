import {
  AlertTriangle,
  CircleDashed,
  Compass,
  DoorOpen,
  Footprints,
  Gem,
  HeartPulse,
  PackageOpen,
  Pause,
  Pickaxe,
  Radar,
  Route,
  Skull,
  Swords,
  Utensils,
  WifiOff,
  type LucideIcon,
} from "lucide-react"
import { AnimatePresence, motion, useReducedMotion } from "motion/react"

import { AnimatedNumber, Collapse, EASE_OUT, SPRING_POP } from "@/components/motion"
import { Alert, AlertDescription, AlertTitle } from "@/components/ui/alert"
import { Badge } from "@/components/ui/badge"
import { Card, CardAction, CardContent, CardDescription, CardHeader, CardTitle } from "@/components/ui/card"
import { Progress } from "@/components/ui/progress"
import { PIPELINE_STEPS, STATE_META, travelLabel } from "@/lib/bot"
import { useI18n } from "@/lib/i18n"
import type { BotSnapshot, BotState } from "@/lib/types"
import { cn } from "@/lib/utils"

const STATE_ICONS: Record<BotState, LucideIcon> = {
  IDLE: CircleDashed,
  SCANNING: Radar,
  PLANNING: Route,
  EXECUTING: Footprints,
  MINING: Pickaxe,
  PICKING: PackageOpen,
  FIGHTING: Swords,
  RETREATING: HeartPulse,
  EATING: Utensils,
  RESPAWNING: Skull,
  PORTAL: DoorOpen,
  RECONNECTING: WifiOff,
}

const MotionAlertTriangle = motion.create(AlertTriangle)

export function MissionControl({ snapshot }: { snapshot: BotSnapshot }) {
  const { t } = useI18n()
  const reduce = useReducedMotion()
  const { state, busy, exploring, progress, scan, travel, lastSummary, minedCount, paused, inWorld, activeOres } =
    snapshot
  const meta = STATE_META[state]
  const exploringNow = state === "EXECUTING" && exploring
  const label = exploringNow ? t("state.exploring.label") : t(`state.${state}.label`)
  const hint = exploringNow ? t("state.exploring.hint") : t(`state.${state}.hint`)
  const StateIcon = STATE_ICONS[state]
  const scanningNow = state === "SCANNING" && scan !== null
  const scanPercent = scan ? Math.max(0, Math.min(100, Math.round(scan.progress * 100))) : 0
  // 移动进度：EXECUTING 且有路线时用图形进度条显示（不再把 /craftbot status 的字符进度条原样贴出来）
  const travelNow = state === "EXECUTING" && travel ? travel : null
  const travelPercent = travelNow ? Math.max(0, Math.min(100, Math.round(travelNow.progress * 100))) : 0
  const activeStep = busy && !meta.alert ? meta.step : -1
  const pipelinePercent = scanningNow
    ? scanPercent
    : activeStep < 0
      ? 0
      : Math.round(((activeStep + 1) / PIPELINE_STEPS.length) * 100)
  const statusLine =
    busy || state === "EATING"
      ? progress
      : lastSummary || (inWorld ? t("overview.statusIdle") : t("overview.statusNoWorld"))
  const running = busy && !meta.alert

  return (
    <Card className="relative overflow-hidden">
      {/* 顶部品牌色细条：只在挖矿流程运行时出现（纯色 emerald，不使用渐变） */}
      <AnimatePresence>
        {running && (
          <motion.div
            key="top-accent"
            aria-hidden
            className="absolute inset-x-0 top-0 h-0.5 bg-brand-emerald"
            style={{ originX: 0 }}
            initial={{ scaleX: 0, opacity: 0 }}
            animate={{ scaleX: 1, opacity: 1 }}
            exit={{ scaleX: 0, opacity: 0 }}
            transition={{ duration: 0.5, ease: EASE_OUT }}
          />
        )}
      </AnimatePresence>

      <CardHeader>
        <CardTitle className="relative flex items-center gap-2.5 text-[15px]">
          <motion.span
            key={`${state}-${exploringNow}`}
            className={cn(
              "flex size-8 shrink-0 items-center justify-center rounded-lg",
              running
                ? "bg-primary text-primary-foreground"
                : meta.alert
                  ? "bg-destructive/10 text-destructive"
                  : "bg-muted text-muted-foreground",
            )}
            initial={{ scale: 0.6, rotate: -20, opacity: 0 }}
            animate={{ scale: 1, rotate: 0, opacity: 1 }}
            transition={SPRING_POP}
          >
            <StateIcon
              className={cn(
                "size-4",
                state === "SCANNING" && !reduce && "animate-spin [animation-duration:3s]",
              )}
            />
          </motion.span>
          <AnimatePresence mode="popLayout" initial={false}>
            <motion.span
              key={label}
              className="inline-block"
              initial={{ opacity: 0, y: 10 }}
              animate={{ opacity: 1, y: 0 }}
              exit={{ opacity: 0, y: -10 }}
              transition={{ duration: 0.18, ease: EASE_OUT }}
            >
              {label}
            </motion.span>
          </AnimatePresence>
        </CardTitle>
        <CardDescription className="pl-[2.625rem]">{hint}</CardDescription>
        <CardAction className="relative flex items-center gap-1.5">
          <AnimatePresence initial={false}>
            {exploringNow && (
              <motion.span
                key="explore"
                initial={{ opacity: 0, scale: 0.7, y: -4 }}
                animate={{ opacity: 1, scale: 1, y: 0 }}
                exit={{ opacity: 0, scale: 0.7, y: -4 }}
                transition={SPRING_POP}
              >
                <Badge tone="brand">
                  <Compass />
                  {t("overview.badge.explore")}
                </Badge>
              </motion.span>
            )}
            {paused && (
              <motion.span
                key="paused"
                initial={{ opacity: 0, scale: 0.7, y: -4 }}
                animate={{ opacity: 1, scale: 1, y: 0 }}
                exit={{ opacity: 0, scale: 0.7, y: -4 }}
                transition={SPRING_POP}
              >
                <Badge tone="warning">
                  <Pause />
                  {t("overview.badge.paused")}
                </Badge>
              </motion.span>
            )}
          </AnimatePresence>
        </CardAction>
      </CardHeader>

      <CardContent className="space-y-4">
        <Collapse open={meta.alert}>
          <Alert variant="destructive">
            <MotionAlertTriangle
              className="size-4"
              animate={reduce ? undefined : { rotate: [0, -12, 12, -8, 8, 0] }}
              transition={{ duration: 0.6, repeat: Infinity, repeatDelay: 1.4, ease: "easeInOut" }}
            />
            <AlertTitle>{t(`state.${state}.label`)}</AlertTitle>
            <AlertDescription>{progress}</AlertDescription>
          </Alert>
        </Collapse>

        <div className="flex items-center gap-3 rounded-lg border border-border bg-background/60 px-3.5 py-3">
          <span className="flex size-9 shrink-0 items-center justify-center rounded-lg bg-accent text-accent-foreground">
            <Gem className="size-4" />
          </span>
          <AnimatedNumber
            value={minedCount}
            className="text-[28px] leading-none font-semibold tracking-tight tabular-nums"
          />
          <span className="pt-0.5 text-[13px] text-muted-foreground">{t("overview.mined")}</span>
        </div>

        <AnimatePresence mode="wait" initial={false}>
          {scanningNow && scan ? (
            <motion.div
              key="scan"
              initial={{ opacity: 0, y: 10, scale: 0.985 }}
              animate={{ opacity: 1, y: 0, scale: 1 }}
              exit={{ opacity: 0, y: -8, scale: 0.985 }}
              transition={{ duration: 0.2, ease: EASE_OUT }}
              className="space-y-2.5 rounded-lg border border-border bg-background/60 px-3.5 py-3 text-sm"
            >
              <div className="flex items-center justify-between gap-3">
                <span className="flex items-center gap-2 font-medium">
                  <Radar
                    className={cn("size-4 text-brand-strong", !reduce && "animate-spin [animation-duration:3.2s]")}
                  />
                  {t("scan.title")}
                </span>
                <span className="text-xs tabular-nums text-muted-foreground">
                  <AnimatedNumber value={scanPercent} />%
                </span>
              </div>
              <Progress value={scanPercent} className="h-2.5" />
              <div className="flex flex-wrap items-center justify-between gap-x-3 gap-y-0.5 text-xs tabular-nums text-muted-foreground">
                <span>{t("scan.chunks", { scanned: scan.scanned, total: scan.total })}</span>
                <span className="flex items-center gap-3">
                  {scan.unloaded > 0 && <span>{t("scan.unloaded", { count: scan.unloaded })}</span>}
                  <span className="font-medium text-foreground">{t("scan.found", { count: scan.found })}</span>
                </span>
              </div>
            </motion.div>
          ) : travelNow ? (
            <motion.div
              key="travel"
              initial={{ opacity: 0, y: 10, scale: 0.985 }}
              animate={{ opacity: 1, y: 0, scale: 1 }}
              exit={{ opacity: 0, y: -8, scale: 0.985 }}
              transition={{ duration: 0.2, ease: EASE_OUT }}
              className="space-y-2.5 rounded-lg border border-border bg-background/60 px-3.5 py-3 text-sm"
            >
              <div className="flex items-center justify-between gap-3">
                <span className="flex items-center gap-2 font-medium">
                  <Footprints className="size-4 text-brand-strong" />
                  {travelLabel(t, travelNow.kind)}
                </span>
                <span className="text-xs tabular-nums text-muted-foreground">
                  <AnimatedNumber value={travelPercent} />%
                </span>
              </div>
              <Progress value={travelPercent} className="h-2.5" />
            </motion.div>
          ) : (
            <motion.div
              key="status"
              initial={{ opacity: 0, y: 8 }}
              animate={{ opacity: 1, y: 0 }}
              exit={{ opacity: 0, y: -8 }}
              transition={{ duration: 0.18, ease: EASE_OUT }}
              className="relative min-h-[2.75rem] overflow-hidden rounded-lg bg-muted px-3.5 py-3 text-sm leading-5"
            >
              <AnimatePresence mode="popLayout" initial={false}>
                <motion.p
                  key={statusLine}
                  initial={{ opacity: 0, y: 12 }}
                  animate={{ opacity: 1, y: 0 }}
                  exit={{ opacity: 0, y: -12 }}
                  transition={{ duration: 0.2, ease: EASE_OUT }}
                >
                  {statusLine}
                </motion.p>
              </AnimatePresence>
            </motion.div>
          )}
        </AnimatePresence>

        <div className="space-y-2.5">
          <div className="flex items-center justify-between gap-3 text-sm">
            <span className="font-medium">{t("pipeline.title")}</span>
            <AnimatePresence mode="popLayout" initial={false}>
              {busy && activeOres.length > 0 && (
                <motion.span
                  key={activeOres.join(",")}
                  initial={{ opacity: 0, y: 8 }}
                  animate={{ opacity: 1, y: 0 }}
                  exit={{ opacity: 0, y: -8 }}
                  transition={{ duration: 0.16, ease: EASE_OUT }}
                  className="truncate text-xs text-muted-foreground"
                >
                  {activeOres.length === 1
                    ? t("pipeline.runningForOne", { count: activeOres.length })
                    : t("pipeline.runningForOther", { count: activeOres.length })}
                </motion.span>
              )}
            </AnimatePresence>
          </div>
          <Progress value={pipelinePercent} />
          {/* 步骤指示与开关一致使用黑白主色：当前步骤为 primary 底、primary-foreground 字 */}
          <div className="grid grid-cols-5 gap-1 text-center text-xs">
            {PIPELINE_STEPS.map((step, index) => {
              const active = activeStep === index
              const done = activeStep > index
              return (
                <div key={step.key} className="relative flex h-7 items-center justify-center rounded-md">
                  {active && (
                    <motion.span
                      layoutId="pipeline-active"
                      className="absolute inset-0 rounded-md bg-primary"
                      transition={SPRING_POP}
                    />
                  )}
                  <span
                    className={cn(
                      "relative z-10 transition-colors duration-200",
                      active
                        ? "font-semibold text-primary-foreground"
                        : done
                          ? "text-secondary-foreground"
                          : "text-muted-foreground",
                    )}
                  >
                    {t(step.labelKey)}
                  </span>
                </div>
              )
            })}
          </div>
        </div>
      </CardContent>
    </Card>
  )
}
