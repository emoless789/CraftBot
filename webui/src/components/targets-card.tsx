import { Radar } from "lucide-react"
import { AnimatePresence, motion } from "motion/react"

import { EASE_OUT, PulseDot, PulseRing, SPRING_SOFT } from "@/components/motion"
import { OreIcon } from "@/components/ore-icon"
import { Badge } from "@/components/ui/badge"
import { Card, CardAction, CardContent, CardDescription, CardHeader, CardTitle } from "@/components/ui/card"
import { formatCoords, formatDistance } from "@/lib/bot"
import { oreGroupName, useI18n } from "@/lib/i18n"
import type { BotSnapshot, TargetInfo } from "@/lib/types"
import { cn } from "@/lib/utils"

function sameBlock(a: TargetInfo, b: TargetInfo): boolean {
  return a.x === b.x && a.y === b.y && a.z === b.z && a.groupId === b.groupId
}

function targetKey(target: TargetInfo): string {
  return `${target.groupId}-${target.x}-${target.y}-${target.z}`
}

/*
 * 注意：候选列表是滚动容器，还每 500ms 随 SSE 快照更新（重排、挖掉、新增），
 * 这里刻意不用 layout="position" / AnimatePresence popLayout / layoutId 这类布局投影动画：
 * 投影在滚动容器里会和变体动画（x）打架，导致行永久卡在错位的 translate 上、已移除的行残留在 DOM 里，
 * 出现多行重叠、重复编号的残影。只做 key 级别的进入动画（新行淡入，已有行原地更新，不改布局）。
 */

export function TargetsCard({ snapshot }: { snapshot: BotSnapshot }) {
  const { t } = useI18n()
  const { targets, targetCount, currentTarget, busy, inWorld } = snapshot
  const nameOf = (target: TargetInfo) => oreGroupName(t, target.groupId, target.displayName)
  const moreCount = targetCount - targets.length
  const emptyKey = !inWorld ? "noWorld" : busy ? "busy" : "idle"

  return (
    <Card>
      <CardHeader>
        <CardTitle>{t("targets.title")}</CardTitle>
        <CardDescription>{t("targets.desc")}</CardDescription>
        <CardAction>
          <Badge tone="neutral" className="font-mono tabular-nums">
            <motion.span
              key={targetCount}
              initial={{ opacity: 0.4, y: 3 }}
              animate={{ opacity: 1, y: 0 }}
              transition={{ duration: 0.18, ease: EASE_OUT }}
            >
              {t("targets.found", { count: targetCount })}
            </motion.span>
          </Badge>
        </CardAction>
      </CardHeader>

      <CardContent className="space-y-3">
        <AnimatePresence initial={false}>
          {currentTarget && (
            <motion.div
              key="current"
              initial={{ opacity: 0, height: 0 }}
              animate={{ opacity: 1, height: "auto" }}
              exit={{ opacity: 0, height: 0 }}
              transition={{ height: SPRING_SOFT, opacity: { duration: 0.18, ease: EASE_OUT } }}
              className="overflow-hidden rounded-lg"
            >
              <div className="rounded-lg border border-brand-teal/25 bg-accent p-3">
                <div className="flex items-center gap-1.5 text-xs text-accent-foreground/80">
                  <PulseDot className="text-brand-strong" />
                  {t("targets.current")}
                </div>
                <div className="relative mt-1.5">
                  <motion.div
                    key={targetKey(currentTarget)}
                    initial={{ opacity: 0, y: 6 }}
                    animate={{ opacity: 1, y: 0 }}
                    transition={{ duration: 0.18, ease: EASE_OUT }}
                    className="flex items-center justify-between gap-3"
                  >
                    <div className="flex min-w-0 items-center gap-2">
                      <OreIcon id={currentTarget.groupId} />
                      <span className="truncate text-sm font-medium">{nameOf(currentTarget)}</span>
                      <span className="shrink-0 font-mono text-xs text-accent-foreground/70">
                        {formatCoords(currentTarget.x, currentTarget.y, currentTarget.z)}
                      </span>
                    </div>
                    <span className="shrink-0 font-mono text-xs tabular-nums text-accent-foreground/70">
                      {formatDistance(currentTarget.distance)}
                    </span>
                  </motion.div>
                </div>
              </div>
            </motion.div>
          )}
        </AnimatePresence>

        <AnimatePresence mode="wait" initial={false}>
          {targets.length > 0 ? (
            <motion.ul
              key="list"
              initial={{ opacity: 0 }}
              animate={{ opacity: 1 }}
              exit={{ opacity: 0, transition: { duration: 0.1 } }}
              className="relative max-h-[360px] list-none divide-y divide-border overflow-y-auto rounded-lg border border-border bg-background/60 p-0"
            >
              {targets.map((target, index) => {
                const current = currentTarget != null && sameBlock(target, currentTarget)
                return (
                  <motion.li
                    key={targetKey(target)}
                    initial={{ opacity: 0, x: -12 }}
                    animate={{ opacity: 1, x: 0 }}
                    transition={{ duration: 0.22, ease: EASE_OUT }}
                    className={cn(
                      "relative flex items-center gap-3 px-3 py-2.5 text-sm transition-colors duration-200",
                      current && "bg-accent font-medium",
                    )}
                  >
                    {current && (
                      <span
                        aria-hidden
                        className="absolute inset-y-1.5 left-0 w-0.75 rounded-r-full bg-primary"
                      />
                    )}
                    <span className="w-5 shrink-0 text-right font-mono text-xs tabular-nums text-muted-foreground">
                      {index + 1}
                    </span>
                    <OreIcon id={target.groupId} />
                    <span className="w-28 shrink-0 truncate sm:w-36">{nameOf(target)}</span>
                    <span className="hidden min-w-0 truncate font-mono text-xs text-muted-foreground sm:inline">
                      {formatCoords(target.x, target.y, target.z)}
                    </span>
                    <span className="ml-auto shrink-0 font-mono text-xs tabular-nums text-muted-foreground">
                      {formatDistance(target.distance)}
                    </span>
                  </motion.li>
                )
              })}
            </motion.ul>
          ) : (
            <motion.div
              key={emptyKey}
              initial={{ opacity: 0, scale: 0.97 }}
              animate={{ opacity: 1, scale: 1 }}
              exit={{ opacity: 0, scale: 0.97 }}
              transition={{ duration: 0.2, ease: EASE_OUT }}
              className="flex flex-col items-center gap-2 rounded-lg border border-dashed border-border px-4 py-9 text-center"
            >
              <div className="relative mb-1 flex size-12 items-center justify-center">
                <PulseRing className="rounded-full" />
                <span className="relative flex size-10 items-center justify-center rounded-full bg-accent text-accent-foreground">
                  <Radar className="size-5" />
                </span>
              </div>
              <p className="text-sm font-medium">
                {!inWorld
                  ? t("targets.empty.noWorld.title")
                  : busy
                    ? t("targets.empty.busy.title")
                    : t("targets.empty.idle.title")}
              </p>
              <p className="max-w-xs text-[13px] text-muted-foreground">
                {!inWorld
                  ? t("targets.empty.noWorld.desc")
                  : busy
                    ? t("targets.empty.busy.desc")
                    : t("targets.empty.idle.desc")}
              </p>
            </motion.div>
          )}
        </AnimatePresence>

        <AnimatePresence initial={false}>
          {moreCount > 0 && (
            <motion.p
              key="more"
              initial={{ opacity: 0, height: 0 }}
              animate={{ opacity: 1, height: "auto" }}
              exit={{ opacity: 0, height: 0 }}
              className="overflow-hidden text-xs text-muted-foreground"
            >
              {moreCount === 1
                ? t("targets.moreOne", { count: moreCount })
                : t("targets.moreOther", { count: moreCount })}
            </motion.p>
          )}
        </AnimatePresence>
      </CardContent>
    </Card>
  )
}
