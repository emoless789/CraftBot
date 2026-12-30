import { useState } from "react"
import { Play, Square, Trash2, Utensils } from "lucide-react"
import { AnimatePresence, motion } from "motion/react"

import { EASE_OUT, SPRING_POP } from "@/components/motion"
import { OrePicker } from "@/components/ore-picker"
import { Badge } from "@/components/ui/badge"
import { Button } from "@/components/ui/button"
import { Card, CardAction, CardContent, CardDescription, CardHeader, CardTitle } from "@/components/ui/card"
import { api } from "@/lib/api"
import { errorMessage, oreName } from "@/lib/bot"
import { useI18n } from "@/lib/i18n"
import { toast } from "@/lib/toast"
import type { BotSnapshot } from "@/lib/types"

export function MiningControls({ snapshot }: { snapshot: BotSnapshot }) {
  const { t } = useI18n()
  const { ores, config, busy, inWorld, activeOres, state, player, paused } = snapshot
  const [selected, setSelected] = useState<string[]>([])
  const [pending, setPending] = useState<"start" | "stop" | "eat" | "clean" | null>(null)
  const selectedSet = new Set(selected)
  const usesDefaults = selected.length === 0
  const blocked = !inWorld || paused
  const eating = state === "EATING"
  const hotbarFood = player?.hotbarFood ?? 0
  const canEatNow = inWorld && !paused && hotbarFood > 0
  const canCleanNow = inWorld && !paused && (player?.inventory.some((item) => item.droppable) ?? false)
  const showStateBadge = busy || eating
  const stateLabel = state === "IDLE" ? t("state.starting") : t(`state.${state}.label`)

  const nameOf = (id: string) => oreName(t, ores.find((ore) => ore.id === id) ?? { id, displayName: id })
  const summaryText = usesDefaults
    ? t("launch.usesDefaults", { ores: config.targets.map(nameOf).join(", ") })
    : selected.length === 1
      ? t("launch.selectedOne", { count: selected.length })
      : t("launch.selectedOther", { count: selected.length })

  const toggle = (id: string) => {
    setSelected((current) =>
      current.includes(id) ? current.filter((entry) => entry !== id) : [...current, id],
    )
  }

  const start = async () => {
    if (pending) return
    setPending("start")
    try {
      const result = await api.mine(usesDefaults ? null : selected)
      toast.success(busy ? t("toast.restarted") : t("toast.started"), { description: result.message })
    } catch (error) {
      const message = errorMessage(error)
      // 缺少工具的提醒由机器人快照里的 notice 统一弹 Toast（见 App 的 useBotNoticeToast），这里不要弹两次
      if (!message.startsWith("Missing tool")) {
        toast.error(t("toast.startFailed"), { description: message })
      }
    } finally {
      setPending(null)
    }
  }

  const eatNow = async () => {
    if (pending) return
    setPending("eat")
    try {
      const result = await api.eat()
      toast.success(t("toast.eating"), { description: result.message })
    } catch (error) {
      toast.error(t("toast.eatFailed"), { description: errorMessage(error) })
    } finally {
      setPending(null)
    }
  }

  const cleanNow = async () => {
    if (pending) return
    setPending("clean")
    try {
      const result = await api.clean()
      toast.success(t("toast.cleaning"), { description: result.message })
    } catch (error) {
      toast.error(t("toast.cleanFailed"), { description: errorMessage(error) })
    } finally {
      setPending(null)
    }
  }

  const stop = async () => {
    if (pending) return
    setPending("stop")
    try {
      const result = await api.stop()
      toast.success(t("toast.stopped"), { description: result.message })
    } catch (error) {
      toast.error(t("toast.stopFailed"), { description: errorMessage(error) })
    } finally {
      setPending(null)
    }
  }

  return (
    <Card>
      <CardHeader>
        <CardTitle>{t("launch.title")}</CardTitle>
        <CardDescription>{t("launch.desc")}</CardDescription>
        <CardAction className="relative">
          <AnimatePresence mode="popLayout" initial={false}>
            {showStateBadge && (
              <motion.span
                key={stateLabel}
                className="inline-flex"
                initial={{ opacity: 0, scale: 0.75, y: -4 }}
                animate={{ opacity: 1, scale: 1, y: 0 }}
                exit={{ opacity: 0, scale: 0.75, y: -4 }}
                transition={SPRING_POP}
              >
                <Badge tone="brand">
                  <span className="size-1.5 rounded-full bg-current" aria-hidden />
                  {stateLabel}
                </Badge>
              </motion.span>
            )}
          </AnimatePresence>
        </CardAction>
      </CardHeader>

      <CardContent className="space-y-4">
        <OrePicker ores={ores} selected={selectedSet} onToggle={toggle} />

        <div className="flex flex-wrap items-start justify-between gap-3">
          <p className="relative min-w-0 flex-1 basis-56 text-[13px] text-muted-foreground">
            <AnimatePresence mode="popLayout" initial={false}>
              <motion.span
                key={summaryText}
                className="inline-block"
                initial={{ opacity: 0, y: 8 }}
                animate={{ opacity: 1, y: 0 }}
                exit={{ opacity: 0, y: -8 }}
                transition={{ duration: 0.16, ease: EASE_OUT }}
              >
                {summaryText}
              </motion.span>
            </AnimatePresence>
          </p>
          <div className="flex shrink-0 items-center gap-2">
            <Button type="button" variant="secondary" size="sm" onClick={() => setSelected(ores.map((ore) => ore.id))}>
              {t("launch.selectAll")}
            </Button>
            <Button
              type="button"
              variant="secondary"
              size="sm"
              onClick={() => setSelected([])}
              disabled={usesDefaults}
            >
              {t("launch.clear")}
            </Button>
          </div>
        </div>

        {/* 一个视图只保留一个主 CTA：开始挖矿为 brand（黑白主色），停止为 destructive，立即进食为描边按钮 */}
        <div className="flex flex-wrap gap-2">
          <Button
            type="button"
            variant="brand"
            iconLeft={<Play />}
            loading={pending === "start"}
            onClick={start}
            disabled={blocked || pending !== null}
          >
            {busy ? t("launch.restart") : t("launch.start")}
          </Button>
          <Button
            type="button"
            variant="destructive"
            iconLeft={<Square className="fill-current" />}
            loading={pending === "stop"}
            onClick={stop}
            disabled={(!busy && !eating) || pending !== null}
          >
            {t("launch.stop")}
          </Button>
          <Button
            type="button"
            variant="outline"
            iconLeft={<Utensils />}
            loading={pending === "eat"}
            onClick={eatNow}
            disabled={!canEatNow || pending !== null}
            title={hotbarFood > 0 ? t("launch.eatTooltipOk") : t("launch.eatTooltipNone")}
          >
            {t("launch.eatNow")}
          </Button>
          <Button
            type="button"
            variant="outline"
            iconLeft={<Trash2 />}
            loading={pending === "clean"}
            onClick={cleanNow}
            disabled={!canCleanNow || pending !== null}
            title={canCleanNow ? t("launch.cleanTooltipOk") : t("launch.cleanTooltipNone")}
          >
            {t("launch.cleanNow")}
          </Button>
        </div>

        <AnimatePresence initial={false}>
          {!inWorld && (
            <motion.p
              key="no-world"
              initial={{ opacity: 0, height: 0 }}
              animate={{ opacity: 1, height: "auto" }}
              exit={{ opacity: 0, height: 0 }}
              className="overflow-hidden text-[13px] text-muted-foreground"
            >
              {t("launch.noWorld")}
            </motion.p>
          )}
        </AnimatePresence>
        {inWorld && player && (
          <p className="text-[13px] text-muted-foreground">
            <AnimatePresence mode="popLayout" initial={false}>
              <motion.span
                key={hotbarFood}
                className="inline-block tabular-nums"
                initial={{ opacity: 0, y: 8 }}
                animate={{ opacity: 1, y: 0 }}
                exit={{ opacity: 0, y: -8 }}
                transition={{ duration: 0.16, ease: EASE_OUT }}
              >
                {t("launch.hotbarFood", { count: player.hotbarFood })}
              </motion.span>
            </AnimatePresence>
            {player.hotbarFood === 0 && t("launch.hotbarFoodHint")}
          </p>
        )}
        <AnimatePresence initial={false}>
          {busy && activeOres.length > 0 && (
            <motion.p
              key="current-targets"
              initial={{ opacity: 0, height: 0 }}
              animate={{ opacity: 1, height: "auto" }}
              exit={{ opacity: 0, height: 0 }}
              className="overflow-hidden text-[13px] text-muted-foreground"
            >
              {t("launch.currentTargets", { ores: activeOres.map(nameOf).join(", ") })}
            </motion.p>
          )}
        </AnimatePresence>
      </CardContent>
    </Card>
  )
}
